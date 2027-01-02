package com.voxleaf.reader.data.repository

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

object DocxParser {
    
    // Limits to prevent zip bombs and OOM
    private const val MAX_ENTRIES = 20000
    private const val MAX_PART_SIZE = 100 * 1024 * 1024L
    
    class ParseException(message: String) : Exception(message)
    
    data class Paragraph(val text: String, val isHeading: Boolean)
    
    data class DocxResult(
        val title: String?,
        val author: String?,
        val paragraphs: List<Paragraph>
    )

    fun parse(file: File): DocxResult = try {
        ZipFile(file).use(::parse)
    } catch (_: IOException) {
        throw ParseException("The DOCX file is damaged.")
    } catch (_: XmlPullParserException) {
        throw ParseException("The DOCX file is damaged.")
    }

    private fun parse(zip: ZipFile): DocxResult {
        if (zip.size() > MAX_ENTRIES) throw ParseException("Too many entries in DOCX archive.")
        fun read(name: String): ByteArray? = zip.getEntry(name)?.let { entry ->
            zip.getInputStream(entry).use { it.readAtMost(MAX_PART_SIZE) } ?: throw ParseException("Uncompressed data too large.")
        }
        val document = read("word/document.xml") ?: throw ParseException("No text found in DOCX file.")
        val headingStyles = runCatching { read("word/styles.xml")?.let(::parseHeadingStyles) }.getOrNull().orEmpty()
        val paragraphs = parseDocumentXml(document, headingStyles)
        if (paragraphs.isEmpty()) throw ParseException("No text found in DOCX file.")
        val (title, author) = runCatching { read("docProps/core.xml")?.let { parseCoreProps(it.inputStream()) } }.getOrNull()
            ?: (null to null)
        return DocxResult(title, author, paragraphs)
    }

    /** Word names a heading style in its own language ("Titre1"), but always calls it "heading 1" inside. */
    private fun parseHeadingStyles(xml: ByteArray): Set<String> {
        val parser = parserFor(xml)
        val styles = mutableSetOf<String>()
        var style: String? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            if (parser.name == "w:style") style = parser.getAttributeValue(null, "w:styleId")
            if (parser.name == "w:name" && parser.getAttributeValue(null, "w:val").orEmpty().startsWith("heading", ignoreCase = true)) {
                style?.let(styles::add)
            }
        }
        return styles
    }

    private class Building(val text: StringBuilder = StringBuilder(), var isHeading: Boolean = false, var isList: Boolean = false)

    private fun parseDocumentXml(xml: ByteArray, headingStyles: Set<String>): List<Paragraph> {
        val parser = parserFor(xml)
        val paragraphs = mutableListOf<Paragraph>()
        // A text box is a paragraph inside a paragraph.
        val open = ArrayDeque<Building>()
        var inText = false
        var skipped = 0
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            val paragraph = open.lastOrNull()
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    // The same text box again for old versions of Word, and the place text was moved away from.
                    "mc:Fallback", "w:moveFrom" -> skipped++
                    "w:p" -> open.addLast(Building())
                    "w:t" -> inText = true
                    "w:tab", "w:br", "w:cr" -> paragraph?.text?.append(' ')
                    "w:noBreakHyphen" -> paragraph?.text?.append('-')
                    "w:pStyle" -> {
                        val style = parser.getAttributeValue(null, "w:val").orEmpty()
                        if (style.startsWith("Heading") || style in headingStyles) paragraph?.isHeading = true
                    }
                    "w:numPr" -> paragraph?.isList = true
                }
                XmlPullParser.TEXT -> if (inText && skipped == 0) paragraph?.text?.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "mc:Fallback", "w:moveFrom" -> skipped--
                    "w:t" -> inText = false
                    "w:p" -> open.removeLastOrNull()?.let { done ->
                        val text = done.text.toString().trim()
                        if (text.isNotEmpty()) paragraphs += Paragraph(if (done.isList) "- $text" else text, done.isHeading)
                    }
                }
            }
        }
        return paragraphs
    }

    private fun parserFor(xml: ByteArray): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        setInput(xml.inputStream(), null)
    }

    private fun parseCoreProps(inputStream: InputStream): Pair<String?, String?> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, null)

        var title: String? = null
        var creator: String? = null
        var inTitle = false
        var inCreator = false
        
        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name
                    if (name == "dc:title" || name == "title") inTitle = true
                    if (name == "dc:creator" || name == "creator") inCreator = true
                }
                XmlPullParser.TEXT -> {
                    if (inTitle) title = parser.text
                    if (inCreator) creator = parser.text
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name
                    if (name == "dc:title" || name == "title") inTitle = false
                    if (name == "dc:creator" || name == "creator") inCreator = false
                }
            }
            eventType = parser.next()
        }
        return Pair(title, creator)
    }
}
