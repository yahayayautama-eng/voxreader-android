package com.voxleaf.reader.tts

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechTurnsTest {
    @Test
    fun `quick presses of Next make only the line they end on`() = runTest {
        val turns = SpeechTurns()
        val made = mutableListOf<String>()
        val first = CompletableDeferred<Unit>()
        launch {
            turns.take("first", { null }, { made += "first"; withContext(NonCancellable) { first.await() }; "first" })
        }
        runCurrent()
        for (press in 1..5) {
            val job = launch { turns.take("line $press", { null }, { made += "line $press"; "line $press" }) }
            runCurrent()
            advanceTimeBy(100)
            if (press < 5) job.cancel()
        }
        advanceTimeBy(SpeechTurns.SETTLE_MS)
        runCurrent()
        assertEquals(listOf("first", "line 5"), made)
        first.complete(Unit)
        advanceUntilIdle()
    }

    @Test
    fun `a line already being made is waited for, not made again`() = runTest {
        val turns = SpeechTurns()
        var kept: String? = null
        var times = 0
        val done = CompletableDeferred<Unit>()
        suspend fun ask() = turns.take("same", { kept }, { times++; done.await(); "sound".also { kept = it } })
        val one = async { ask() }
        runCurrent()
        val two = async { ask() }
        advanceTimeBy(5_000)
        done.complete(Unit)
        assertEquals("sound", one.await())
        assertEquals("sound", two.await())
        assertEquals(1, times)
    }
}
