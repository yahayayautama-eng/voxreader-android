package com.voxleaf.reader.tts

object TtsTextParser {
    fun sentences(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return text
            .replace(Regex("[\\u0000-\\u001F&&[^\\n\\r\\t]]"), " ")
            // Chinese and Japanese end sentences with full-width marks and no following space, so
            // those split right after the mark (and any closing quote) instead of on whitespace.
            .split(Regex("(?<=[.!?])\\s+|(?<=[。！？][」』”]?)(?![」』”])"))
            .flatMap(::splitLongSentence)
            .filter(String::isNotBlank)
    }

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
    private const val MAX_WRAPPED_LINE = 120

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
