package com.voxleaf.reader.data.repository

import android.net.Uri
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

object EpubParser {
    
    // Limits to prevent zip bombs and OOM
    private const val MAX_ENTRIES = 20000
    private const val MAX_UNCOMPRESSED_SIZE = 300 * 1024 * 1024L // 300 MB
    private const val MAX_COVER_SIZE = 20 * 1024 * 1024L // 20 MB
    private const val MAX_ENTRY_SIZE = 10 * 1024 * 1024L
    private val TEXT_ENTRIES = listOf(".xml", ".opf", ".html", ".xhtml", ".htm", ".ncx")
    
    class ParseException(message: String) : Exception(message)
    
    data class Paragraph(val text: String, val isHeading: Boolean)

    data class NavTarget(val title: String, val normalizedHref: String, val fragment: String?)

    data class ParagraphWithId(val paragraph: Paragraph, val elementIds: Set<String>)

    /**
     * One spine document. EPUBs are authored one file per chapter, so this is the book's real
     * structure — far more reliable than hunting for h1-h6 tags, which plenty of books never use.
     */
    data class Chapter(val title: String?, val paragraphs: List<Paragraph>)

    data class EpubResult(
        val title: String?,
        val author: String?,
        val chapters: List<Chapter>,
        val paragraphs: List<Paragraph>,
        val coverBytes: ByteArray?
    )

    fun parse(file: File): EpubResult = try {
        ZipFile(file).use(::parse)
    } catch (_: IOException) {
        throw ParseException("The EPUB file is damaged.")
    }

    private fun parse(zip: ZipFile): EpubResult {
        var totalUncompressedSize = 0L

        // Step 1: Read the text entries into memory; pictures and fonts are left where they are.
        val entries = mutableMapOf<String, ByteArray>()
        if (zip.size() > MAX_ENTRIES) throw ParseException("Too many entries in EPUB archive.")
        for (entry in zip.entries()) {
            val name = entry.name.lowercase()
            if (entry.isDirectory || TEXT_ENTRIES.none(name::endsWith)) continue
            val bytes = zip.getInputStream(entry).use { it.readAtMost(MAX_ENTRY_SIZE) }
                ?: throw ParseException("Uncompressed data too large.")
            totalUncompressedSize += bytes.size
            if (totalUncompressedSize > MAX_UNCOMPRESSED_SIZE) throw ParseException("Uncompressed data too large.")
            entries[entry.name] = withNumericEntities(bytes)
        }

        /** Links are written as web addresses, so a space is %20 and an accent may be too. */
        fun find(path: String): Pair<String, ByteArray>? {
            for (candidate in listOf(path, Uri.decode(path))) {
                val normal = normalizePath(candidate)
                (entries[candidate] ?: entries[normal])?.let { return normal to it }
            }
            return null
        }

        // Step 2: Parse container.xml to find OPF
        val containerBytes = entries["META-INF/container.xml"] ?: throw ParseException("Missing META-INF/container.xml")
        val opfPath = parseContainerXml(containerBytes.inputStream()) ?: throw ParseException("No OPF file defined in container.xml")
        
        // Step 3: Parse OPF for metadata, manifest, spine, and navigation
        val opfBytes = find(opfPath)?.second ?: throw ParseException("OPF file not found in archive: $opfPath")
        val opfDir = if (opfPath.contains("/")) opfPath.substringBeforeLast("/") + "/" else ""
        
        val (title, author, manifest, spine, coverHref, navHref) = parseOpf(opfBytes.inputStream())
        
        // Step 4: Parse TOC (NCX and EPUB 3 Navigation Document)
        val ncxTargets = entries.entries
            .firstOrNull { it.key.lowercase().endsWith(".ncx") }
            ?.let { (path, bytes) ->
                val ncxDir = if (path.contains("/")) path.substringBeforeLast("/") + "/" else ""
                parseNcx(bytes.inputStream(), ncxDir)
            }
            ?: emptyList()

        val navTargets = navHref?.let { href ->
            find(opfDir + href.substringBefore("#"))?.let { (navPath, bytes) ->
                val navDir = if (navPath.contains("/")) navPath.substringBeforeLast("/") + "/" else ""
                parseNavDocument(bytes.inputStream(), navDir)
            }
        } ?: emptyList()

        val ncxTargetsByFile = ncxTargets.groupBy { it.normalizedHref }
        val navTargetsByFile = navTargets.groupBy { it.normalizedHref }
        val allTargetsByFile = ncxTargetsByFile + navTargetsByFile

        val ncxTitles = ncxTargets.groupBy { it.normalizedHref }.mapValues { it.value.first().title }
        val navTitles = navTargets.groupBy { it.normalizedHref }.mapValues { it.value.first().title }
        val tocTitles = ncxTitles + navTitles

        // Step 5: Parse each chapter in spine order
        val chapters = mutableListOf<Chapter>()
        for (idref in spine) {
            val href = manifest[idref] ?: continue
            val (chapterPath, chapterBytes) = find(opfDir + href.substringBefore("#")) ?: continue
            val fileTargets = allTargetsByFile[chapterPath] ?: emptyList()

            if (fileTargets.isNotEmpty()) {
                val fileChapters = splitXhtmlByAnchors(chapterBytes, fileTargets)
                chapters.addAll(fileChapters)
            } else {
                val chapterParagraphs = parseXhtml(chapterBytes).map { it.paragraph }
                if (chapterParagraphs.isNotEmpty()) {
                    chapters += Chapter(
                        title = tocTitles[chapterPath]
                            ?: chapterParagraphs.firstOrNull { it.isHeading }?.text,
                        paragraphs = chapterParagraphs
                    )
                }
            }
        }

        // Merge orphan spine items (files without TOC entries and without headings)
        val mergedChapters = mutableListOf<Chapter>()
        for (chapter in chapters) {
            if (chapter.title == null && chapter.paragraphs.none { it.isHeading } && mergedChapters.isNotEmpty()) {
                // Merge into previous chapter
                // removeAt, not removeLast(): List.removeLast() is API 35+, and below that
                // it throws NoSuchMethodError at runtime rather than failing to compile.
                val prev = mergedChapters.removeAt(mergedChapters.lastIndex)
                mergedChapters += Chapter(prev.title, prev.paragraphs + chapter.paragraphs)
            } else {
                mergedChapters += chapter
            }
        }

        val paragraphs = mergedChapters.flatMap { it.paragraphs }

        if (paragraphs.isEmpty()) {
            if ("META-INF/encryption.xml" in entries) throw ParseException("This EPUB needs a password or is DRM-protected.")
            throw ParseException("No text found in EPUB file.")
        }

        val coverBytes = coverHref?.let { href ->
            val path = opfDir + href.substringBefore("#")
            val entry = listOf(path, Uri.decode(path)).flatMap { listOf(it, normalizePath(it)) }.firstNotNullOfOrNull(zip::getEntry)
            runCatching { entry?.let { zip.getInputStream(it).use { input -> input.readAtMost(MAX_COVER_SIZE) } } }.getOrNull()
        }

        return EpubResult(title, author, mergedChapters, paragraphs, coverBytes)
    }

    /** "OEBPS/./text/../ch1.xhtml" -> "OEBPS/ch1.xhtml", so NCX hrefs and spine hrefs compare equal. */
    private fun normalizePath(path: String): String {
        val parts = mutableListOf<String>()
        path.split("/").forEach { segment ->
            when {
                segment.isEmpty() || segment == "." -> Unit
                segment == ".." -> parts.removeLastOrNull()
                else -> parts += segment
            }
        }
        return parts.joinToString("/")
    }

    /** navMap entries from toc.ncx: returns list of NavTarget. */
    private fun parseNcx(inputStream: InputStream, ncxDir: String): List<NavTarget> {
        val targets = mutableListOf<NavTarget>()
        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(inputStream, null)

            var inNavLabelText = false
            var pendingTitle: String? = null
            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> when (parser.name.lowercase()) {
                        "navpoint" -> pendingTitle = null
                        "text" -> inNavLabelText = true
                        "content" -> {
                            val src = parser.getAttributeValue(null, "src")
                            val label = pendingTitle?.trim()
                            if (src != null && !label.isNullOrEmpty()) {
                                val fullPath = ncxDir + Uri.decode(src.substringBefore("#"))
                                val fragment = if ("#" in src) src.substringAfter("#") else null
                                targets += NavTarget(label, normalizePath(fullPath), fragment)
                            }
                        }
                    }
                    XmlPullParser.TEXT -> if (inNavLabelText) {
                        pendingTitle = (pendingTitle.orEmpty() + parser.text)
                    }
                    XmlPullParser.END_TAG -> if (parser.name.lowercase() == "text") {
                        inNavLabelText = false
                    }
                }
                eventType = parser.next()
            }
        } catch (_: Exception) {
            // A malformed TOC just means we fall back to heading-derived titles.
        }
        return targets
    }

    /**
     * EPUB 3 Navigation Document: parses <nav epub:type="toc"> for chapter titles and hrefs.
     * Returns a list of NavTarget for anchor splitting and chapter titles.
     */
    private fun parseNavDocument(inputStream: InputStream, navDir: String): List<NavTarget> {
        val targets = mutableListOf<NavTarget>()
        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(inputStream, null)
            
            var inNav = false
            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name.lowercase()
                        if (name == "nav") {
                            var isToc = false
                            for (i in 0 until parser.attributeCount) {
                                val attrName = parser.getAttributeName(i).lowercase()
                                val attrVal = parser.getAttributeValue(i).lowercase()
                                if ((attrName == "epub:type" || attrName == "type") && attrVal.contains("toc")) {
                                    isToc = true
                                    break
                                }
                            }
                            if (isToc) {
                                inNav = true
                            }
                        }
                        if (inNav && name == "a") {
                            val href = parser.getAttributeValue(null, "href")
                            val title = if (parser.isEmptyElementTag) "" else readElementText(parser).trim()
                            if (href != null && title.isNotEmpty()) {
                                val fullPath = navDir + Uri.decode(href.substringBefore("#"))
                                val fragment = if ("#" in href) href.substringAfter("#") else null
                                targets += NavTarget(title, normalizePath(fullPath), fragment)
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name.lowercase() == "nav" && inNav) {
                            inNav = false
                        }
                    }
                }
                eventType = parser.next()
            }
        } catch (_: Exception) {}
        return targets
    }

    /** Reads all text content until the matching end tag. */
    private fun readElementText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT -> sb.append(parser.text)
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString()
    }

    private fun splitXhtmlByAnchors(
        xhtml: ByteArray,
        targets: List<NavTarget>
    ): List<Chapter> {
        if (targets.size < 2 || targets.all { it.fragment == null }) {
            // Single chapter, no splitting needed
            val paragraphs = parseXhtml(xhtml).map { it.paragraph }
            if (paragraphs.isEmpty()) return emptyList()
            val title = targets.firstOrNull()?.title
                ?: paragraphs.firstOrNull { it.isHeading }?.text
            return listOf(Chapter(title, paragraphs))
        }
        
        // Parse all paragraphs with their element IDs tracked
        val allParagraphs = parseXhtml(xhtml)
        if (allParagraphs.isEmpty()) return emptyList()
        val chapters = mutableListOf<Chapter>()
        
        val fragmentToTitle = targets.filter { it.fragment != null }.associate { it.fragment!! to it.title }
        
        var currentTitle = targets.first().title
        var currentParagraphs = mutableListOf<Paragraph>()
        
        for ((paragraph, elementIds) in allParagraphs) {
            val title = elementIds.firstNotNullOfOrNull(fragmentToTitle::get)
            if (title != null) {
                // Flush current chapter
                if (currentParagraphs.isNotEmpty()) {
                    chapters += Chapter(currentTitle, currentParagraphs.toList())
                    currentParagraphs = mutableListOf()
                }
                currentTitle = title
            }
            currentParagraphs += paragraph
        }
        if (currentParagraphs.isNotEmpty()) {
            chapters += Chapter(currentTitle, currentParagraphs.toList())
        }
        
        return chapters
    }

    private fun parseContainerXml(inputStream: InputStream): String? {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, null)
        
        var opfPath: String? = null
        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG && parser.name == "rootfile") {
                val mediaType = parser.getAttributeValue(null, "media-type")
                if (mediaType == "application/oebps-package+xml") {
                    opfPath = parser.getAttributeValue(null, "full-path")
                    break
                }
            }
            eventType = parser.next()
        }
        return opfPath
    }
    
    private data class OpfData(
        val title: String?,
        val author: String?,
        val manifest: Map<String, String>, // id -> href
        val spine: List<String>, // idrefs
        val coverHref: String?,
        val navHref: String?
    )

    private fun parseOpf(inputStream: InputStream): OpfData {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, null)

        var title: String? = null
        var author: String? = null
        val manifest = mutableMapOf<String, String>()
        val spine = mutableListOf<String>()
        var coverId: String? = null
        var coverHrefFromProperties: String? = null
        var navHref: String? = null

        var inTitle = false
        var inAuthor = false

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name
                    if (name == "dc:title" || name == "title") inTitle = true
                    if (name == "dc:creator" || name == "creator") inAuthor = true
                    if (name == "item") {
                        val id = parser.getAttributeValue(null, "id")
                        val href = parser.getAttributeValue(null, "href")
                        val properties = parser.getAttributeValue(null, "properties")
                        if (id != null && href != null) {
                            manifest[id] = href
                            if (properties?.contains("cover-image") == true) {
                                coverHrefFromProperties = href
                            }
                            if (properties?.contains("nav") == true) {
                                navHref = href
                            }
                        }
                    }
                    if (name == "itemref") {
                        val idref = parser.getAttributeValue(null, "idref")
                        if (idref != null) {
                            spine.add(idref)
                        }
                    }
                    if (name == "meta") {
                        if (parser.getAttributeValue(null, "name") == "cover") {
                            coverId = parser.getAttributeValue(null, "content")
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inTitle) title = parser.text
                    if (inAuthor) author = parser.text
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name
                    if (name == "dc:title" || name == "title") inTitle = false
                    if (name == "dc:creator" || name == "creator") inAuthor = false
                }
            }
            eventType = parser.next()
        }
        val coverHref = coverHrefFromProperties ?: coverId?.let { manifest[it] }
        return OpfData(title, author, manifest, spine, coverHref, navHref)
    }
    
    /**
     * Text of one spine document. A paragraph ends wherever any block begins or ends, so words standing
     * directly in a `<div>`, a table cell or a quotation are read too, and only once. If the markup is
     * broken, the forgiving reader made for Kindle books takes the page instead of losing its end.
     */
    private fun parseXhtml(xhtml: ByteArray): List<ParagraphWithId> {
        val paragraphs = mutableListOf<ParagraphWithId>()
        val text = StringBuilder()
        var ids = mutableSetOf<String>()
        var inBody = false
        var skipped = 0
        var heading: String? = null
        var listItem = false

        fun endParagraph() {
            val line = text.toString().replace(SPACES, " ").trim()
            text.clear()
            if (line.isEmpty()) return
            paragraphs += ParagraphWithId(Paragraph(if (listItem) "- $line" else line, heading != null), ids)
            ids = mutableSetOf()
            listItem = false
        }

        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(xhtml.inputStream(), null)
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name.lowercase().substringAfter(':')
                        when {
                            skipped > 0 -> skipped++
                            name == "body" -> inBody = true
                            !inBody -> Unit
                            name in NOT_READ -> skipped = 1
                            else -> {
                                if (name in BLOCKS) endParagraph()
                                (parser.getAttributeValue(null, "id") ?: parser.getAttributeValue(null, "name").takeIf { name == "a" })
                                    ?.let(ids::add)
                                if (name in HEADINGS) heading = name
                                if (name == "li") listItem = true
                                if (name == "br") text.append(' ')
                            }
                        }
                    }
                    XmlPullParser.TEXT -> if (inBody && skipped == 0) text.append(parser.text)
                    XmlPullParser.END_TAG -> {
                        val name = parser.name.lowercase().substringAfter(':')
                        when {
                            skipped > 0 -> skipped--
                            name == "body" -> {
                                endParagraph()
                                inBody = false
                            }
                            name in BLOCKS -> {
                                endParagraph()
                                if (name == heading) heading = null
                                if (name == "li") listItem = false
                            }
                        }
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) {
            endParagraph()
            val page = HtmlTextExtractor.extract(decodeText(xhtml))
            if (page.sumOf { it.text.length } > paragraphs.sumOf { it.paragraph.text.length }) {
                return page.map { ParagraphWithId(Paragraph(it.text, it.isHeading), emptySet()) }
            }
        }
        return paragraphs
    }

    private val SPACES = Regex("[\\s\\u00A0]+")
    private val HEADINGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")
    private val BLOCKS = HEADINGS + setOf(
        "p", "div", "li", "ul", "ol", "dl", "dt", "dd", "blockquote", "section", "article", "aside", "header", "footer",
        "main", "figure", "figcaption", "table", "caption", "tr", "td", "th", "pre", "address", "center", "hr"
    )
    /** A contents page made of links, and what is not text at all. */
    private val NOT_READ = setOf("script", "style", "nav", "iframe", "object", "svg")
}
