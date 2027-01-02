package com.voxleaf.reader.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EpubParserTest {

    private fun createZipFile(entries: Map<String, String>): File {
        val file = File.createTempFile("test_epub", ".epub")
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray())
                zos.closeEntry()
            }
        }
        return file
    }

    @Test
    fun `parse valid epub extracts title and text`() {
        val containerXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                <rootfiles>
                    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                </rootfiles>
            </container>
        """.trimIndent()

        val contentOpf = """
            <?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:title>Test EPUB</dc:title>
                    <dc:creator>EPUB Author</dc:creator>
                </metadata>
                <manifest>
                    <item id="chapter1" href="chapter1.xhtml" media-type="application/xhtml+xml"/>
                </manifest>
                <spine>
                    <itemref idref="chapter1"/>
                </spine>
            </package>
        """.trimIndent()

        val chapter1Xhtml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml">
            <head><title>Chapter 1</title></head>
            <body>
                <h1>Chapter 1 Title</h1>
                <p>Hello EPUB world.</p>
                <ul>
                    <li>List item EPUB</li>
                </ul>
            </body>
            </html>
        """.trimIndent()

        val file = createZipFile(mapOf(
            "META-INF/container.xml" to containerXml,
            "OEBPS/content.opf" to contentOpf,
            "OEBPS/chapter1.xhtml" to chapter1Xhtml
        ))

        val result = EpubParser.parse(file)
        
        assertEquals("Test EPUB", result.title)
        assertEquals("EPUB Author", result.author)
        assertEquals(3, result.paragraphs.size)
        
        assertEquals("Chapter 1 Title", result.paragraphs[0].text)
        assertTrue(result.paragraphs[0].isHeading)
        
        assertEquals("Hello EPUB world.", result.paragraphs[1].text)
        assertTrue(!result.paragraphs[1].isHeading)
        
        assertEquals("- List item EPUB", result.paragraphs[2].text)
    }

    @Test
    fun `parse epub with missing container throws exception`() {
        val file = createZipFile(mapOf("OEBPS/content.opf" to "<package></package>"))
        assertThrows(EpubParser.ParseException::class.java) {
            EpubParser.parse(file)
        }
    }

    /** A book of [chapters] (file name to page), as far as the reader cares. */
    private fun book(vararg chapters: Pair<String, String>, extra: Map<String, String> = emptyMap()): File {
        val items = chapters.indices.joinToString("") { i -> "<item id=\"c$i\" href=\"${chapters[i].first.replace(" ", "%20")}\"/>" }
        val spine = chapters.indices.joinToString("") { i -> "<itemref idref=\"c$i\"/>" }
        return createZipFile(
            mapOf(
                "META-INF/container.xml" to "<container><rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>",
                "OEBPS/content.opf" to "<package><metadata><dc:title>Book</dc:title></metadata><manifest>$items</manifest><spine>$spine</spine></package>"
            ) + chapters.associate { "OEBPS/${it.first}" to it.second } + extra
        )
    }

    private fun page(body: String) =
        "<?xml version=\"1.0\"?><!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.1//EN\" \"http://www.w3.org/TR/xhtml11/DTD/xhtml11.dtd\"><html><head><title>T</title></head><body>$body</body></html>"

    private fun texts(file: File) = EpubParser.parse(file).paragraphs.map { it.text }

    @Test
    fun `a named character does not end the chapter there`() {
        assertEquals(
            listOf("Before the space.", "After it — all of this.", "The end."),
            texts(book("a.xhtml" to page("<p>Before&nbsp;the space.</p><p>After it &mdash; all of this.</p><p>The end.</p>")))
        )
    }

    @Test
    fun `text outside paragraphs is read once and in order`() {
        assertEquals(
            listOf("Loose words", "a paragraph", "more loose words", "Quoted.", "Cell one", "Cell two", "- Item"),
            texts(
                book(
                    "a.xhtml" to page(
                        "<div>Loose words<p>a <b>para</b>graph</p>more loose words</div><blockquote>Quoted.</blockquote>" +
                            "<table><tr><td>Cell one</td><td>Cell two</td></tr></table><ul><li><p>Item</p></li></ul>" +
                            "<script>var never = 1;</script><nav><ol><li>Contents</li></ol></nav>"
                    )
                )
            )
        )
    }

    @Test
    fun `a chapter file with a space in its name is found`() {
        assertEquals(listOf("One.", "Two."), texts(book("chapter 1.xhtml" to page("<p>One.</p>"), "chapter 2.xhtml" to page("<p>Two.</p>"))))
    }

    @Test
    fun `a page with broken markup is still read to its end`() {
        assertEquals(
            listOf("First.", "Second & third.", "Last."),
            texts(book("a.xhtml" to "<html><body><p>First.</p><p>Second & third.<br></p><p>Last.</p></body></html>"))
        )
    }

    @Test
    fun `a half downloaded file says it is damaged`() {
        val whole = book("a.xhtml" to page("<p>One.</p>")).readBytes()
        val half = File.createTempFile("half", ".epub").apply { writeBytes(whole.copyOf(whole.size / 2)) }
        assertThrows(EpubParser.ParseException::class.java) { EpubParser.parse(half) }
    }

    @Test
    fun `a protected book says so`() {
        val file = book("a.xhtml" to "\u0001\u0002\u0003", extra = mapOf("META-INF/encryption.xml" to "<encryption/>"))
        val problem = assertThrows(EpubParser.ParseException::class.java) { EpubParser.parse(file) }
        assertTrue(problem.message!!.contains("password"))
    }
}
