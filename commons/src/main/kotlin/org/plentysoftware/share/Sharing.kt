package org.plentysoftware.share

import android.content.Context
import org.plentysoftware.connect.Connect
import org.fossify.commons.R

/**
 * Who something is shared with, the same in every Plenty app and on the server (see the server's parseShare):
 *
 *   "private"                          only you (kept on your account, backed up and synced to your other phones)
 *   "household" / "household:view"     everyone in the household, who can edit / only see it
 *   "household:view;<id>=edit"         everyone, with exceptions (everyone sees it, Emily can edit)
 *   "people:<id>=edit,<id>=view"       just some people, each with their own rights
 *
 * "Can edit" means adding, changing and deleting what's in it. Only the owner changes who it's shared with, or
 * deletes the whole thing. Something kept on this phone only isn't on the server at all, so has no share.
 */
object Sharing {
    const val EDIT = "edit"
    const val VIEW = "view"
    const val PRIVATE = "private"

    enum class Kind { PRIVATE, HOUSEHOLD, PEOPLE }

    /** [rights]: person id → [EDIT] or [VIEW] (for HOUSEHOLD, only the exceptions to [everyone]). */
    data class Spec(val kind: Kind, val everyone: String = VIEW, val rights: Map<String, String> = emptyMap()) {
        val isShared get() = kind != Kind.PRIVATE

        /** What [person] can do (not counting owning it): [EDIT], [VIEW] or null. */
        fun rightOf(person: String?): String? = when (kind) {
            Kind.HOUSEHOLD -> person?.let { rights[it] } ?: everyone
            Kind.PEOPLE -> person?.let { rights[it] }
            Kind.PRIVATE -> null
        }
    }

    fun parse(share: String?): Spec {
        val raw = share ?: PRIVATE
        val base0 = raw.substringBefore(';')
        val extra = raw.substringAfter(';', "")
        var base = base0
        var view = false
        if (base.endsWith(":view")) {
            view = true
            base = base.removeSuffix(":view")
        }
        fun parts(s: String, dflt: String) = LinkedHashMap<String, String>().also { m ->
            s.split(',').filter { it.isNotBlank() }.forEach { p ->
                val id = p.substringBefore('=')
                val r = p.substringAfter('=', "")
                if (id.isNotEmpty()) m[id] = if (r == VIEW || r == EDIT) r else dflt
            }
        }
        return when {
            base == "household" -> Spec(Kind.HOUSEHOLD, if (view) VIEW else EDIT, parts(extra, if (view) VIEW else EDIT))
            base.startsWith("people:") -> parts(base.removePrefix("people:"), if (view) VIEW else EDIT).let { m ->
                if (m.isEmpty()) Spec(Kind.PRIVATE) else Spec(Kind.PEOPLE, VIEW, m)
            }
            else -> Spec(Kind.PRIVATE)
        }
    }

    fun format(s: Spec): String = when (s.kind) {
        Kind.PRIVATE -> PRIVATE
        Kind.HOUSEHOLD -> {
            val ex = s.rights.filter { it.value != s.everyone }.map { "${it.key}=${it.value}" }
            "household" + (if (s.everyone == VIEW) ":view" else "") + (if (ex.isEmpty()) "" else ";" + ex.joinToString(","))
        }
        Kind.PEOPLE -> if (s.rights.isEmpty()) PRIVATE else "people:" + s.rights.entries.joinToString(",") { "${it.key}=${it.value}" }
    }

    fun isShared(share: String?) = parse(share).isShared

    /** Can [me] change something [owner] owns, shared this way? Owners always can (the household's: its admins). */
    fun canEdit(share: String?, owner: String?, me: String?): Boolean =
        owner.isNullOrEmpty() || owner == me || parse(share).rightOf(me) == EDIT

    /** Everyone on the server you can share with (not you), as last heard from it. */
    fun people(context: Context): List<Pair<String, String>> {
        val c = Connect.client(context)
        val me = c.personId
        return c.people.filter { it.first != me }
    }

    private fun names(list: List<String>, context: Context): String = when (list.size) {
        0 -> ""
        1 -> list[0]
        else -> list.dropLast(1).joinToString(", ") + " " + context.getString(R.string.plenty_share_and) + " " + list.last()
    }

    /** In words: "Only you", "Everyone in the household (view only)", "Emily can edit, Dad can view". */
    fun label(context: Context, share: String?): String {
        val s = parse(share)
        val who = Connect.client(context).people.toMap()
        fun name(id: String) = who[id] ?: context.getString(R.string.plenty_share_someone)
        return when (s.kind) {
            Kind.PRIVATE -> context.getString(R.string.plenty_share_only_you)
            Kind.HOUSEHOLD -> {
                val base = context.getString(if (s.everyone == EDIT) R.string.plenty_share_everyone_edit else R.string.plenty_share_everyone_view)
                val ex = s.rights.filter { it.value != s.everyone }.keys.map { name(it) }
                if (ex.isEmpty()) base else base + ", " + context.getString(if (s.everyone == EDIT) R.string.plenty_share_but_view else R.string.plenty_share_but_edit, names(ex, context))
            }
            Kind.PEOPLE -> {
                val edit = s.rights.filter { it.value == EDIT }.keys.map { name(it) }
                val view = s.rights.filter { it.value == VIEW }.keys.map { name(it) }
                listOfNotNull(
                    edit.takeIf { it.isNotEmpty() }?.let { context.getString(R.string.plenty_share_can_edit_n, names(it, context)) },
                    view.takeIf { it.isNotEmpty() }?.let { context.getString(R.string.plenty_share_can_view_n, names(it, context)) },
                ).joinToString(", ")
            }
        }
    }
}
