package com.voxleaf.reader.tts

import com.voxleaf.reader.BuildConfig
import com.voxleaf.reader.billing.ProStore
import com.voxleaf.reader.domain.repository.BookRepository
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Accumulates listening time while the offline voice is actually speaking.
 *
 * Lives at the application scope on purpose: playback continues in the foreground service after the
 * reader's ViewModel is gone, and a ViewModel-side timer would drop exactly the long background
 * sessions the stats screen exists to show. The reading place is saved here for the same reason:
 * leaving the reader while the voice went on used to leave the place where the screen was closed.
 *
 * Every second of speech counts, and the silence while a slow phone makes the next sentence does not. It used
 * to look once in 15 seconds and count all of them or none.
 *
 * Also enforces the free tier's daily listening limit ([BuildConfig.DAILY_LISTEN_LIMIT_SECONDS],
 * lifted by [ProStore]):
 * every route into playback (reader, player bar, notification, headset) ends in [TtsManager]
 * speaking, so pausing here covers them all without a check at each call site.
 * ponytail: the total comes from the local stats table, so clearing app data resets it. Move it
 * behind the store's purchase check if that ever matters.
 */
@Singleton
class ListeningTracker internal constructor(
    private val ttsManager: TtsManager,
    private val bookRepository: BookRepository,
    private val proStore: ProStore,
    private val scope: CoroutineScope
) {
    @Inject
    constructor(ttsManager: TtsManager, bookRepository: BookRepository, proStore: ProStore) :
        this(ttsManager, bookRepository, proStore, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    private val _limitReached = MutableStateFlow(false)

    /** True after playback was stopped by the daily limit, until [dismissLimit]. */
    val limitReached: StateFlow<Boolean> = _limitReached.asStateFlow()

    init {
        scope.launch {
            ttsManager.state
                .map { state -> state.nowPlaying?.bookId?.takeIf { state.isSpeaking || state.isPreparing } }
                .distinctUntilChanged()
                .collectLatest { bookId -> if (bookId != null) countListening(bookId) }
        }
        scope.launch {
            ttsManager.state
                .filter { it.isSpeaking }
                .mapNotNull { state -> state.nowPlaying?.let { Triple(it.bookId, it.chapterIndex, state.currentSentenceIndex) } }
                .distinctUntilChanged()
                .collect { (bookId, chapter, sentence) ->
                    runCatching { bookRepository.updateBookProgress(bookId, chapter, sentence) }
                }
        }
        if (BuildConfig.DAILY_LISTEN_LIMIT_SECONDS > 0) {
            scope.launch {
                ttsManager.state.map { it.isSpeaking || it.isPreparing }
                    .distinctUntilChanged()
                    .filter { it }
                    .collect { enforceLimit() }
            }
        }
    }

    fun dismissLimit() {
        _limitReached.value = false
    }

    /** Until the book stops or another takes over. */
    private suspend fun countListening(bookId: String) {
        var heard = 0
        try {
            while (true) {
                delay(1000)
                if (ttsManager.state.value.isSpeaking) heard++
                if (heard >= SAVE_EVERY_SECONDS) {
                    runCatching { bookRepository.recordListening(bookId, heard) }
                    heard = 0
                    // On its own, because the pause it may bring ends this count.
                    scope.launch { enforceLimit() }
                }
            }
        } finally {
            if (heard > 0) withContext(NonCancellable) { runCatching { bookRepository.recordListening(bookId, heard) } }
        }
    }

    private suspend fun enforceLimit() {
        val limit = BuildConfig.DAILY_LISTEN_LIMIT_SECONDS
        if (limit <= 0 || proStore.isPro.first()) return
        if (bookRepository.getListeningSecondsSince(LocalDate.now()) < limit) return
        withContext(Dispatchers.Main) { ttsManager.pause() }
        _limitReached.value = true
    }

    private companion object {
        // Short enough that quitting mid-tick loses little, long enough to keep DB writes rare.
        const val SAVE_EVERY_SECONDS = 15
    }
}
