package com.voxleaf.reader.data.repository

import android.text.Html
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset

/** Reads up to [limit] bytes, or null when there are more. */
internal fun InputStream.readAtMost(limit: Long): ByteArray? {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val read = read(buffer)
        if (read < 0) return output.toByteArray()
        if (output.size() + read > limit) return null
        output.write(buffer, 0, read)
    }
}

/**
 * XML knows five named characters. Books use HTML's as well (`&nbsp;`, `&mdash;`, `&eacute;`), and the
 * parser stops at the first one, which lost the rest of the chapter without a word. They become numbers
 * here. Latin-1 keeps every byte as it is, whatever the file's own encoding.
 */
internal fun withNumericEntities(xml: ByteArray): ByteArray {
    val text = String(xml, Charsets.ISO_8859_1)
    if (!NAMED_ENTITY.containsMatchIn(text)) return xml
    val known = mutableMapOf<String, String>()
    return NAMED_ENTITY.replace(text) { match ->
        val name = match.groupValues[1]
        if (name in XML_ENTITIES) {
            match.value
        } else {
            known.getOrPut(name) {
                val character = Html.fromHtml("&$name;", Html.FROM_HTML_MODE_LEGACY).toString()
                if (character.isEmpty() || character.startsWith("&")) " " else character.map { "&#${it.code};" }.joinToString("")
            }
        }
    }.toByteArray(Charsets.ISO_8859_1)
}

private val NAMED_ENTITY = Regex("&([A-Za-z][A-Za-z0-9]{1,31});")
private val XML_ENTITIES = setOf("amp", "lt", "gt", "quot", "apos")

/** Text files carry no label: a byte order mark or valid UTF-8 decides, and Windows' own alphabet is the rest. */
internal fun decodeText(bytes: ByteArray): String {
    fun starts(vararg mark: Int) = bytes.size >= mark.size && mark.indices.all { bytes[it] == mark[it].toByte() }
    val text = when {
        starts(0xEF, 0xBB, 0xBF) -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        starts(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        starts(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        else -> try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: java.nio.charset.CharacterCodingException) {
            // Curly quotes and dashes sit here in the Windows alphabet and are invisible in ISO-8859-1.
            String(bytes, Charset.forName("windows-1252"))
        }
    }
    return text.replace("\r\n", "\n").replace('\r', '\n')
}

/** Another kind of file with a text name: more than one character in a hundred is not text at all. */
internal fun looksBinary(text: String): Boolean =
    text.count { it < ' ' && it !in "\n\r\t\u000c" || it == '\uFFFD' } > text.length / 100

/**
 * Sentences as they are stored, one to a row. A row may hold two megabytes at most and a list, a table or
 * a file with no full stops can be one endless sentence, which then closed the app whenever it was read.
 */
internal fun storedSentences(content: String): List<String> =
    content.split(SENTENCE_END).filter(String::isNotBlank).flatMap { sentence ->
        if (sentence.length <= MAX_STORED_SENTENCE) return@flatMap listOf(sentence)
        buildList {
            var rest = sentence
            while (rest.length > MAX_STORED_SENTENCE) {
                val space = rest.lastIndexOf(' ', MAX_STORED_SENTENCE)
                val cut = if (space > MAX_STORED_SENTENCE / 2) space else MAX_STORED_SENTENCE
                add(rest.substring(0, cut))
                rest = rest.substring(cut).trim()
            }
            if (rest.isNotEmpty()) add(rest)
        }
    }

private val SENTENCE_END = Regex("(?<=[.!?])\\s+")
private const val MAX_STORED_SENTENCE = 20_000
