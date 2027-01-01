package com.voxleaf.reader.feature.reader

import com.voxleaf.reader.data.local.datastore.AppSettingsManager
import com.voxleaf.reader.domain.repository.Book
import com.voxleaf.reader.domain.repository.BookRepository
import com.voxleaf.reader.domain.repository.Chapter
import com.voxleaf.reader.tts.NowPlaying
import com.voxleaf.reader.tts.TtsChapter
import com.voxleaf.reader.tts.TtsManager
import com.voxleaf.reader.tts.TtsState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    
    private lateinit var bookRepository: BookRepository
    private lateinit var ttsManager: TtsManager
    private lateinit var appSettingsManager: AppSettingsManager

    private val ttsStateFlow = MutableStateFlow(TtsState())
    private val ttsRateFlow = MutableStateFlow(1.0f)
    private val ttsVoiceFlow = MutableStateFlow("default")
    private val ttsEngineFlow = MutableStateFlow("offline")
    private val readerThemeFlow = MutableStateFlow("NIGHT")
    private val readerFontFamilyFlow = MutableStateFlow("SERIF")
    private val readerFontSizeFlow = MutableStateFlow(18)
    private val readerLineSpacingFlow = MutableStateFlow(1.75f)

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)

        bookRepository = mockk(relaxed = true)
        ttsManager = mockk(relaxed = true)
        appSettingsManager = mockk(relaxed = true)

        every { ttsManager.state } returns ttsStateFlow
        every { appSettingsManager.ttsRateFlow } returns ttsRateFlow
        every { appSettingsManager.ttsVoiceFlow } returns ttsVoiceFlow
        every { appSettingsManager.ttsEngineFlow } returns ttsEngineFlow
        every { appSettingsManager.readerThemeFlow } returns readerThemeFlow
        every { appSettingsManager.readerFontFamilyFlow } returns readerFontFamilyFlow
        every { appSettingsManager.readerFontSizeFlow } returns readerFontSizeFlow
        every { appSettingsManager.readerLineSpacingFlow } returns readerLineSpacingFlow
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `opening a book that is already playing shows it playing, at the voice's place`() = runTest(testDispatcher) {
        val book = Book("b1", "Test", "A", totalChapters = 2, chapters = listOf(
            Chapter(1, "One", "One a. One b.", 1), Chapter(2, "Two", "Two a. Two b. Two c.", 1)
        ))
        coEvery { bookRepository.getBookById("b1") } returns book
        ttsStateFlow.value = TtsState(isSpeaking = true, currentSentenceIndex = 2, nowPlaying = NowPlaying("b1", "Test", 1, "Two", null))
        val viewModel = ReaderViewModel(mockk(relaxed = true), bookRepository, ttsManager, appSettingsManager, mockk(relaxed = true))
        viewModel.loadBook("b1")
        testDispatcher.scheduler.advanceUntilIdle()
        val state = viewModel.uiState.value
        assertTrue(state.isTtsPlaying)
        assertEquals(1, state.currentChapterIndex)
        assertEquals(2, state.currentSentenceIndex)
        assertEquals(3, state.textChunks.size)
    }

    @Test
    fun `a bookmark and a highlight keep the place they were begun at while the voice goes on`() = runTest(testDispatcher) {
        val book = Book("b1", "Test", "A", totalChapters = 2, chapters = listOf(
            Chapter(1, "One", "First line. Second line.", 1), Chapter(2, "Two", "Third line. Fourth line.", 1)
        ))
        coEvery { bookRepository.getBookById("b1") } returns book
        ttsStateFlow.value = TtsState(isSpeaking = true, currentSentenceIndex = 1, nowPlaying = NowPlaying("b1", "Test", 0, "One", null))
        val viewModel = ReaderViewModel(mockk(relaxed = true), bookRepository, ttsManager, appSettingsManager, mockk(relaxed = true))
        viewModel.loadBook("b1")
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.handleAction(ReaderUiAction.OnStartMarking(1))

        // The voice turns to the next chapter while the notes are written.
        ttsStateFlow.value = TtsState(isSpeaking = true, currentSentenceIndex = 0, nowPlaying = NowPlaying("b1", "Test", 1, "Two", null))
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.currentChapterIndex)
        viewModel.handleAction(ReaderUiAction.OnAddBookmark("here", 0, 1))
        viewModel.handleAction(ReaderUiAction.OnSaveHighlight(0, "why"))
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify { bookRepository.addBookmark(match { it.chapterIndex == 0 && it.sentenceIndex == 1 && it.textSnippet == "Second line." && it.chapterTitle == "One" }) }
        coVerify { bookRepository.addHighlight(match { it.chapterIndex == 0 && it.sentenceIndex == 1 && it.text == "Second line." && it.chapterTitle == "One" }) }
    }

    @Test
    fun `loadBook updates ui state with chunks and restores progress`() = runTest(testDispatcher) {
        val chapter = Chapter(1, "Chapter 1", "This is sentence one. This is sentence two.", 1)
        val book = Book("1", "Title", "Author", "path", currentChapterIndex = 0, chapters = listOf(chapter))
        coEvery { bookRepository.getBookById("1") } returns book

        val viewModel = ReaderViewModel(mockk(relaxed = true), bookRepository, ttsManager, appSettingsManager, mockk(relaxed = true))
        viewModel.loadBook("1")
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(false, state.isLoading)
        assertEquals("1", state.book?.id)
        assertEquals(2, state.textChunks.size)
        assertEquals("This is sentence one.", state.textChunks[0].text.trim())
    }

    @Test
    fun `observeTtsState updates ui state properly`() = runTest(testDispatcher) {
        val viewModel = ReaderViewModel(mockk(relaxed = true), bookRepository, ttsManager, appSettingsManager, mockk(relaxed = true))
        testDispatcher.scheduler.advanceUntilIdle()

        ttsStateFlow.value = TtsState(isSpeaking = true, currentSentenceIndex = 5, speechRate = 1.5f)
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isTtsPlaying)
        assertEquals(5, state.currentSentenceIndex)
        assertEquals(1.5f, state.ttsRate)
    }

    @Test
    fun `next sentence saves the reading position`() = runTest(testDispatcher) {
        val chapter = Chapter(1, "Chapter 1", "First sentence. Second sentence.", 1)
        val book = Book("1", "Title", "Author", currentPosition = 0, chapters = listOf(chapter))
        coEvery { bookRepository.getBookById("1") } returns book
        val viewModel = ReaderViewModel(mockk(relaxed = true), bookRepository, ttsManager, appSettingsManager, mockk(relaxed = true))

        viewModel.loadBook("1")
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.handleAction(ReaderUiAction.OnNextSentence)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.currentSentenceIndex)
        coVerify { bookRepository.updateBookProgress("1", 0, 1) }
    }

    private fun openBook(listen: Boolean): ReaderViewModel {
        val chapter = Chapter(1, "Chapter 1", "First sentence. Second sentence.", 1)
        coEvery { bookRepository.getBookById("1") } returns Book("1", "Title", "Author", chapters = listOf(chapter))
        return ReaderViewModel(mockk(relaxed = true), bookRepository, ttsManager, appSettingsManager, mockk(relaxed = true))
            .also { it.loadBook("1", listen = listen) }
    }

    @Test
    fun `a listen button starts the voice once, even if the book reloads`() = runTest(testDispatcher) {
        val viewModel = openBook(listen = true)
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.loadBook("1", listen = true)
        testDispatcher.scheduler.advanceUntilIdle()

        verify(exactly = 1) { ttsManager.speakChapters(any(), any(), any()) }
    }

    @Test
    fun `opening a book stays quiet unless the setting is on`() = runTest(testDispatcher) {
        every { appSettingsManager.autoPlayFlow } returns MutableStateFlow(false)
        openBook(listen = false)
        testDispatcher.scheduler.advanceUntilIdle()
        verify(exactly = 0) { ttsManager.speakChapters(any(), any(), any()) }

        every { appSettingsManager.autoPlayFlow } returns MutableStateFlow(true)
        openBook(listen = false)
        testDispatcher.scheduler.advanceUntilIdle()
        verify(exactly = 1) { ttsManager.speakChapters(any(), any(), any()) }
    }

    @Test
    fun `the player does the skipping while it holds this book, even when paused or getting ready`() = runTest(testDispatcher) {
        every { appSettingsManager.autoPlayFlow } returns MutableStateFlow(false)
        val viewModel = openBook(listen = false)
        testDispatcher.scheduler.advanceUntilIdle()
        val playing = com.voxleaf.reader.tts.NowPlaying("1", "Title", 0, "Chapter 1")
        listOf(
            TtsState(isPreparing = true, nowPlaying = playing),
            TtsState(isPaused = true, nowPlaying = playing)
        ).forEach { ttsStateFlow.value = it; viewModel.handleAction(ReaderUiAction.OnNextSentence) }
        verify(exactly = 2) { ttsManager.skip(+1) }
    }

    @Test
    fun `next past the end of a chapter turns to the next one, and stays put at the end of the book`() = runTest(testDispatcher) {
        every { appSettingsManager.autoPlayFlow } returns MutableStateFlow(false)
        coEvery { bookRepository.getBookById("1") } returns Book(
            "1", "Title", "Author",
            chapters = listOf(Chapter(1, "One", "Only."), Chapter(2, "Two", "Last."))
        )
        val viewModel = ReaderViewModel(mockk(relaxed = true), bookRepository, ttsManager, appSettingsManager, mockk(relaxed = true))
        viewModel.loadBook("1")
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.handleAction(ReaderUiAction.OnNextSentence)
        assertEquals(1, viewModel.uiState.value.currentChapterIndex)
        repeat(3) { viewModel.handleAction(ReaderUiAction.OnSkipForward) }
        assertEquals(1, viewModel.uiState.value.currentChapterIndex)
        assertEquals(0, viewModel.uiState.value.currentSentenceIndex)
        verify(exactly = 0) { ttsManager.speakChapters(any(), any(), any()) }
    }

    @Test
    fun `play action streams immediately`() = runTest(testDispatcher) {
        val chapter = Chapter(1, "Chapter 1", "First sentence. Second sentence.", 1)
        coEvery { bookRepository.getBookById("1") } returns Book("1", "Title", "Author", chapters = listOf(chapter))
        val viewModel = ReaderViewModel(mockk(relaxed = true), bookRepository, ttsManager, appSettingsManager, mockk(relaxed = true))

        viewModel.loadBook("1")
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.handleAction(ReaderUiAction.OnPlayPauseTts)
        testDispatcher.scheduler.advanceUntilIdle()

        // Synthesis outruns speech, so a book is streamed rather than rendered and waited on.
        verify { ttsManager.speakChapters(any(), any(), any()) }
    }


    @Test
    fun `reader follows chapter advanced by playback queue`() = runTest(testDispatcher) {
        val chapters = listOf(
            Chapter(1, "Chapter 1", "End of chapter one."),
            Chapter(2, "Chapter 2", "Start of chapter two. Next sentence.")
        )
        coEvery { bookRepository.getBookById("1") } returns
            Book("1", "Title", "Author", chapters = chapters)
        val viewModel = ReaderViewModel(mockk(relaxed = true), bookRepository, ttsManager, appSettingsManager, mockk(relaxed = true))

        viewModel.loadBook("1")
        testDispatcher.scheduler.advanceUntilIdle()
        ttsStateFlow.value = TtsState(
            nowPlaying = NowPlaying("1", "Title", 1, "Chapter 2"),
            currentSentenceIndex = 0,
            totalSentences = 2,
            isPreparing = true
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.currentChapterIndex)
        assertEquals("Chapter 2", viewModel.uiState.value.currentChapter?.title)
        coVerify { bookRepository.updateBookProgress("1", 1, 0) }
    }
}
