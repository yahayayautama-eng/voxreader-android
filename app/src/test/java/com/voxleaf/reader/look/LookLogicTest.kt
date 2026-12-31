package com.voxleaf.reader.look

import com.voxleaf.reader.core.ui.components.bookInitials
import com.voxleaf.reader.core.ui.minutesLeft
import com.voxleaf.reader.core.ui.player.bookProgress
import com.voxleaf.reader.domain.repository.ListeningDay
import com.voxleaf.reader.feature.reader.speedLabel
import com.voxleaf.reader.feature.stats.ListeningTotals
import com.voxleaf.reader.feature.stats.listeningTotals
import com.voxleaf.reader.tts.sentenceAfterSeconds
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class LookLogicTest {

    @Test
    fun `initials skip small words, as the windows library does`() {
        assertEquals("PP", bookInitials("Pride and Prejudice"))
        assertEquals("TM", bookInitials("The Time Machine"))
        assertEquals("TA", bookInitials("The A"))
        assertEquals("D", bookInitials("dracula"))
        assertEquals("?", bookInitials("  "))
    }

    @Test
    fun `book progress counts finished chapters and the place inside the current one`() {
        assertEquals(0f, bookProgress(0, 0, 3, 10), 0f)
        assertEquals(0.25f, bookProgress(1, 4, 0, 10), 0.001f)
        assertEquals(0.375f, bookProgress(1, 4, 5, 10), 0.001f)
        assertEquals(1f, bookProgress(9, 4, 5, 10), 0f)
    }

    @Test
    fun `minutes left round up and never go below zero`() {
        assertEquals(60, minutesLeft(3600, 0))
        assertEquals(1, minutesLeft(3600, 3599))
        assertEquals(0, minutesLeft(3600, 3600))
        assertEquals(0, minutesLeft(3600, 9999))
    }

    @Test
    fun `skipping moves by listening time and stays inside the chapter`() {
        // Ten words a sentence at 155 words a minute: 15 seconds is 38.75 words, so four sentences.
        val sentences = List(20) { "one two three four five six seven eight nine ten." }
        assertEquals(9, sentenceAfterSeconds(sentences, 5, 15, 1f))
        assertEquals(1, sentenceAfterSeconds(sentences, 5, -15, 1f))
        assertEquals(0, sentenceAfterSeconds(sentences, 2, -15, 1f))
        assertEquals(19, sentenceAfterSeconds(sentences, 18, 15, 2f))
        assertEquals(0, sentenceAfterSeconds(emptyList(), 0, 15, 1f))
    }

    @Test
    fun `speed labels drop a trailing zero only`() {
        assertEquals("1.0×", speedLabel(1f))
        assertEquals("1.25×", speedLabel(1.25f))
        assertEquals("0.75×", speedLabel(0.75f))
    }

    @Test
    fun `listening totals split out today and this week from monday`() {
        val wednesday = LocalDate.of(2026, 12, 30)
        val days = listOf(
            ListeningDay(wednesday, 600),
            ListeningDay(wednesday.minusDays(1), 300),
            ListeningDay(wednesday.minusDays(3), 1200)
        )
        assertEquals(ListeningTotals(today = 600, week = 900, streak = 2, allTime = 2100), listeningTotals(days, wednesday))
    }
}
