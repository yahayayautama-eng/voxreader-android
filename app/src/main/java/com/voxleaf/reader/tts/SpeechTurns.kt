package com.voxleaf.reader.tts

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Decides when a line may be made. The voice can't be interrupted, so a line that was skipped is
 * finished anyway, and everything made beside it is slower.
 *
 * - Two at a time: the line now wanted starts beside the skipped one.
 * - While one is being made, a new one waits a moment first. Pressing Next five times quickly then
 *   starts only the last line, not five of them.
 * - The same line is never made twice at once: the second asker waits and finds it kept.
 */
internal class SpeechTurns {
    private val places = Semaphore(PLACES)
    private val lines = Array(64) { Mutex() }

    suspend fun <T : Any> take(key: String, kept: () -> T?, make: suspend () -> T?): T? {
        kept()?.let { return it }
        if (places.availablePermits < PLACES) delay(SETTLE_MS)
        return lines[key.hashCode().mod(lines.size)].withLock {
            kept() ?: places.withPermit { make() }
        }
    }

    companion object {
        private const val PLACES = 2
        /** About the time between two unhurried presses of Next. */
        const val SETTLE_MS = 600L
    }
}
