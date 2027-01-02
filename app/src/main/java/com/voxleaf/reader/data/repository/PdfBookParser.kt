package com.voxleaf.reader.data.repository

import android.content.Context
import android.graphics.Bitmap
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

object PdfBookParser {
    private const val MAX_PAGES = 5_000
    private const val MAX_MEMORY_BYTES = 48L * 1024 * 1024
    private const val OCR_SCALE = 1.5f
    private const val MAX_BOOKMARKS = 5_000
    private const val MAX_BOOKMARK_DEPTH = 16

    class ParseException(message: String) : Exception(message)

    /** A top-level bookmark: the document's own idea of where a chapter starts. */
    data class OutlineEntry(val title: String, val startPage: Int)

    data class PdfResult(
        val title: String?,
        val author: String?,
        /** One entry per document page, blanks included, so [outline] page indices stay aligned. */
        val pages: List<String>,
        val outline: List<OutlineEntry>,
        /** Every extracted line with its type size; empty for OCR'd pages, which carry no font data. */
        val lines: List<TextLine>,
        val coverBitmap: Bitmap?
    )

    suspend fun parse(
        context: Context,
        file: File,
        ocrScanner: OcrScanner? = null,
        onProgress: (suspend (Float) -> Unit)? = null
    ): PdfResult {
        PDFBoxResourceLoader.init(context.applicationContext)
        return try {
            // A long book with pictures goes to a file past this much, not to the phone's memory.
            val memory = MemoryUsageSetting.setupMixed(MAX_MEMORY_BYTES).setTempDir(context.cacheDir)
            PDDocument.load(file, memory).use { document ->
                // Many books only forbid printing and open without a password. Reading aloud is its own permission.
                if (document.isEncrypted && !document.currentAccessPermission.canExtractForAccessibility()) {
                    throw ParseException("Password-protected PDFs are not supported.")
                }
                val totalPages = document.numberOfPages
                if (totalPages > MAX_PAGES) {
                    throw ParseException("PDF has too many pages. Maximum supported size is $MAX_PAGES pages.")
                }
                val stripper = LineCapturingStripper()
                val extractedPages = mutableListOf<String>()
                for (pageNumber in 1..totalPages) {
                    currentCoroutineContext().ensureActive()
                    stripper.startPage = pageNumber
                    stripper.endPage = pageNumber
                    val text = stripper.getText(document)
                        .replace(Regex("\r\n?"), "\n")
                        .replace(Regex("[ \t]+"), " ")
                        .lines()
                        .joinToString("\n") { it.trim() }
                        .replace(Regex("\n{3,}"), "\n\n")
                        .trim()
                    extractedPages += text
                }

                // Pages without text may be pictures of text: a whole scanned book, or a few pages of one.
                val blankPages = extractedPages.indices.filter { extractedPages[it].isBlank() }
                val finalPages = extractedPages.toMutableList()
                if (ocrScanner != null && blankPages.isNotEmpty()) {
                    val renderer = PDFRenderer(document)
                    blankPages.forEachIndexed { done, pageIndex ->
                        currentCoroutineContext().ensureActive()
                        onProgress?.invoke(done.toFloat() / blankPages.size)
                        finalPages[pageIndex] = try {
                            val picture = renderer.renderImage(pageIndex, OCR_SCALE)
                            try {
                                ocrScanner.recognize(picture).trim()
                            } finally {
                                picture.recycle()
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            ""
                        }
                    }
                    onProgress?.invoke(1f)
                }
                val recognized = blankPages.any { finalPages[it].isNotBlank() }

                if (finalPages.none { it.isNotBlank() }) {
                    throw ParseException("No selectable text found in this PDF.")
                }
                val coverBitmap = try {
                    PDFRenderer(document).renderImage(0)
                } catch (_: Exception) {
                    null
                }
                PdfResult(
                    title = document.documentInformation?.title?.trim(),
                    author = document.documentInformation?.author?.trim(),
                    pages = finalPages,
                    outline = readOutline(document),
                    // Empty when any page came from OCR: rendered pixels carry no font metrics, so chapters
                    // found by type size would leave those pages out.
                    lines = if (recognized) emptyList() else stripper.lines,
                    coverBitmap = coverBitmap
                )
            }
        } catch (exception: ParseException) {
            throw exception
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: InvalidPasswordException) {
            throw ParseException("Password-protected PDFs are not supported.")
        } catch (_: StackOverflowError) {
            throw ParseException("Could not read this PDF. It may be damaged or unsupported.")
        } catch (_: Exception) {
            throw ParseException("Could not read this PDF. It may be damaged or unsupported.")
        }
    }

    private fun readOutline(document: PDDocument): List<OutlineEntry> = try {
        // A damaged file can link its bookmarks in a circle, so each one is visited once.
        val visited = mutableSetOf<Any>()
        fun entries(first: PDOutlineItem?, depth: Int): List<OutlineEntry> = buildList {
            var item = first
            while (item != null && visited.size < MAX_BOOKMARKS && visited.add(item.cosObject)) {
                val title = item.title?.trim().orEmpty()
                val page = runCatching { item.findDestinationPage(document) }.getOrNull()
                val index = page?.let { document.pages.indexOf(it) } ?: -1
                if (title.isNotEmpty() && index >= 0) add(OutlineEntry(title, index))
                if (depth < MAX_BOOKMARK_DEPTH) addAll(entries(item.firstChild, depth + 1))
                item = item.nextSibling
            }
        }
        entries(document.documentCatalog.documentOutline?.firstChild, 0)
            .sortedBy { it.startPage }
            .distinctBy { it.startPage }
    } catch (_: Exception) {
        emptyList()
    }

    /**
     * Strips running headers, footers, and standalone page numbers from extracted PDF pages.
     * Running headers are detected by comparing the first/last lines across consecutive pages.
     */
    fun stripRunningHeaders(pages: List<String>): List<String> {
        if (pages.size < 3) return pages

        // Detect repeated first lines (running headers)
        val firstLines = pages.map { it.lines().firstOrNull()?.trim().orEmpty() }
        val lastLines = pages.map { it.lines().lastOrNull()?.trim().orEmpty() }

        // A line is a running header if it appears as the first line on >= 30% of non-blank pages
        val firstLineCounts = firstLines.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
        val threshold = (pages.count { it.isNotBlank() } * 0.30).toInt().coerceAtLeast(3)
        val headerLines = firstLineCounts.filter { it.value >= threshold }.keys

        // Same for last lines (running footers)
        val lastLineCounts = lastLines.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
        val footerLines = lastLineCounts.filter { it.value >= threshold }.keys

        // Standalone page number regex (top or bottom of page)
        val pageNumberRegex = Regex("""^\s*(?:page\s*)?[0-9]{1,4}\s*$""", RegexOption.IGNORE_CASE)

        return pages.map { pageText ->
            val lines = pageText.lines().toMutableList()
            // Strip header
            if (lines.isNotEmpty() && (headerLines.contains(lines.first().trim()) || pageNumberRegex.matches(lines.first().trim()))) {
                // removeAt, not removeFirst()/removeLast(): those are API 35+ and throw
                // NoSuchMethodError below it, which is every device older than Android 15.
                lines.removeAt(0)
            }
            // Strip footer
            if (lines.isNotEmpty() && (footerLines.contains(lines.last().trim()) || pageNumberRegex.matches(lines.last().trim()))) {
                lines.removeAt(lines.lastIndex)
            }
            lines.joinToString("\n").trim()
        }
    }

    /**
     * One extracted line with the type size it was set in.
     *
     * Font size is the signal that separates a heading from a running header: both repeat near the
     * top of a page and both are short, but a heading is set larger than the body and a running
     * header is not. Plain text extraction discards this, which is why heading detection downstream
     * had only the words themselves to go on.
     */
    data class TextLine(val text: String, val fontSize: Float, val pageIndex: Int)

    /**
     * Captures each line's type size alongside its text.
     *
     * [PDFTextStripper.getText] flattens [writeString] into a plain string and drops the geometry
     * PDFBox has already computed, so this subscribes to the callback instead of re-parsing anything.
     */
    private class LineCapturingStripper : PDFTextStripper() {
        val lines = mutableListOf<TextLine>()
        private val words = mutableListOf<String>()
        private val sizes = mutableListOf<Float>()

        // PDFBox hands over one word at a time, so a line is only complete at its separator.
        override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
            if (text.isNotBlank()) {
                words += text.trim()
                textPositions.mapTo(sizes) { it.fontSizeInPt }
            }
            super.writeString(text, textPositions)
        }

        override fun writeLineSeparator() {
            endLine()
            super.writeLineSeparator()
        }

        override fun endPage(page: PDPage) {
            endLine()
            super.endPage(page)
        }

        private fun endLine() {
            // The median glyph size, not the maximum: a body line that opens with a drop cap or
            // carries an inline symbol would otherwise be promoted to a heading.
            val measured = sizes.filter { it > 0f }.sorted()
            if (words.isNotEmpty() && measured.isNotEmpty()) {
                lines += TextLine(words.joinToString(" "), measured[measured.size / 2], currentPageNo - 1)
            }
            words.clear()
            sizes.clear()
        }
    }

    /** [lines] without the running headers, footers and page numbers that [cleaned] no longer has. */
    fun stripRunningLines(lines: List<TextLine>, pages: List<String>, cleaned: List<String>): List<TextLine> =
        lines.groupBy { it.pageIndex }.toSortedMap().flatMap { (page, onPage) ->
            val before = pages.getOrNull(page)?.lines().orEmpty()
            val after = cleaned.getOrNull(page)?.lines().orEmpty()
            val header = before.firstOrNull().takeIf { it != after.firstOrNull() }
            val footer = before.lastOrNull().takeIf { it != after.lastOrNull() }
            onPage.filterIndexed { index, line ->
                !(index == 0 && line.text == header) && !(index == onPage.lastIndex && line.text == footer)
            }
        }

    /**
     * Groups [lines] into sections at the lines set noticeably larger than the body text.
     *
     * Pure so it can be tested without a PDF. Returns null whenever the type sizes cannot support a
     * confident answer — a uniformly-set document, or one where so many lines look like headings
     * that the ratio has stopped meaning anything — so the caller falls through to the existing
     * text heuristics rather than acting on a bad guess.
     */
    fun sectionsFromFontSize(lines: List<TextLine>, opening: String = "Opening"): List<ChapterDetector.Section>? {
        if (lines.size < MIN_LINES_FOR_FONT_ANALYSIS) return null

        // Body size is the size most of the *text* is set in, weighted by characters rather than by
        // line count, so a run of short headings cannot outvote the prose around them.
        val weightBySize = mutableMapOf<Int, Int>()
        lines.forEach { line ->
            val bucket = line.fontSize.roundToIntSize()
            weightBySize[bucket] = (weightBySize[bucket] ?: 0) + line.text.length
        }
        val bodySize = weightBySize.maxByOrNull { it.value }?.key ?: return null
        if (bodySize <= 0) return null

        val headingIndices = lines.indices.filter { index ->
            val line = lines[index]
            line.fontSize >= bodySize * HEADING_SIZE_RATIO &&
                line.text.length <= MAX_HEADING_CHARS &&
                line.text.any(Char::isLetter)
        }
        if (headingIndices.size < 2) return null
        // A document where a large share of lines outrank the body is not a document with many
        // chapters; it is one whose type sizes do not carry structure.
        if (headingIndices.size > lines.size * MAX_HEADING_SHARE) return null

        val sections = mutableListOf<ChapterDetector.Section>()
        // What comes before the first heading is part of the book as well.
        var title = opening
        var titleEnd = -1
        val body = mutableListOf<String>()
        fun finish() {
            if (body.isNotEmpty()) sections += ChapterDetector.Section(title, body.joinToString(NEWLINE))
            body.clear()
        }
        val headings = headingIndices.toSet()
        lines.forEachIndexed { index, line ->
            when {
                index !in headings -> body += line.text
                // "Chapter One" and "The Ferryman" under it are one heading set on two lines.
                index == titleEnd + 1 && titleEnd >= 0 && title.length + line.text.length < MAX_HEADING_CHARS -> {
                    title = "$title ${line.text}"
                    titleEnd = index
                }
                else -> {
                    finish()
                    title = line.text
                    titleEnd = index
                }
            }
        }
        finish()
        return sections.takeIf { it.size >= 2 }
    }

    private fun Float.roundToIntSize(): Int = (this + 0.5f).toInt()

    private const val MIN_LINES_FOR_FONT_ANALYSIS = 20
    /** 15% larger than body text; below this, size differences are leading or hinting noise. */
    private const val HEADING_SIZE_RATIO = 1.15f
    private const val MAX_HEADING_CHARS = 120
    private const val MAX_HEADING_SHARE = 0.25f
    private const val NEWLINE = "\n"

    /**
     * Slices [pages] at the [outline] boundaries. Pure so it can be tested without a PDF; returns
     * null when the outline is too thin to be a useful table of contents.
     */
    fun sectionsFromOutline(
        pages: List<String>,
        outline: List<OutlineEntry>,
        opening: String = "Opening"
    ): List<ChapterDetector.Section>? {
        if (outline.size < 2) return null
        // Pages before the first bookmark are usually a title page or a preface, and are read too.
        val entries = if (outline.first().startPage > 0) listOf(OutlineEntry(opening, 0)) + outline else outline
        return entries.mapIndexedNotNull { index, entry ->
            val start = entry.startPage.coerceIn(0, pages.size)
            val end = (entries.getOrNull(index + 1)?.startPage ?: pages.size).coerceIn(start, pages.size)
            val content = pages.subList(start, end).filter { it.isNotBlank() }.joinToString("\n\n")
            if (content.isBlank()) null else ChapterDetector.Section(entry.title, content)
        }.takeIf { it.size >= 2 }
    }
}
