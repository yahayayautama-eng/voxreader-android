package com.voxleaf.reader.feature.reader

import com.voxleaf.reader.domain.repository.Chapter
import com.voxleaf.reader.tts.TtsTextParser

data class BookSearchHit(
    val chapterIndex: Int,
    val chapterTitle: String,
    val sentenceIndex: Int,
    val sentence: String
)

/** Sentences containing [query], in reading order. Stops at [limit]; nobody scrolls past that many. */
internal fun searchBook(chapters: List<Chapter>, query: String, limit: Int = 100): List<BookSearchHit> {
    val wanted = query.trim()
    if (wanted.length < 2) return emptyList()
    return chapters.asSequence().flatMapIndexed { chapterIndex, chapter ->
        // The cheap check first: splitting every chapter into sentences on each keystroke is not.
        if (!chapter.content.contains(wanted, ignoreCase = true)) {
            emptySequence()
        } else {
            TtsTextParser.sentences(chapter.content).asSequence().mapIndexedNotNull { index, sentence ->
                if (sentence.contains(wanted, ignoreCase = true)) {
                    BookSearchHit(chapterIndex, chapter.title, index, sentence)
                } else {
                    null
                }
            }
        }
    }.take(limit).toList()
}
