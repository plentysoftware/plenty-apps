package org.plentysoftware.share

import android.app.Activity
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import org.plentysoftware.connect.Connect
import org.plentysoftware.theme.PlentyTheme
import org.plentysoftware.ui.PlentyUi
import org.plentysoftware.ui.showPlenty
import org.fossify.commons.R
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.helpers.ensureBackgroundThread

/**
 * Where something is kept and who it's shared with, the same in every Plenty app:
 *
 * 1. On your account (the default): backed up to your Plenty Connect server and on your other phones; only you.
 * 2. Shared with family: on your account, and shared with everyone or the people you pick, each able to edit
 *    (add, change, delete) or only view.
 * 3. This phone only: not backed up or synced. Not recommended.
 */
object ShareSheet {
    enum class Place { ACCOUNT, FAMILY, DEVICE }

    /**
     * [place]: where it is now. [allowDevice]: offer "This phone only" (new things, and things already only here).
     * [onDone] gets the share ("private" for 1 and 3) and the place picked.
     */
    fun show(
        activity: Activity, title: String, share: String?, place: Place,
        allowDevice: Boolean = true, allowShare: Boolean = true,
        onDone: (share: String, place: Place) -> Unit,
    ) {
        val a = activity
        val dp = { v: Int -> PlentyUi.dp(a, v) }
        val ink = a.getProperTextColor()
        val page = a.getProperBackgroundColor()
        val muted = PlentyTheme.mix(ink, page, 0.4f)
        val card = PlentyUi.cardColor(a)
        val accent = PlentyTheme.buttonColor(a)
        val soft = PlentyTheme.mix(card, accent, if (PlentyTheme.isDark(a)) 0.3f else 0.18f)
        val joined = Connect.client(a).isJoined

        var chosen = if (!allowShare && place == Place.FAMILY) Place.ACCOUNT else place
        val spec = Sharing.parse(share)
        // everyone: null (just some people), VIEW or EDIT; people: id -> null (not shared), VIEW, EDIT
        var everyone: String? = if (spec.kind == Sharing.Kind.HOUSEHOLD) spec.everyone else null
        val rights = LinkedHashMap<String, String?>()
        val people = Sharing.people(a)
        people.forEach { (id, _) -> rights[id] = spec.rights[id] }

        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(4), dp(20), dp(8)) }
        val familyBox = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }

        fun words(t: String, scale: Float = 1f, c: Int = ink, bold: Boolean = false) = PlentyUi.text(a, t, scale, c, bold)

        /** Off / View / Edit for one person (or everyone). */
        fun picker(current: String?, allowOff: Boolean, label: String, onPick: (String?) -> Unit): View {
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            val opts = listOfNotNull(
                if (allowOff) null to a.getString(R.string.plenty_share_off) else null,
                Sharing.VIEW to a.getString(R.string.plenty_share_view),
                Sharing.EDIT to a.getString(R.string.plenty_share_edit),
            )
            opts.forEach { (v, t) ->
                val on = v == current
                row.addView(TextView(a).apply {
                    text = t
                    textSize = 13f
                    setTypeface(typeface, if (on) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (on) PlentyTheme.onColor(accent) else PlentyTheme.readableAccent(accent, soft, true))
                    background = PlentyUi.rounded(a, if (on) accent else soft, 14)
                    gravity = Gravity.CENTER
                    minHeight = dp(48)
                    minWidth = dp(52)
                    setPadding(dp(10), 0, dp(10), 0)
                    contentDescription = "$label: $t"
                    isClickable = true
                    setOnClickListener { onPick(v) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
            }
            return row
        }

        lateinit var draw: () -> Unit

        fun drawFamily() {
            familyBox.removeAllViews()
            if (chosen != Place.FAMILY) return
            if (people.isEmpty()) {
                familyBox.addView(words(a.getString(if (joined) R.string.plenty_share_no_people else R.string.plenty_share_join_first), 0.85f, muted).apply { setPadding(0, dp(8), 0, 0) })
                return
            }
            fun line(name: String, sub: String?, picker: View) = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                val w = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
                w.addView(words(name, 1f, bold = true))
                sub?.let { w.addView(words(it, 0.78f, muted)) }
                addView(w, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(picker)
            }
            familyBox.addView(line(a.getString(R.string.plenty_share_everyone), a.getString(R.string.plenty_share_everyone_info),
                picker(everyone, true, a.getString(R.string.plenty_share_everyone)) { v -> everyone = v; draw() }))
            people.forEach { (id, name) ->
                val r = rights[id] ?: everyone
                familyBox.addView(line(name, null, picker(r, everyone == null, name) { v ->
                    // with everyone on, a person can only be raised or lowered between view and edit
                    rights[id] = if (everyone != null && v == everyone) null else v
                    draw()
                }))
            }
            // what the rights mean (the ⓘ)
            familyBox.addView(LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = PlentyUi.rounded(a, soft, 14)
                addView(words("ⓘ", 1f, PlentyTheme.readableAccent(accent, soft, true), bold = true).apply { setPadding(0, 0, dp(10), 0) })
                addView(words(a.getString(R.string.plenty_share_rights_info), 0.82f, ink), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }

        val placeRows = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        fun drawPlaces() {
            placeRows.removeAllViews()
            val opts = listOfNotNull(
                Triple(Place.ACCOUNT, R.string.plenty_place_account, if (joined) R.string.plenty_place_account_info else R.string.plenty_place_account_not_joined),
                if (allowShare) Triple(Place.FAMILY, R.string.plenty_place_family, R.string.plenty_place_family_info) else null,
                if (allowDevice) Triple(Place.DEVICE, R.string.plenty_place_device, R.string.plenty_place_device_info) else null,
            )
            opts.forEach { (p, t, info) ->
                val on = p == chosen
                placeRows.addView(LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    background = PlentyUi.rounded(a, if (on) soft else card, 16, stroke = if (on) accent else 0)
                    isClickable = true
                    contentDescription = a.getString(t)
                    setOnClickListener { chosen = p; draw() }
                    addView(TextView(a).apply {
                        text = if (on) "●" else "○"
                        textSize = 18f
                        setTextColor(if (on) PlentyTheme.readableAccent(accent, soft, true) else muted)
                        setPadding(0, 0, dp(12), 0)
                    })
                    val w = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
                    w.addView(words(a.getString(t), 1f, bold = on))
                    w.addView(words(a.getString(info), 0.8f, if (p == Place.DEVICE) PlentyTheme.mix(0xFFC23A2E.toInt(), ink, 0.25f) else muted))
                    addView(w, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
            }
        }

        draw = {
            drawPlaces()
            drawFamily()
        }
        box.addView(placeRows)
        box.addView(familyBox)
        draw()

        // fresh names from the server, in case someone's joined since
        if (joined) ensureBackgroundThread {
            try {
                Connect.client(a).hello()
            } catch (_: Exception) {
            }
        }

        AlertDialog.Builder(a).setTitle(title).setView(ScrollView(a).apply { addView(box) })
            .setPositiveButton(R.string.plenty_share_done) { _, _ ->
                val result = when (chosen) {
                    Place.FAMILY -> {
                        val ev = everyone
                        val out = if (ev != null) {
                            Sharing.Spec(Sharing.Kind.HOUSEHOLD, ev, rights.filterValues { it != null && it != ev }.mapValues { it.value!! })
                        } else {
                            Sharing.Spec(Sharing.Kind.PEOPLE, Sharing.VIEW, rights.filterValues { it != null }.mapValues { it.value!! })
                        }
                        Sharing.format(out)
                    }
                    else -> Sharing.PRIVATE
                }
                // picked family but nobody: it's just yours
                val place = if (chosen == Place.FAMILY && result == Sharing.PRIVATE) Place.ACCOUNT else chosen
                onDone(result, place)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .showPlenty(a)
    }
}
