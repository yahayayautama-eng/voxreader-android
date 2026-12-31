package com.voxleaf.reader.feature.reader

import com.voxleaf.reader.domain.repository.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookSearchTest {
    private val chapters = listOf(
        Chapter(1, "One", "The lamp was lit. Nobody spoke."),
        Chapter(2, "Two", "Rain fell. The LAMP went out. It was dark.")
    )

    @Test
    fun `finds sentences in reading order whatever the case`() {
        assertEquals(
            listOf(0 to 0, 1 to 1),
            searchBook(chapters, " lamp ").map { it.chapterIndex to it.sentenceIndex }
        )
    }

    @Test
    fun `a single letter searches nothing and the limit holds`() {
        assertTrue(searchBook(chapters, "l").isEmpty())
        assertEquals(1, searchBook(chapters, "lamp", limit = 1).size)
    }
}
