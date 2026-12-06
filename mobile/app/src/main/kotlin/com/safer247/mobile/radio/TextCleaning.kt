package com.safer247.mobile.radio

/** Text after cleaning, and why it differs from what was typed. */
data class CleanedText(val text: String, val droppedUnsupported: Boolean, val cutToLimit: Boolean)

private val LINE_BREAK = Regex("\r\n|\r|\n")

/**
 * The one rule for anything typed that goes on the air: printable ASCII only (letters, digits,
 * punctuation, space) and at most [max] characters. Emoji, accents and curly quotes cannot be carried
 * by the radio packet, so they are dropped as they are typed instead of changing the message later.
 * A line break (typed or pasted) becomes a space: a message is one line on the air.
 *
 * Quick messages and report descriptions both use this, so the two cannot drift apart.
 */
fun cleanPrintableAscii(input: String, max: Int): CleanedText {
    val oneLine = input.replace(LINE_BREAK, " ")
    val ascii = oneLine.filter { it.code in 0x20..0x7E }
    val capped = ascii.take(max)
    return CleanedText(capped, droppedUnsupported = ascii.length != oneLine.length, cutToLimit = capped.length != ascii.length)
}
