package com.voxleaf.reader.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.Charset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArchiveTextTest {
    @Test
    fun `named characters become numbers and XML's own stay`() {
        val xml = "<p>A&nbsp;caf&eacute; &mdash; R&amp;D &unknownname; é</p>"
        assertEquals(
            "<p>A&#160;caf&#233; &#8212; R&amp;D   é</p>",
            String(withNumericEntities(xml.toByteArray()))
        )
    }

    @Test
    fun `text files from Windows Notepad keep their letters`() {
        val text = "“Hello,” she said — café.\nNext line."
        assertEquals(text, decodeText(text.toByteArray()))
        assertEquals(text, decodeText(text.replace("\n", "\r\n").toByteArray(Charset.forName("windows-1252"))))
        assertEquals(text, decodeText(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)))
        assertEquals(text, decodeText(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(Charsets.UTF_16BE)))
        assertFalse(looksBinary(text))
        assertTrue(looksBinary(decodeText(ByteArray(4000) { (it * 7 % 256).toByte() })))
    }

    @Test
    fun `text without a single full stop is stored in rows of a safe size and loses nothing`() {
        val endless = (1..60_000).joinToString(" ") { "word$it" }
        val rows = storedSentences(endless)
        assertTrue(rows.all { it.length <= 20_000 })
        assertEquals(endless, rows.joinToString(" "))
        assertEquals(listOf("One.", "Two!", "Three"), storedSentences("One. Two!  Three"))
    }
}
