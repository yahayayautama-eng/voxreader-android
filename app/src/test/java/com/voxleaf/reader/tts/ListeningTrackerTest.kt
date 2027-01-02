package com.voxleaf.reader.tts

import com.voxleaf.reader.billing.ProStore
import com.voxleaf.reader.domain.repository.BookRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

/** None of these open the reader: the voice goes on from the library, the lock screen or a headset. */
@OptIn(ExperimentalCoroutinesApi::class)
class ListeningTrackerTest {
    private val state = MutableStateFlow(TtsState())
    private val manager = mockk<TtsManager>(relaxed = true).also { every { it.state } returns state }
    private val books = mockk<BookRepository>(relaxed = true)
    private val pro = mockk<ProStore>().also { every { it.isPro } returns flowOf(true) }

    private fun reading(book: String, chapter: Int, sentence: Int) = TtsState(
        isSpeaking = true, currentSentenceIndex = sentence, nowPlaying = NowPlaying(book, "Title", chapter, "Chapter", null)
    )

    @Test
    fun `the place is saved while no reader is open`() = runTest {
        ListeningTracker(manager, books, pro, backgroundScope)
        for (sentence in 0..3) {
            state.value = reading("river", 2, sentence)
            runCurrent()
        }
        state.value = TtsState()
        runCurrent()
        coVerify(exactly = 1) { books.updateBookProgress("river", 2, 3) }
        coVerify(exactly = 4) { books.updateBookProgress(any(), any(), any()) }
    }

    @Test
    fun `listening time goes to the book that is heard`() = runTest {
        ListeningTracker(manager, books, pro, backgroundScope)
        state.value = reading("first", 0, 0)
        advanceTimeBy(15_500)
        state.value = reading("second", 0, 0)
        advanceTimeBy(15_500)
        coVerify(exactly = 1) { books.recordListening("first", 15) }
        coVerify(exactly = 1) { books.recordListening("second", 15) }
    }

    @Test
    fun `waiting for the next sentence is not listening, and a short listen is not lost`() = runTest {
        ListeningTracker(manager, books, pro, backgroundScope)
        // A slow phone: three seconds of speech, then five of making the next sentence.
        repeat(5) { sentence ->
            state.value = reading("river", 0, sentence)
            advanceTimeBy(3_000)
            state.value = reading("river", 0, sentence).copy(isSpeaking = false, isPreparing = true)
            advanceTimeBy(5_000)
        }
        state.value = reading("river", 0, 5)
        advanceTimeBy(4_000)
        state.value = TtsState()
        runCurrent()
        val seconds = mutableListOf<Int>()
        coVerify { books.recordListening("river", capture(seconds)) }
        assertTrue("counted ${seconds.sum()} s", seconds.sum() in 17..21)
    }

    @Test
    fun `a book deleted meanwhile does not end the saving`() = runTest {
        coEvery { books.updateBookProgress("gone", any(), any()) } throws IllegalStateException("no such book")
        ListeningTracker(manager, books, pro, backgroundScope)
        state.value = reading("gone", 0, 0)
        runCurrent()
        state.value = reading("river", 0, 1)
        runCurrent()
        coVerify(exactly = 1) { books.updateBookProgress("river", 0, 1) }
    }
}
