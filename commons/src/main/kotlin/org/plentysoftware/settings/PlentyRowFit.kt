package org.plentysoftware.settings

/**
 * Whether a settings row's name was broken in the middle of a word when it was laid out. Plain Kotlin (no Android),
 * so it's tested on its own (PlentyRowFitTest).
 */
object PlentyRowFit {
    /** [lineEnds]: where each laid-out line ends (Layout.getLineEnd). True if any line but the last ends inside a word. */
    fun breaksWord(text: String, lineEnds: List<Int>): Boolean = lineEnds.dropLast(1).any { end ->
        end in 1 until text.length && !text[end - 1].isWhitespace() && !text[end].isWhitespace() && text[end - 1] != '-' && text[end - 1] != '/'
    }
}
