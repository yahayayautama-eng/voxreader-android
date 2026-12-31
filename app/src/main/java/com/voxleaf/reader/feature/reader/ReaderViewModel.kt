package com.voxleaf.reader.feature.reader

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voxleaf.reader.R
import com.voxleaf.reader.data.local.datastore.AppSettingsManager
import com.voxleaf.reader.domain.repository.BookRepository
import com.voxleaf.reader.domain.repository.Bookmark
import com.voxleaf.reader.domain.repository.Highlight
import com.voxleaf.reader.domain.model.tts.TextChunk
import com.voxleaf.reader.tts.EngineId
import com.voxleaf.reader.tts.ListeningTracker
import com.voxleaf.reader.tts.NowPlaying
import com.voxleaf.reader.tts.TtsChapter
import com.voxleaf.reader.tts.TtsManager
import com.voxleaf.reader.billing.ProStore
import kotlinx.coroutines.flow.Flow
import com.voxleaf.reader.tts.sentenceAfterSeconds
import com.voxleaf.reader.tts.TtsTextParser
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.sign

@HiltViewModel
class ReaderViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bookRepository: BookRepository,
    private val ttsManager: TtsManager,
    private val appSettingsManager: AppSettingsManager,
    private val listeningTracker: ListeningTracker,
    proStore: ProStore
) : ViewModel() {

    val isPro: Flow<Boolean> = proStore.isPro

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private var sentences: List<String> = emptyList()
    private var highlightsJob: Job? = null
    private var startedOnOpen = false
    private var allHighlights: List<Highlight> = emptyList()

    init {
        observeTtsState()
        ttsManager.refreshVoices()

        viewModelScope.launch {
            combine(
                appSettingsManager.readerThemeFlow,
                appSettingsManager.readerFontFamilyFlow,
                appSettingsManager.readerFontSizeFlow,
                appSettingsManager.readerLineSpacingFlow
            ) { theme, family, size, spacing ->
                val parsedTheme = try { ReaderTheme.valueOf(theme) } catch (_: Exception) { ReaderTheme.APP }
                val parsedFamily = try { ReaderFontFamily.valueOf(family) } catch (_: Exception) { ReaderFontFamily.SERIF }
                _uiState.update {
                    it.copy(
                        readerTheme = parsedTheme,
                        readerFontFamily = parsedFamily,
                        fontSizeSp = size,
                        lineSpacingMultiplier = spacing
                    )
                }
            }.collect { }
        }

        // Combined rather than three independent collectors: switching engines re-fetches that
        // engine's voice list asynchronously, and a voice id from settings is only meaningful once
        // that fetch lands — see TtsManager.setEngineAndVoice.
        viewModelScope.launch {
            combine(
                appSettingsManager.ttsEngineFlow,
                appSettingsManager.ttsVoiceFlow,
                appSettingsManager.ttsRateFlow
            ) { engine, voice, rate -> Triple(EngineId.fromStorageKey(engine), voice, rate) }
                .collect { (engine, voice, rate) ->
                    ttsManager.setSpeechRate(rate)
                    ttsManager.setEngineAndVoice(engine, voice)
                    // Only the rate is taken from settings here. The voice shown must be the one
                    // TtsManager actually resolved for the active engine, which observeTtsState
                    // supplies; echoing the stored id back over it reintroduced the mismatch.
                    _uiState.update { it.copy(ttsRate = rate) }
                }
        }
    }

    init {
        viewModelScope.launch {
            appSettingsManager.highlightSentencesFlow.collect { enabled ->
                _uiState.update { it.copy(tintSpokenSentence = enabled) }
            }
        }
    }

    private fun observeTtsState() {
        viewModelScope.launch {
            ttsManager.state.collect { ttsState ->
                // TtsManager is a singleton shared across every open book, so its transport
                // flags belong to whatever book is actually playing — not necessarily this
                // screen's book. Mirroring them unconditionally made a fresh book's play button
                // control whatever was already playing instead of starting itself.
                val ownsPlayback = ttsState.nowPlaying?.bookId == _uiState.value.book?.id
                _uiState.update {
                    it.copy(
                        isTtsPlaying = ownsPlayback && ttsState.isSpeaking,
                        isTtsPaused = ownsPlayback && ttsState.isPaused,
                        isTtsPreparing = ownsPlayback && ttsState.isPreparing,
                        isFinished = ownsPlayback && ttsState.isFinished,
                        currentSentenceIndex = if (ownsPlayback) ttsState.currentSentenceIndex else it.currentSentenceIndex,
                        ttsRate = ttsState.speechRate,
                        ttsEngineId = ttsState.engineId,
                        ttsVoice = ttsState.selectedVoicePath,
                        availableVoices = ttsState.availableVoices,
                        ttsErrorMessage = if (ownsPlayback) ttsState.errorMessage else it.ttsErrorMessage,
                        sleepTimerMinutes = ttsState.sleepTimerMinutes
                    )
                }
                if (ownsPlayback) {
                    followPlaybackChapter(ttsState.nowPlaying)
                    // Hands-free listening never calls the manual seek/skip paths that used to be
                    // the only place progress got saved, so an autonomous sentence advance (the
                    // common case) was never persisted — resuming after a kill landed wherever the
                    // listener last tapped, not where they last heard.
                    val book = _uiState.value.book
                    if (book != null) {
                        saveProgress(book.id, ttsState.nowPlaying?.chapterIndex ?: _uiState.value.currentChapterIndex, ttsState.currentSentenceIndex)
                    }
                }
            }
        }
    }

    private fun followPlaybackChapter(playing: NowPlaying?) {
        val state = _uiState.value
        val book = state.book ?: return
        if (playing?.bookId != book.id || playing.chapterIndex == state.currentChapterIndex) return
        val chapter = book.chapters.getOrNull(playing.chapterIndex) ?: return
        sentences = TtsTextParser.sentences(chapter.content)
        _uiState.update {
            it.copy(
                currentChapterIndex = playing.chapterIndex,
                currentChapter = chapter,
                currentSentenceIndex = 0,
                textChunks = sentences.mapIndexed { index, text ->
                    TextChunk(id = "${book.id}:${playing.chapterIndex}:$index", text = text)
                }
            )
        }
        publishChapterHighlights()
        saveProgress(book.id, playing.chapterIndex, 0)
    }

    /**
     * Highlights arrive for the whole book once and are re-sliced per chapter, so flipping chapters
     * doesn't re-query the database on every tap.
     */
    private fun observeHighlights(bookId: String) {
        highlightsJob?.cancel()
        highlightsJob = viewModelScope.launch {
            bookRepository.getHighlightsForBook(bookId).collect { highlights ->
                allHighlights = highlights
                publishChapterHighlights()
            }
        }
    }

    private fun publishChapterHighlights() {
        val chapterIndex = _uiState.value.currentChapterIndex
        _uiState.update { state ->
            state.copy(
                chapterHighlights = allHighlights
                    .filter { it.chapterIndex == chapterIndex }
                    .associateBy { it.sentenceIndex }
            )
        }
    }

    fun loadBook(bookId: String, bookmarkChapterIndex: Int? = null, bookmarkSentenceIndex: Int? = null, listen: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            ttsManager.prepareVoice(load = true)
            val book = bookRepository.getBookById(bookId)
            if (book != null) {
                listeningTracker.setCurrentBook(bookId)
                observeHighlights(bookId)
                val chapterIndex = (bookmarkChapterIndex ?: book.currentChapterIndex)
                    .coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0))
                val chapter = book.chapters.getOrNull(chapterIndex)
                sentences = TtsTextParser.sentences(chapter?.content ?: "")
                val position = (bookmarkSentenceIndex ?: book.currentPosition)
                    .coerceIn(0, (sentences.size - 1).coerceAtLeast(0))
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        book = book,
                        currentChapterIndex = chapterIndex,
                        currentChapter = chapter,
                        currentSentenceIndex = position,
                        textChunks = sentences.mapIndexed { index, text ->
                            TextChunk(id = "$bookId:$chapterIndex:$index", text = text)
                        }
                    )
                }
                followPlaybackChapter(ttsManager.state.value.nowPlaying)
                startOnOpen(book, listen)
            } else {
                _uiState.update { it.copy(isLoading = false, errorMessage = context.getString(R.string.book_not_found)) }
            }
        }
    }

    /** Starts the voice once per opening: turning the phone reloads the book and must not restart it. */
    private suspend fun startOnOpen(book: com.voxleaf.reader.domain.repository.Book, listen: Boolean) {
        if (startedOnOpen) return
        startedOnOpen = true
        if (!listen && appSettingsManager.autoPlayFlow.firstOrNull() != true) return
        // The saved voice arrives with the voice list; starting earlier would open in the default one.
        val tts = withTimeoutOrNull(VOICE_WAIT_MS) { ttsManager.state.first { !it.isLoadingVoices } }
            ?: ttsManager.state.value
        val thisBook = tts.nowPlaying?.bookId == book.id
        when {
            thisBook && tts.isPaused -> ttsManager.resume()
            thisBook && (tts.isSpeaking || tts.isPreparing) -> Unit
            // The setting never interrupts another book; a listen button is a request to switch.
            !listen && tts.nowPlaying != null -> Unit
            else -> playBook(book, _uiState.value.currentChapterIndex, _uiState.value.currentSentenceIndex)
        }
    }

    fun handleAction(action: ReaderUiAction) {
        when (action) {
            ReaderUiAction.OnPlayPauseTts -> {
                val state = _uiState.value
                if (state.isTtsPlaying) {
                    ttsManager.pause()
                } else if (state.isTtsPaused) {
                    ttsManager.resume()
                } else if (state.isTtsPreparing || state.isFinished) {
                    ttsManager.togglePlayback()
                } else {
                    state.book?.let { book ->
                        playBook(book, state.currentChapterIndex, state.currentSentenceIndex)
                    }
                }
            }
            ReaderUiAction.OnStopTts -> {
                ttsManager.stop()
            }
            is ReaderUiAction.OnChangeChapter -> {
                val book = _uiState.value.book ?: return
                val newIndex = action.newIndex.coerceIn(0, book.chapters.size - 1)
                val wasPlaying = _uiState.value.isTtsPlaying || _uiState.value.isTtsPreparing
                val newChapter = book.chapters.getOrNull(newIndex)
                sentences = TtsTextParser.sentences(newChapter?.content ?: "")
                _uiState.update {
                    it.copy(
                        currentChapterIndex = newIndex,
                        currentChapter = newChapter,
                        currentSentenceIndex = 0,
                        textChunks = sentences.mapIndexed { index, text ->
                            TextChunk(id = "${book.id}:$newIndex:$index", text = text)
                        }
                    )
                }
                publishChapterHighlights()
                saveProgress(book.id, newIndex, 0)
                if (wasPlaying) {
                    playBook(book, newIndex, 0)
                } else {
                    ttsManager.stopBook(book.id)
                }
            }
            is ReaderUiAction.OnJumpTo -> {
                val book = _uiState.value.book ?: return
                val playing = _uiState.value.isTtsPlaying || _uiState.value.isTtsPreparing
                if (playing) {
                    playBook(book, action.chapterIndex, action.sentenceIndex)
                } else {
                    ttsManager.stopBook(book.id)
                    saveProgress(book.id, action.chapterIndex, action.sentenceIndex)
                    loadBook(book.id, action.chapterIndex, action.sentenceIndex)
                }
            }
            is ReaderUiAction.OnChangeTheme -> {
                _uiState.update { it.copy(readerTheme = action.theme) }
                viewModelScope.launch { appSettingsManager.setReaderTheme(action.theme.name) }
            }
            is ReaderUiAction.OnChangeFontFamily -> {
                _uiState.update { it.copy(readerFontFamily = action.fontFamily) }
                viewModelScope.launch { appSettingsManager.setReaderFontFamily(action.fontFamily.name) }
            }
            is ReaderUiAction.OnChangeLineSpacing -> {
                _uiState.update { it.copy(lineSpacingMultiplier = action.multiplier) }
                viewModelScope.launch { appSettingsManager.setReaderLineSpacing(action.multiplier) }
            }
            is ReaderUiAction.OnChangeFontSize -> {
                val newSize = (_uiState.value.fontSizeSp + action.deltaSp).coerceIn(12, 36)
                _uiState.update { it.copy(fontSizeSp = newSize) }
                viewModelScope.launch { appSettingsManager.setReaderFontSize(newSize) }
            }
            is ReaderUiAction.OnSetTtsSpeed -> {
                ttsManager.setSpeechRate(action.rate)
                viewModelScope.launch { appSettingsManager.setTtsRate(action.rate) }
            }
            is ReaderUiAction.OnSetTtsVoice -> {
                ttsManager.setVoice(action.voiceId)
                viewModelScope.launch { appSettingsManager.setTtsVoice(action.voiceId) }
            }
            is ReaderUiAction.OnSetTtsEngine -> {
                ttsManager.setEngine(action.engineId)
                viewModelScope.launch { appSettingsManager.setTtsEngine(action.engineId.storageKey) }
            }
            is ReaderUiAction.OnAddBookmark -> {
                val state = _uiState.value
                val book = state.book ?: return
                val chapter = state.currentChapter ?: return
                val currentText = sentences.getOrNull(state.currentSentenceIndex)
                    ?: chapter.content.take(120)

                viewModelScope.launch {
                    val bookmark = Bookmark(
                        id = "bm_${System.currentTimeMillis()}",
                        bookId = book.id,
                        chapterIndex = state.currentChapterIndex,
                        sentenceIndex = state.currentSentenceIndex,
                        chapterTitle = chapter.title,
                        textSnippet = currentText,
                        note = action.note.ifBlank { null }
                    )
                    bookRepository.addBookmark(bookmark)
                    _uiState.update { it.copy(bookmarkAddedMessage = context.getString(R.string.reader_bookmark_saved)) }
                    delay(2000)
                    _uiState.update { it.copy(bookmarkAddedMessage = null) }
                }
            }
            is ReaderUiAction.OnStartMarking -> {
                val index = action.sentenceIndex.takeIf { it in sentences.indices } ?: return
                _uiState.update { it.copy(markingSentenceIndex = index) }
            }
            ReaderUiAction.OnDismissMarking -> {
                _uiState.update { it.copy(markingSentenceIndex = null) }
            }
            is ReaderUiAction.OnSaveHighlight -> {
                val state = _uiState.value
                val book = state.book ?: return
                val chapter = state.currentChapter ?: return
                val sentenceIndex = state.markingSentenceIndex ?: return
                val text = sentences.getOrNull(sentenceIndex) ?: return
                val existing = state.chapterHighlights[sentenceIndex]

                viewModelScope.launch {
                    bookRepository.addHighlight(
                        Highlight(
                            // Reusing the existing id makes recoloring or annotating an update, not a duplicate.
                            id = existing?.id ?: "hl_${System.currentTimeMillis()}",
                            bookId = book.id,
                            chapterIndex = state.currentChapterIndex,
                            sentenceIndex = sentenceIndex,
                            chapterTitle = chapter.title,
                            text = text,
                            colorIndex = action.colorIndex,
                            note = action.note.ifBlank { null }
                        )
                    )
                    _uiState.update {
                        it.copy(markingSentenceIndex = null, bookmarkAddedMessage = context.getString(R.string.reader_passage_highlighted))
                    }
                    delay(2000)
                    _uiState.update { it.copy(bookmarkAddedMessage = null) }
                }
            }
            is ReaderUiAction.OnRemoveHighlight -> {
                val state = _uiState.value
                val book = state.book ?: return
                viewModelScope.launch {
                    bookRepository.removeHighlightAt(book.id, state.currentChapterIndex, action.sentenceIndex)
                    _uiState.update { it.copy(markingSentenceIndex = null) }
                }
            }
            ReaderUiAction.OnPreviousSentence -> skip({ it.skip(-1) }) { it - 1 }
            ReaderUiAction.OnNextSentence -> skip({ it.skip(+1) }) { it + 1 }
            is ReaderUiAction.OnSeekToSentence -> {
                val newIndex = action.sentenceIndex.coerceIn(0, (sentences.size - 1).coerceAtLeast(0))
                _uiState.update { it.copy(currentSentenceIndex = newIndex) }
                val state = _uiState.value
                state.book?.let { saveProgress(it.id, state.currentChapterIndex, newIndex) }
                if (ownsPlayback()) {
                    ttsManager.seekToSentence(newIndex)
                }
            }
            ReaderUiAction.OnSkipBack -> skipSeconds(-SKIP_SECONDS)
            ReaderUiAction.OnSkipForward -> skipSeconds(SKIP_SECONDS)
            is ReaderUiAction.OnSleepTimer -> {
                ttsManager.setSleepTimer(action.minutes)
            }
        }
    }

    /**
     * Synthesis outruns speech, so a chapter is streamed sentence by sentence with the buffer
     * running ahead of the voice; there is nothing to render first and nothing to wait for.
     */
    private fun playBook(book: com.voxleaf.reader.domain.repository.Book, chapterIndex: Int, sentenceIndex: Int) {
        ttsManager.speakChapters(
            chapters = book.chapters.mapIndexed { index, chapter ->
                TtsChapter(
                    nowPlaying = NowPlaying(book.id, book.title, index, chapter.title, book.coverImagePath),
                    text = chapter.content
                )
            },
            startChapterIndex = chapterIndex,
            startSentenceIndex = sentenceIndex
        )
    }

    /** Whether the player is holding this book: speaking, getting ready, paused or at its end. */
    private fun ownsPlayback(): Boolean {
        val playing = ttsManager.state.value.nowPlaying ?: return false
        return playing.bookId == _uiState.value.book?.id
    }

    /**
     * While the player holds this book it does the moving, chapter ends included, and this screen
     * follows it. Otherwise only the place on the page moves, for Play to start from.
     */
    private fun skip(inPlayer: (TtsManager) -> Unit, onPage: (Int) -> Int) {
        if (ownsPlayback()) return inPlayer(ttsManager)
        val state = _uiState.value
        val book = state.book ?: return
        if (sentences.isEmpty()) return
        val target = onPage(state.currentSentenceIndex)
        if (target > sentences.lastIndex && state.currentChapterIndex < book.chapters.lastIndex) {
            handleAction(ReaderUiAction.OnChangeChapter(state.currentChapterIndex + 1))
            return
        }
        val index = target.coerceIn(0, sentences.lastIndex)
        _uiState.update { it.copy(currentSentenceIndex = index) }
        saveProgress(book.id, state.currentChapterIndex, index)
    }

    /** Sentences run from three to sixty words, so this counts words at the current speed. */
    private fun skipSeconds(deltaSeconds: Int) = skip({ it.skipSeconds(deltaSeconds) }) { current ->
        val target = sentenceAfterSeconds(sentences, current, deltaSeconds, _uiState.value.ttsRate)
        if (target != current) target else current + deltaSeconds.sign
    }

    private fun saveProgress(bookId: String, chapterIndex: Int, sentenceIndex: Int) {
        viewModelScope.launch {
            bookRepository.updateBookProgress(bookId, chapterIndex, sentenceIndex)
        }
    }

    companion object {
        /** The number drawn inside the player's back and forward arrows. */
        const val SKIP_SECONDS = 15
        private const val VOICE_WAIT_MS = 5_000L
    }
}
