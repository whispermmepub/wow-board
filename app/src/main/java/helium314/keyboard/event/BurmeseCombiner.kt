// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.event

import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.common.Constants

/** Burmese Unicode composer inspired by MBoard's BurmeseComposition. */
class BurmeseCombiner : Combiner {
    private val raw = StringBuilder()

    override fun processEvent(previousEvents: ArrayList<Event>?, event: Event): Event {
        if (event.keyCode == KeyCode.DELETE) {
            if (raw.isEmpty()) return event
            raw.deleteCodePointBeforeEnd()
            return if (raw.isEmpty()) {
                reset()
                Event.createHardwareKeypressEvent(0x20, Constants.CODE_SPACE, 0, event, event.isKeyRepeat)
            } else Event.createConsumedEvent(event)
        }
        if (event.isFunctionalKeyEvent || isWhitespace(event)) {
            val suffix = if (isWhitespace(event)) String(Character.toChars(event.codePoint)) else ""
            return if (raw.isEmpty()) event else commitAndReset(event, suffix)
        }
        val input = event.text?.toString()
            ?: event.codePoint.takeIf { it >= 0 }?.let { String(Character.toChars(it)) }
        if (input.isNullOrEmpty()) return event
        if (input.any { it.code in 0x1000..0x109F || it.code in 0xAA60..0xAA7F || it.code in 0xA9E0..0xA9FF }) {
            raw.append(input)
            return Event.createConsumedEvent(event)
        }
        return if (raw.isEmpty()) event else commitAndReset(event, input)
    }

    override val combiningStateFeedback: CharSequence
        get() = convert(raw.toString())

    override fun reset() { raw.setLength(0) }

    private fun commitAndReset(event: Event, suffix: String = ""): Event {
        val text = convert(raw.toString()) + suffix
        reset()
        return Event.createSoftwareTextEvent(text, KeyCode.MULTIPLE_CODE_POINTS, event)
    }

    private fun isWhitespace(event: Event): Boolean =
        event.codePoint >= 0 && Character.isWhitespace(event.codePoint)

    private fun convert(input: String): String {
        if (input.isEmpty()) return ""
        val out = StringBuilder()
        val segment = StringBuilder()
        input.forEach { ch ->
            val cp = ch.code
            // MBoard treats ေ as the start of a new syllable. This is
            // essential when it is typed before the following consonant:
            // မ + ေ + ပ must render as မ + ပြေ, not မေ + ပြ.
            if (cp == 0x1031 && segment.any { isBase(it.code) }) {
                out.append(convertSegment(segment.toString()))
                segment.setLength(0)
            }
            if (isBase(cp) && segment.any { isBase(it.code) } && segment.lastCodePoint() != 0x1039) {
                out.append(convertSegment(segment.toString()))
                segment.setLength(0)
            }
            segment.append(ch)
        }
        out.append(convertSegment(segment.toString()))
        return out.toString()
    }

    private fun convertSegment(segment: String): String {
        if (segment.isEmpty()) return ""
        val cps = segment.map { it.code }.filter { it != 0x200C }.toMutableList()
        val firstBase = cps.indexOfFirst(::isBase)
        if (firstBase < 0) return segment
        val hasPrebaseE = cps.take(firstBase).any { it == 0x1031 }
        val basePart = listOf(cps[firstBase])
        val marks = cps.drop(firstBase + 1).toMutableList()
        if (hasPrebaseE) marks.add(0x1031)
        marks.sortWith(compareBy { markOrder(it) })
        val result = StringBuilder()
        basePart.forEach(result::appendCodePoint)
        marks.forEach(result::appendCodePoint)
        return result.toString()
    }

    private fun isBase(cp: Int): Boolean = cp in 0x1000..0x102A || cp == 0x103F

    private fun markOrder(cp: Int): Int = when (cp) {
        0x103B -> 10
        0x103C -> 20
        0x103D -> 30
        0x103E -> 40
        0x1031 -> 45
        0x102D, 0x102E -> 50
        0x102F, 0x1030 -> 60
        0x1032, 0x1036 -> 70
        0x102B, 0x102C -> 80
        0x1037 -> 90
        0x103A -> 100
        0x1039 -> 110
        0x1038 -> 120
        else -> 200
    }

    private fun StringBuilder.lastCodePoint(): Int =
        if (isEmpty()) -1 else codePointBefore(length)

    private fun StringBuilder.deleteCodePointBeforeEnd() {
        if (isNotEmpty()) delete(length - Character.charCount(codePointBefore(length)), length)
    }
}
