package org.plentysoftware.settings

/**
 * The words and the link for Send feedback's email (every Plenty app): the address goes in the mailto: link itself,
 * because several email apps (Thunderbird/K-9, so Plenty Mail too) read only the link and ignore the extras.
 *
 * Plain Kotlin (no Android), so it's tested on its own (PlentyFeedbackTest).
 */
object PlentyFeedback {
    const val SUPPORT_EMAIL = "support@plentysoftware.org"

    /**
     * The app's name as people know it, from its launcher label: a debug build's label ("Gallery_debug",
     * "Notes (debug)") becomes "Plenty Gallery", "Plenty Notes". Used for About, Send feedback and sync pages.
     */
    fun appDisplayName(label: String?): String {
        val raw = label?.trim().orEmpty()
        val clean = raw.replace(Regex("(?i)[\\s_.-]*\\(?\\s*debug\\s*\\)?$"), "").trim()
        if (clean.isEmpty()) return "Plenty app"
        return if (clean != raw && !clean.startsWith("Plenty", ignoreCase = true)) "Plenty $clean" else clean
    }

    /** "Plenty Notes 0.20.0 feedback" (no version known: "Plenty Notes feedback"). */
    fun subject(app: String, version: String?): String =
        listOfNotNull(app.trim().ifEmpty { "Plenty app" }, version?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" ") + " feedback"

    /**
     * What the tick box adds, exactly as it's shown before the email app opens: the app and its version, the Android
     * version, the phone's make and model. Nothing else (no ids, no accounts).
     */
    fun details(app: String, version: String?, versionCode: Long?, android: String, sdk: Int, maker: String, model: String): String {
        val phone = listOf(maker.trim(), model.trim()).filter { it.isNotEmpty() }
            .let { if (it.size == 2 && it[1].startsWith(it[0], ignoreCase = true)) listOf(it[1]) else it }
            .joinToString(" ").ifEmpty { "?" }
        val v = (version?.takeIf { it.isNotBlank() } ?: "?") + (versionCode?.let { " ($it)" } ?: "")
        return "App: $app $v\nAndroid: $android (API $sdk)\nPhone: $phone"
    }

    /** The body: a few empty lines to write in, then the details under a line, only if they were ticked. */
    fun body(details: String?): String = if (details.isNullOrBlank()) "" else "\n\n\n--\n$details"

    /** mailto:support@plentysoftware.org?subject=…&body=… with everything encoded (RFC 6068). */
    fun mailto(address: String, subject: String, body: String): String {
        val q = listOfNotNull(
            "subject=" + encode(subject),
            body.takeIf { it.isNotEmpty() }?.let { "body=" + encode(it) },
        ).joinToString("&")
        return "mailto:" + encode(address).replace("%40", "@") + "?" + q
    }

    /** Percent-encodes everything but the unreserved characters, as UTF-8 (spaces are %20, never +). */
    fun encode(s: String): String {
        val out = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '.' || ch == '_' || ch == '~') {
                out.append(ch)
            } else {
                out.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 0xF])
            }
        }
        return out.toString()
    }
}
