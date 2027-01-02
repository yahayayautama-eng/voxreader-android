package com.voxleaf.reader.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsTextParserTest {
    @Test
    fun `english splits on terminal punctuation followed by whitespace`() {
        assertEquals(listOf("One.", "Two?", "Three!"), TtsTextParser.sentences("One. Two? Three!"))
    }

    @Test
    fun `chinese splits after full-width marks and keeps closing quotes with their sentence`() {
        assertEquals(
            listOf("今天下雨了。", "他说：「我们走吧！」", "好吗？"),
            TtsTextParser.sentences("今天下雨了。他说：「我们走吧！」好吗？")
        )
    }

    @Test
    fun `running text joins chinese sentences without a space and english ones with one`() {
        assertEquals("", TtsTextParser.separatorAfter("他说：「我们走吧！」"))
        assertEquals("", TtsTextParser.separatorAfter("今天下雨了。"))
        assertEquals(" ", TtsTextParser.separatorAfter("He said “go.”"))
        assertEquals(" ", TtsTextParser.separatorAfter("One."))
    }

    @Test
    fun `a blank line in the chapter becomes a paragraph break on the page`() {
        val text = "One. Two\nstill two.\n\nThree."
        val sentences = TtsTextParser.sentences(text)
        assertEquals(listOf("One.", "Two still two.", "Three."), sentences)
        assertEquals(listOf(" ", "\n\n", " "), TtsTextParser.separators(text, sentences))
    }

    @Test
    fun `dialogue splits after the closing quote and at every paragraph`() {
        val text = "“I cannot bear it.” She wept.\n\n“Go!” he said\n\n“Why?”\n\n“Because.”"
        val sentences = TtsTextParser.sentences(text, splitDialogue = true)
        assertEquals(listOf("“I cannot bear it.”", "She wept.", "“Go!” he said", "“Why?”", "“Because.”"), sentences)
        assertEquals(listOf(" ", "\n\n", "\n\n", "\n\n", " "), TtsTextParser.separators(text, sentences))
    }

    /** A 400-character opening sentence meant half a minute of speech had to be made before any was heard. */
    @Test
    fun `a long opening is handed over in short pieces that lose nothing`() {
        val long = "It was, as far as anyone in the village could remember, the coldest morning of the year, " +
            "and the river had frozen from one bank to the other in a single night without a sound"
        val pieces = TtsTextParser.pieces(listOf(long, "Short one."))
        assertTrue(pieces.first().second.length in 20..60)
        assertEquals(long, pieces.filter { it.first == 0 }.joinToString(" ") { it.second })
        assertEquals(1 to "Short one.", pieces.last())
        assertEquals("Commas come first", ',', pieces.first().second.last())
        val unbroken = "x".repeat(450)
        assertEquals(unbroken, TtsTextParser.pieces(listOf(unbroken)).joinToString("") { it.second })
    }

    @Test
    fun `lone line breaks count only in text that is not wrapped to a width`() {
        val wrapped = "One.\nTwo."
        assertEquals(" ", TtsTextParser.separators(wrapped, TtsTextParser.sentences(wrapped)).first())
        val long = "A ${"very ".repeat(30)}long line.\nTwo."
        assertEquals("\n\n", TtsTextParser.separators(long, TtsTextParser.sentences(long)).first())
    }
}
