package com.voxleaf.reader.feature.reader

import com.voxleaf.reader.domain.repository.Book
import com.voxleaf.reader.domain.repository.Chapter
import com.voxleaf.reader.domain.repository.Highlight
import com.voxleaf.reader.tts.EngineId

enum class ReaderTheme {
    /** Whatever the rest of the app is showing. */
    APP,
    LIGHT, DARK, SEPIA, NIGHT, OLED, IVORY
}

enum class ReaderFontFamily {
    SERIF, SANS_SERIF, MONOSPACE
}

data class ReaderUiState(
    val isLoading: Boolean = true,
    val book: Book? = null,
    val currentChapterIndex: Int = 0,
    val currentChapter: Chapter? = null,
    val readerTheme: ReaderTheme = ReaderTheme.APP,
    val readerFontFamily: ReaderFontFamily = ReaderFontFamily.SERIF,
    val lineSpacingMultiplier: Float = 1.75f,
    val fontSizeSp: Int = 18,
    val isTtsPlaying: Boolean = false,
    val isTtsPaused: Boolean = false,
    val isTtsPreparing: Boolean = false,
    /** The whole book has been read, so there is nothing to skip forward to and Play starts over. */
    val isFinished: Boolean = false,
    val isAudiobookConverting: Boolean = false,
    val currentSentenceIndex: Int = 0,
    val ttsRate: Float = 1.0f,
    val ttsVoice: String = "default",
    val ttsEngineId: EngineId = EngineId.OFFLINE,
    val availableVoices: List<com.voxleaf.reader.tts.EngineVoice> = emptyList(),
    val sleepTimerMinutes: Int? = null,
    val tintSpokenSentence: Boolean = true,
    val textChunks: List<com.voxleaf.reader.domain.model.tts.TextChunk> = emptyList(),
    val bookmarkAddedMessage: String? = null,
    /** Highlights in the open chapter, keyed by sentence index for O(1) lookup while painting text. */
    val chapterHighlights: Map<Int, Highlight> = emptyMap(),
    /** Sentence the highlight sheet is open for; null when no passage is being marked. */
    val marking: MarkedSentence? = null,
    /** Book failed to load entirely — blanks the reader in favor of a full-screen retry. */
    val errorMessage: String? = null,
    /** A single sentence failed to synthesize during playback — shown inline in the player, book stays visible. */
    val ttsErrorMessage: String? = null
)

/** Taken when the sheet opens, because the voice can turn to the next chapter while a note is written. */
data class MarkedSentence(
    val chapterIndex: Int,
    val sentenceIndex: Int,
    val chapterTitle: String,
    val text: String,
    val existing: Highlight?
)

sealed interface ReaderUiAction {
    data object OnPlayPauseTts : ReaderUiAction
    data object OnStopTts : ReaderUiAction
    data object OnPreviousSentence : ReaderUiAction
    data object OnNextSentence : ReaderUiAction
    data class OnSeekToSentence(val sentenceIndex: Int) : ReaderUiAction
    data object OnSkipBack : ReaderUiAction
    data object OnSkipForward : ReaderUiAction
    data class OnJumpTo(val chapterIndex: Int, val sentenceIndex: Int) : ReaderUiAction
    data class OnChangeChapter(val newIndex: Int) : ReaderUiAction
    data class OnChangeTheme(val theme: ReaderTheme) : ReaderUiAction
    data class OnChangeFontFamily(val fontFamily: ReaderFontFamily) : ReaderUiAction
    data class OnChangeLineSpacing(val multiplier: Float) : ReaderUiAction
    data class OnChangeFontSize(val deltaSp: Int) : ReaderUiAction
    data class OnSetTtsSpeed(val rate: Float) : ReaderUiAction
    data class OnSetTtsVoice(val voiceId: String) : ReaderUiAction
    data class OnSetTtsEngine(val engineId: EngineId) : ReaderUiAction
    /** The place is the one on the page when the note was begun: the voice goes on while it is written. */
    data class OnAddBookmark(val note: String, val chapterIndex: Int, val sentenceIndex: Int) : ReaderUiAction
    /** Long-press on a sentence: opens the marker sheet for it. */
    data class OnStartMarking(val sentenceIndex: Int) : ReaderUiAction
    data object OnDismissMarking : ReaderUiAction
    data class OnSaveHighlight(val colorIndex: Int, val note: String) : ReaderUiAction
    data class OnRemoveHighlight(val sentenceIndex: Int) : ReaderUiAction
    data class OnSleepTimer(val minutes: Int?) : ReaderUiAction
}
