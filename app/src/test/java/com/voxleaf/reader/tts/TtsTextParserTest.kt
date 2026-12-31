package com.voxleaf.reader.tts

import org.junit.Assert.assertEquals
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

    @Test
    fun `lone line breaks count only in text that is not wrapped to a width`() {
        val wrapped = "One.\nTwo."
        assertEquals(" ", TtsTextParser.separators(wrapped, TtsTextParser.sentences(wrapped)).first())
        val long = "A ${"very ".repeat(30)}long line.\nTwo."
        assertEquals("\n\n", TtsTextParser.separators(long, TtsTextParser.sentences(long)).first())
    }
}
