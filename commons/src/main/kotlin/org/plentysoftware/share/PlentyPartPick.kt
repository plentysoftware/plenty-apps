package org.plentysoftware.share

/**
 * The "Choose what to export" / "Choose what to bring back" picker, without the drawing: one card per part (its name,
 * a plain line with how many or how big), ticked or not, Select all / Select none, and what the main button says
 * ("Save 3 kinds, 42 MB"). Kept apart from the screen so it can be checked without a phone.
 */
class PlentyPartPick(val parts: List<Part>, ticked: Set<String> = parts.map { it.id }.toSet()) {
    /** One part: [line] says how many or how big ("124 notes"), [size] is about how many bytes it adds (-1: not known). */
    class Part(val id: String, val name: String, val line: String? = null, val size: Long = -1)

    private val on = LinkedHashSet(ticked.filter { id -> parts.any { it.id == id } })

    fun isTicked(id: String) = id in on

    fun toggle(id: String) {
        if (parts.none { it.id == id }) return
        if (!on.remove(id)) on.add(id)
    }

    fun selectAll() {
        on.clear()
        on.addAll(parts.map { it.id })
    }

    fun selectNone() = on.clear()

    val allTicked get() = on.size == parts.size
    val noneTicked get() = on.isEmpty()

    /** The ticked ids, in the order the parts are shown. */
    val chosen: Set<String> get() = parts.filter { it.id in on }.map { it.id }.toCollection(LinkedHashSet())

    val count get() = on.size

    /** About how big the ticked parts are together: the ones that know their size; -1 when none of them does. */
    val bytes: Long
        get() {
            val known = parts.filter { it.id in on && it.size >= 0 }
            return if (known.isEmpty()) -1 else known.sumOf { it.size }
        }

    companion object {
        /** A size in plain words: "800 bytes", "12 KB", "4.2 MB", "1.3 GB" (1 KB = 1000 bytes, as Android shows them). */
        fun size(bytes: Long): String {
            if (bytes < 1000) return "$bytes bytes"
            val units = listOf("KB", "MB", "GB", "TB")
            var v = bytes / 1000.0
            var i = 0
            while (v >= 1000 && i < units.size - 1) {
                v /= 1000.0
                i++
            }
            val shown = if (v >= 10 || i == 0) Math.round(v).toString() else String.format(java.util.Locale.ROOT, "%.1f", v).removeSuffix(".0")
            return "$shown ${units[i]}"
        }
    }
}
