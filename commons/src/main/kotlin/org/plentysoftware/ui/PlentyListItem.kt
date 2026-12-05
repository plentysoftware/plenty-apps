package org.plentysoftware.ui

/**
 * One row of a picker or menu drawn as a Settings-style list ([PlentyDialogs.list], [PlentyDialogs.choose],
 * [PlentyMenu]): an optional icon tile, the name, a line under it (what it's set to, or a short note), a tick when
 * it's the one that's set now, and red words for the dangerous one.
 */
class PlentyListItem(
    val label: String,
    val value: String? = null,
    val icon: Int? = null,
    val danger: Boolean = false,
    val picked: Boolean = false,
    val enabled: Boolean = true,
    val onPick: () -> Unit,
)

/** The sizes and words of the list rows, kept apart from the drawing so they can be checked without a phone. */
object PlentyListRows {
    /** Rows are at least this tall, in dp: 56, or 64 with Bigger buttons (Accessibility). */
    fun minHeightDp(bigTouch: Boolean) = if (bigTouch) 64 else 56

    /** Where the thin line between rows starts, in dp: under the words, not under the icon tile. */
    fun dividerStartDp(anyIcon: Boolean) = if (anyIcon) 72 else 24

    /** [choices] as rows, the one at [picked] ticked (-1 or out of range: none). */
    fun fromChoices(choices: List<PlentyChoice>, picked: Int = -1): List<PlentyListItem> =
        choices.mapIndexed { i, c -> PlentyListItem(c.label, c.info, c.icon, c.danger, picked = i == picked, onPick = c.onPick) }

    /** What a screen reader says for a row (its role and "selected" are added by the row itself). */
    fun description(item: PlentyListItem): String =
        listOfNotNull(item.label, item.value?.takeIf { it.isNotBlank() }).joinToString(". ")
}
