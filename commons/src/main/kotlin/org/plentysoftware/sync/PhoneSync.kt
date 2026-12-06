package org.plentysoftware.sync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import org.plentysoftware.share.PlentyLan
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Sync with your other phone: one round on the Wi-Fi with every paired phone that can be found (see sync-engine.md).
 *
 * The phone listens only while a round runs (or while pairing): on its Wi-Fi address only, on a port of its own for
 * the app, answering phones on the same network only, one at a time, each with a time limit, and stopping after too
 * many tries that weren't a paired phone. It also looks for its paired phones (by the name each one gives itself
 * for the pair today, found with Android's network service discovery, or at the address that worked last time) and
 * connects to them. Both phones run a round at the same times (see [PlentySyncWorker]), so they meet.
 */
internal object PhoneSync {
    const val TYPE = "_plentysync._tcp."
    private const val DAY_MS = 24L * 60 * 60 * 1000
    /** How long a connection may take, start to finish. */
    private const val CONNECTION_MS = 30 * 60 * 1000L
    private const val READ_TIMEOUT = 20_000
    private const val CONNECT_TIMEOUT = 4_000
    /** How many connections that weren't a paired phone a round puts up with before it stops listening. */
    private const val MAX_STRANGERS = 20
    private const val LOOK_MS = 6_000L

    /** The port this app listens on: the same on both phones, so the last address that worked is enough. */
    fun port(app: String) = 41_000 + (app.hashCode().and(0x7fffffff) % 2_000)

    /** Only phones on this Wi-Fi: private and link-local addresses (a phone's own Wi-Fi address included). */
    fun isNearby(a: InetAddress?): Boolean = a != null && !a.isLoopbackAddress && (a.isSiteLocalAddress || a.isLinkLocalAddress)

    fun isNearby(host: String): Boolean = try {
        Regex("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$").matches(host) && isNearby(InetAddress.getByName(host))
    } catch (_: Exception) {
        false
    }

    class Outcome(val synced: Set<String>, val received: Int, val sent: Int, val problem: String?, val noWifi: Boolean)

    /**
     * One round with every paired phone, for up to [listenMs] (stops early once every paired phone is done).
     * Call from a background thread, holding [PlentySync]'s lock.
     */
    fun round(run: SyncRun, listenMs: Long, filesMs: Long): Outcome {
        val context = run.context
        // the paired phones, and phones unpaired here that still need telling
        val pairs = SyncStore.pairs(context) + SyncStore.unpaired(context)
        if (pairs.isEmpty()) return Outcome(emptySet(), 0, 0, null, false)
        val host = PlentyLan.localAddress() ?: return Outcome(emptySet(), 0, 0, null, true)
        val links = pairs.map { SyncWire.Link(it.id, SyncCrypto.appKey(it.root, run.app), it.gone) }
        val sides = pairs.associate { it.id to it.side }
        val done: MutableSet<String> = Collections.synchronizedSet(HashSet())
        val received = AtomicInteger()
        val sent = AtomicInteger()
        var problem: String? = null
        val side = object : SyncWire.Side {
            override fun outgoing(pair: SyncWire.Link) = run.outgoing(pair.peer)
            override fun delivered(pair: SyncWire.Link, mark: Long) = run.delivered(pair.peer, mark)
            override fun take(pair: SyncWire.Link, items: List<SyncLedger.Item>) = run.take(pair.peer, items)
            override val files: SyncWire.Files? get() = run.core.takeIf { it.carriesFiles }
            override fun unpaired(pair: SyncWire.Link) {
                try {
                    // unpaired here: the other phone knows now. Unpaired there: this phone forgets it too.
                    if (pair.gone) SyncStore.told(context, pair.id) else {
                        SyncStore.removePair(context, pair.id, tell = false)
                        run.forget(pair.peer)
                    }
                } catch (_: Exception) {
                }
            }
        }
        fun finished(r: SyncWire.Result, address: InetAddress?) {
            done.add(r.pair.id)
            received.addAndGet(r.received)
            sent.addAndGet(r.sent)
            if (address is Inet4Address) try {
                SyncStore.setAddress(context, r.pair.id, address.hostAddress ?: return)
            } catch (_: Exception) {
            }
        }

        val server = ServerSocket()
        try {
            server.reuseAddress = true
            try {
                server.bind(InetSocketAddress(host, port(run.app)), 4)
            } catch (_: IOException) {
                server.bind(InetSocketAddress(host, 0), 4)
            }
        } catch (e: IOException) {
            try {
                server.close()
            } catch (_: IOException) {
            }
            return Outcome(emptySet(), 0, 0, "This phone couldn't listen on the Wi-Fi.", false)
        }
        server.soTimeout = 1000
        val deadline = System.currentTimeMillis() + listenMs
        // files may carry on a while after the round stops looking (what's left goes next time)
        val until = deadline + filesMs
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicast = try {
            wifi?.createMulticastLock("plenty-sync")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
            null
        }
        val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
        val day = System.currentTimeMillis() / DAY_MS
        val advertised = ArrayList<NsdManager.RegistrationListener>()
        nsd?.let { n ->
            links.forEach { l ->
                val listener = object : NsdManager.RegistrationListener {
                    override fun onRegistrationFailed(info: NsdServiceInfo?, code: Int) {}
                    override fun onUnregistrationFailed(info: NsdServiceInfo?, code: Int) {}
                    override fun onServiceRegistered(info: NsdServiceInfo?) {}
                    override fun onServiceUnregistered(info: NsdServiceInfo?) {}
                }
                try {
                    n.registerService(NsdServiceInfo().apply {
                        serviceName = SyncCrypto.discoveryName(l.appKey, day, "s" + sides[l.id])
                        serviceType = TYPE
                        port = server.localPort
                    }, NsdManager.PROTOCOL_DNS_SD, listener)
                    advertised.add(listener)
                } catch (_: Exception) {
                }
            }
        }

        // listening: paired phones that find this one
        val listener = thread(name = "plenty-sync-listen", isDaemon = true) {
            var strangers = 0
            while (!server.isClosed && System.currentTimeMillis() < deadline && done.size < links.size && strangers < MAX_STRANGERS) {
                val client = try {
                    server.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: IOException) {
                    break
                }
                if (!isNearby(client.inetAddress)) {
                    strangers++
                    closeQuietly(client)
                    continue
                }
                val watchdog = watchdog(client)
                try {
                    client.soTimeout = READ_TIMEOUT
                    val input = client.getInputStream().buffered()
                    val out = client.getOutputStream().buffered()
                    val r = SyncWire.respond(input, out, links.filter { it.id !in done }, side, until)
                    finished(r, client.inetAddress)
                } catch (_: SyncWire.Refused) {
                    strangers++
                } catch (_: Exception) {
                    // a dropped connection: the paired phone tries again, or the next round does
                } finally {
                    watchdog.interrupt()
                    closeQuietly(client)
                }
            }
        }

        // connecting: to paired phones that are listening
        try {
            val found = look(nsd, links, day, sides)
            for (l in links) {
                if (l.id in done || System.currentTimeMillis() > deadline) continue
                val pair = pairs.first { it.id == l.id }
                val places = (found[l.id].orEmpty() + listOfNotNull(pair.lastAddress?.let { InetSocketAddress(it, port(run.app)) }))
                    .filter { isNearby(it.address) && it.address?.hostAddress != host }
                    .distinctBy { "${it.address?.hostAddress}:${it.port}" }
                for (place in places) {
                    if (l.id in done) break
                    val socket = Socket()
                    val watchdog = watchdog(socket)
                    try {
                        socket.connect(place, CONNECT_TIMEOUT)
                        socket.soTimeout = READ_TIMEOUT
                        val r = SyncWire.initiate(socket.getInputStream().buffered(), socket.getOutputStream().buffered(), l, side, until)
                        finished(r, place.address)
                    } catch (_: SyncWire.Refused) {
                        problem = "Your other phone didn't recognise this one. Pair the two phones again."
                    } catch (_: Exception) {
                        // not listening there: it may find this phone instead
                    } finally {
                        watchdog.interrupt()
                        closeQuietly(socket)
                    }
                }
            }
            // then wait for the others to find this phone, until the round's time is up
            while (done.size < links.size && System.currentTimeMillis() < deadline && listener.isAlive) Thread.sleep(250)
        } finally {
            try {
                server.close()
            } catch (_: IOException) {
            }
            // a phone part way through sending files: let it finish (it stops by itself at [until])
            listener.join(maxOf(2_000L, until - System.currentTimeMillis() + 30_000L))
            advertised.forEach {
                try {
                    nsd?.unregisterService(it)
                } catch (_: Exception) {
                }
            }
            try {
                multicast?.release()
            } catch (_: Exception) {
            }
        }
        return Outcome(HashSet(done), received.get(), sent.get(), problem ?: run.problem, false)
    }

    /** Closes the connection if it goes on too long (a phone that stops answering part way). */
    private fun watchdog(socket: Socket): Thread = thread(name = "plenty-sync-watchdog", isDaemon = true) {
        try {
            Thread.sleep(CONNECTION_MS)
            closeQuietly(socket)
        } catch (_: InterruptedException) {
        }
    }

    private fun closeQuietly(s: Socket) = try {
        s.close()
    } catch (_: IOException) {
    }

    /**
     * Looks for the paired phones on the Wi-Fi for a few seconds: each listens under a name only the pair knows
     * (today's or, just after midnight, yesterday's). Pair id -> where it is.
     */
    @Suppress("DEPRECATION")
    private fun look(nsd: NsdManager?, links: List<SyncWire.Link>, day: Long, sides: Map<String, Int>): Map<String, List<InetSocketAddress>> {
        if (nsd == null) return emptyMap()
        val names = HashMap<String, String>()
        links.forEach { l ->
            // the other phone's name for this pair (its clock may be just either side of midnight)
            for (d in day - 1..day + 1) names[SyncCrypto.discoveryName(l.appKey, d, "s" + (1 - (sides[l.id] ?: 0)))] = l.id
        }
        val seen = Collections.synchronizedList(ArrayList<NsdServiceInfo>())
        val all = CountDownLatch(1)
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(type: String?, code: Int) = all.countDown()
            override fun onStopDiscoveryFailed(type: String?, code: Int) {}
            override fun onDiscoveryStarted(type: String?) {}
            override fun onDiscoveryStopped(type: String?) {}
            override fun onServiceLost(info: NsdServiceInfo?) {}
            override fun onServiceFound(info: NsdServiceInfo?) {
                if (info != null && names.containsKey(info.serviceName)) {
                    val pairsSeen = synchronized(seen) {
                        seen.add(info)
                        seen.mapNotNull { names[it.serviceName] }.toSet().size
                    }
                    if (pairsSeen >= links.size) all.countDown()
                }
            }
        }
        try {
            nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, discovery)
        } catch (_: Exception) {
            return emptyMap()
        }
        try {
            all.await(LOOK_MS, TimeUnit.MILLISECONDS)
        } finally {
            try {
                nsd.stopServiceDiscovery(discovery)
            } catch (_: Exception) {
            }
        }
        // resolved one at a time (older Android refuses two at once)
        val out = HashMap<String, MutableList<InetSocketAddress>>()
        synchronized(seen) { ArrayList(seen) }.distinctBy { it.serviceName }.forEach { info ->
            val latch = CountDownLatch(1)
            var where: InetSocketAddress? = null
            try {
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo?, code: Int) = latch.countDown()
                    override fun onServiceResolved(i: NsdServiceInfo?) {
                        val h = i?.host
                        val p = i?.port ?: 0
                        if (h != null && p in 1..65535) where = InetSocketAddress(h, p)
                        latch.countDown()
                    }
                })
                latch.await(3, TimeUnit.SECONDS)
            } catch (_: Exception) {
            }
            val id = names[info.serviceName]
            where?.let { w -> if (id != null) out.getOrPut(id) { ArrayList() }.add(w) }
        }
        return out
    }
}
