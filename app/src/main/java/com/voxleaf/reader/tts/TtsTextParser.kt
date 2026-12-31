package com.voxleaf.reader.tts

import com.voxleaf.reader.BuildConfig

object TtsTextParser {
    /**
     * [splitDialogue] also ends a sentence at a blank line and after a closing quote (`he said.” She`),
     * so a page of dialogue is not read and highlighted as one block. Bookmarks and highlights are
     * stored by sentence number, so the Huawei build, which has readers' marks already, stays without it.
     */
    fun sentences(text: String, splitDialogue: Boolean = BuildConfig.WINDOWS_VOICES): List<String> {
        if (text.isBlank()) return emptyList()
        val blocks = if (splitDialogue) text.split(PARAGRAPH_GAP).flatMap { it.split(AFTER_QUOTE) } else listOf(text)
        return blocks.flatMap(::sentencesIn)
    }

    private fun sentencesIn(text: String): List<String> =
        text
            .replace(Regex("[\\u0000-\\u001F&&[^\\n\\r\\t]]"), " ")
            // Chinese and Japanese end sentences with full-width marks and no following space, so
            // those split right after the mark (and any closing quote) instead of on whitespace.
            .split(Regex("(?<=[.!?])\\s+|(?<=[。！？][」』”]?)(?![」』”])"))
            .flatMap(::splitLongSentence)
            .filter(String::isNotBlank)

    /**
     * What goes between [previous] and the next sentence when they are shown as running text:
     * a space after English, nothing after Chinese, which never puts spaces between sentences.
     */
    fun separatorAfter(previous: String): String {
        val last = previous.trimEnd('”', '」', '』').lastOrNull() ?: return " "
        val cjk = Character.UnicodeScript.of(last.code) == Character.UnicodeScript.HAN ||
            last in '　'..'〿' || last in '＀'..'￯'
        return if (cjk) "" else " "
    }

    /**
     * What to show between each of [sentences] and the next: a blank line where [text] starts a new
     * paragraph, otherwise the ordinary gap. Splitting for speech throws line breaks away, so they
     * are found again by walking the original text one visible character at a time.
     */
    fun separators(text: String, sentences: List<String>): List<String> {
        val blankLines = PARAGRAPH_GAP.containsMatchIn(text)
        // Files wrapped at a fixed width break lines mid-sentence, so a lone line break only counts
        // where the text has no blank lines and some line is clearly longer than any fixed width.
        val lineBreaks = !blankLines && text.lineSequence().any { it.length > MAX_WRAPPED_LINE }
        fun Char.isGap() = isWhitespace() || this < ' '
        var position = 0
        return sentences.map { sentence ->
            var remaining = sentence.count { !it.isGap() }
            while (remaining > 0 && position < text.length) {
                if (!text[position].isGap()) remaining--
                position++
            }
            val gapStart = position
            while (position < text.length && text[position].isGap()) position++
            val gap = text.substring(gapStart, position)
            val newParagraph = if (blankLines) PARAGRAPH_GAP.containsMatchIn(gap) else lineBreaks && '\n' in gap
            if (newParagraph) "\n\n" else separatorAfter(sentence)
        }
    }

    private val PARAGRAPH_GAP = Regex("\\n[ \\t\\r]*\\n")
    private val AFTER_QUOTE = Regex("(?<=[.!?][”’\"])\\s+(?=[“‘\"]?\\p{Lu})")
    private const val MAX_WRAPPED_LINE = 120

    /** False for a line of asterisks, a lone bullet and the like, which no voice can say. */
    fun isSpeakable(text: String): Boolean = text.any(Char::isLetterOrDigit)

    /**
     * Cuts [sentences] into the pieces handed to the voice, each with the index of its sentence.
     *
     * No piece is heard before all of it has been made, so the first one is short and each later one
     * may be longer: while one plays, the next, somewhat longer one gets made. Cuts fall at a comma or
     * the like where there is one. A sentence in [knownCuts] is cut as it was before.
     */
    fun pieces(sentences: List<String>, knownCuts: Map<Int, List<String>> = emptyMap()): List<Pair<Int, String>> {
        val result = mutableListOf<Pair<Int, String>>()
        sentences.forEachIndexed { index, sentence ->
            knownCuts[index]?.let { cut ->
                cut.mapTo(result) { index to it }
                return@forEachIndexed
            }
            var rest = sentence
            while (true) {
                val limit = PIECE_LIMITS.getOrElse(result.size) { PIECE_LIMITS.last() }
                if (rest.length <= limit) break
                val cut = cutPoint(rest, limit)
                result += index to rest.substring(0, cut).trim()
                rest = rest.substring(cut).trim()
            }
            if (rest.isNotEmpty()) result += index to rest
        }
        return result
    }

    private fun cutPoint(text: String, limit: Int): Int {
        val clause = CLAUSE_END.findAll(text.take(limit)).map { it.range.last + 1 }.lastOrNull { it >= MIN_PIECE }
        if (clause != null) return clause
        return text.lastIndexOf(' ', limit).takeIf { it >= MIN_PIECE } ?: limit
    }

    private val PIECE_LIMITS = listOf(60, 90, 140, 200)
    private const val MIN_PIECE = 20
    private val CLAUSE_END = Regex("[,;:)–—](?= )|[，、；：]")

    private fun splitLongSentence(sentence: String): List<String> {
        val normalized = sentence.replace(Regex("\\s+"), " ").trim()
        if (normalized.length <= MAX_TTS_CHARS) return listOf(normalized)
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        normalized.split(' ').forEach { word ->
            if (current.isNotEmpty() && current.length + word.length + 1 > MAX_TTS_CHARS) {
                chunks += current.toString()
                current.clear()
            }
            if (word.length > MAX_TTS_CHARS) {
                if (current.isNotEmpty()) {
                    chunks += current.toString()
                    current.clear()
                }
                chunks += word.chunked(MAX_TTS_CHARS)
            } else {
                if (current.isNotEmpty()) current.append(' ')
                current.append(word)
            }
        }
        if (current.isNotEmpty()) chunks += current.toString()
        return chunks
    }

    // Both engines take a full sentence fine; this only guards against pathological input
    // (a run-on with no punctuation) so the split still exists as a safety net, not a norm.
    private const val MAX_TTS_CHARS = 500
}
