package com.voxleaf.reader.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Real PDF files, made here: what a phone gets from a mail, a scanner or a half finished download. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfBookParserTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() = PDFBoxResourceLoader.init(context)

    private data class Line(val text: String, val size: Float = 11f)

    private fun pdf(vararg pages: List<Line>, change: (PDDocument) -> Unit = {}): File {
        val file = File.createTempFile("made", ".pdf")
        PDDocument().use { document ->
            pages.forEach { lines ->
                val page = PDPage()
                document.addPage(page)
                PDPageContentStream(document, page).use { content ->
                    lines.forEachIndexed { index, line ->
                        content.beginText()
                        content.setFont(PDType1Font.HELVETICA, line.size)
                        content.newLineAtOffset(72f, 720f - index * 24f)
                        content.showText(line.text)
                        content.endText()
                    }
                }
            }
            change(document)
            document.save(file)
        }
        return file
    }

    private fun prose(page: Int) = (1..10).map { Line("Sentence $it of page $page has enough words to look like prose.") }

    @Test
    fun `text and headings come out as lines`() = runTest {
        val result = PdfBookParser.parse(context, pdf(listOf(Line("A Book About Rivers")) + prose(1), listOf(Line("Chapter One", 20f)) + prose(2), listOf(Line("Chapter Two", 20f)) + prose(3)))
        assertEquals(3, result.pages.size)
        assertTrue(result.lines.any { it.text == "Chapter One" })

        val sections = PdfBookParser.sectionsFromFontSize(result.lines, "Opening")!!
        assertEquals(listOf("Opening", "Chapter One", "Chapter Two"), sections.map { it.title })
        assertTrue(sections.first().content.startsWith("A Book About Rivers"))
    }

    @Test
    fun `a scanned page inside an ordinary PDF is recognised, not skipped`() = runTest {
        val scanner = mockk<OcrScanner>()
        coEvery { scanner.recognize(any()) } returns "Read from the picture."
        val steps = mutableListOf<Float>()
        val result = PdfBookParser.parse(context, pdf(prose(1), emptyList(), prose(3)), scanner) { steps += it }
        assertEquals("Read from the picture.", result.pages[1])
        assertEquals(listOf(0f, 1f), steps)
    }

    @Test
    fun `an empty PDF, a damaged one and half of one each say so`() {
        val whole = pdf(prose(1)).readBytes()
        val scanner = mockk<OcrScanner>()
        coEvery { scanner.recognize(any()) } returns ""
        listOf(
            pdf(emptyList()),
            File.createTempFile("half", ".pdf").apply { writeBytes(whole.copyOf(whole.size / 3)) },
            File.createTempFile("noise", ".pdf").apply { writeText("this is not a pdf at all") }
        ).forEach { file ->
            assertThrows(PdfBookParser.ParseException::class.java) { runTest { PdfBookParser.parse(context, file, scanner) } }
        }
    }

    @Test
    fun `a PDF that only forbids printing is read, one with a password says so`() = runTest {
        fun protected(password: String) = pdf(prose(1)) { document ->
            val permission = AccessPermission().apply { setCanPrint(false) }
            document.protect(StandardProtectionPolicy("owner", password, permission).apply { encryptionKeyLength = 128 })
        }
        assertTrue(PdfBookParser.parse(context, protected("")).pages.first().startsWith("Sentence 1"))
        val problem = runCatching { PdfBookParser.parse(context, protected("secret")) }.exceptionOrNull()
        assertTrue(problem is PdfBookParser.ParseException && "Password" in problem.message!!)
    }

    @Test(timeout = 60_000)
    fun `bookmarks linked in a circle do not hang the import`() = runTest {
        val file = pdf(prose(1), prose(2)) { document ->
            val outline = PDDocumentOutline()
            document.documentCatalog.documentOutline = outline
            val items = (0..1).map { index ->
                PDOutlineItem().apply {
                    title = "Part ${index + 1}"
                    setDestination(document.getPage(index))
                }
            }
            items.forEach(outline::addLast)
            items[1].cosObject.setItem("Next", items[0].cosObject)
            items[1].cosObject.setItem("First", items[0].cosObject)
        }
        assertEquals(listOf("Part 1", "Part 2"), PdfBookParser.parse(context, file).outline.map { it.title })
    }

    @Test
    fun `cancelling during recognition is not taken for a damaged file`() = runTest {
        val scanner = mockk<OcrScanner>()
        coEvery { scanner.recognize(any()) } throws CancellationException("cancelled")
        val result = runCatching { PdfBookParser.parse(context, pdf(emptyList()), scanner) }
        assertTrue(result.exceptionOrNull() is CancellationException)
    }

    @Test
    fun `running headers are left out of the lines as well`() {
        val lines = (0..3).flatMap { page ->
            listOf("RIVERS", "Text $page", "${page + 1}").map { PdfBookParser.TextLine(it, 11f, page) }
        }
        val pages = (0..3).map { "RIVERS\nText $it\n${it + 1}" }
        val cleaned = PdfBookParser.stripRunningHeaders(pages)
        assertEquals(listOf("Text 0", "Text 1", "Text 2", "Text 3"), PdfBookParser.stripRunningLines(lines, pages, cleaned).map { it.text })
    }
}
