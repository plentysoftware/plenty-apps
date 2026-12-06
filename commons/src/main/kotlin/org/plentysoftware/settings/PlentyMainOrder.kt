package org.plentysoftware.settings

/**
 * The order of every Plenty app's main settings page (agreed for 0.20.0), as plain data so it's tested on its own
 * (PlentyMainOrderTest) and [SharedPages.main] can't drift from it.
 */
object PlentyMainOrder {
    enum class Part {
        /** Plenty Connect (and Other ways to sync under it). */
        CONNECT,
        /** Your data, Backups, Recycle bin. */
        YOUR_DATA,
        /** The app's own sections. */
        APP,
        NOTIFICATIONS,
        /** Its own section, directly under Notifications. */
        PERMISSIONS,
        /** Make it yours, Accessibility, Language and region, Format. */
        LOOK,
        PRIVACY,
        /** Only when the app has real advanced settings. */
        ADVANCED,
        /** Help, Send feedback, About. */
        HELP,
    }

    /** The full order. */
    val ORDER: List<Part> = Part.values().toList()

    /**
     * The parts a main page shows, in order: [ORDER] without the ones the app has nothing for. [permissions] false:
     * an app that asks for nothing (Calculator) and chose to leave Permissions out.
     */
    fun parts(connect: Boolean, data: Boolean, app: Boolean, notifications: Boolean, advanced: Boolean, permissions: Boolean = true): List<Part> = ORDER.filter {
        when (it) {
            Part.CONNECT -> connect
            Part.YOUR_DATA -> data
            Part.APP -> app
            Part.NOTIFICATIONS -> notifications
            Part.PERMISSIONS -> permissions
            Part.ADVANCED -> advanced
            else -> true
        }
    }
}
