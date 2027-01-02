package com.voxleaf.reader.tts

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.voxleaf.reader.data.local.datastore.AppSettingsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import java.io.File
import java.time.Duration

/**
 * Covers [TtsManager]'s decision-making: engine selection, fallback, queueing, and the estimated
 * clock. Every playback defect found by hand in this app so far lived in this class, and none of it
 * was reachable by a test until the manager depended on [TtsEngine] rather than on the concrete
 * engines.
 *
 * Audio output itself is not asserted, since MediaPlayer is a real decoder the JVM cannot run. What
 * is asserted is everything that decides what gets handed to it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class TtsManagerTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var offline: FakeEngine
    private lateinit var online: FakeEngine

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        offline = FakeEngine(requiresNetwork = false, voices = listOf(voice("sherpa:libritts:79", "Ada")))
        online = FakeEngine(requiresNetwork = true, voices = listOf(voice("en-US-AriaNeural", "Aria")))
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun manager() = TtsManager(
        context = context,
        offlineEngine = { offline },
        edgeEngine = { online },
        appSettingsManager = AppSettingsManager(context)
    )

    private fun voice(id: String, name: String) = EngineVoice(id, name, "en-US")

    @Test
    fun `speaking a chapter reports its sentence count and now playing`() = runTest(dispatcher) {
        val manager = manager()

        manager.speakChapters(
            chapters = listOf(chapter(0, "One two three. Four five six.")),
            startChapterIndex = 0
        )
        advanceUntilIdle()

        assertEquals(2, manager.state.value.totalSentences)
        assertEquals("Book", manager.state.value.nowPlaying?.bookTitle)
    }

    /** An empty chapter is not a stopping point; the queue should roll on to the next one. */
    @Test
    fun `empty chapters are skipped when starting a book`() = runTest(dispatcher) {
        val manager = manager()

        manager.speakChapters(
            chapters = listOf(chapter(0, "   "), chapter(1, "Real content here.")),
            startChapterIndex = 0
        )
        advanceUntilIdle()

        assertEquals(1, manager.state.value.nowPlaying?.chapterIndex)
    }

    /**
     * The regression that used to stop playback dead when Wi-Fi dropped mid-chapter: the online
     * engine returning null must fall back to the bundled voice rather than ending the session.
     */
    @Test
    fun `online failure falls back to the offline voice`() = runTest(dispatcher) {
        online.failSynthesis = true
        val manager = manager()
        manager.setEngine(EngineId.EDGE)
        advanceUntilIdle()

        manager.speakSentences(listOf("A sentence to speak."))
        advanceUntilIdle()

        assertTrue("offline engine should have been asked", offline.synthesisCalls > 0)
        assertEquals(EngineId.EDGE, manager.state.value.engineId)
    }

    @Test
    fun `both engines failing surfaces an error and stops`() = runTest(dispatcher) {
        offline.failSynthesis = true
        val manager = manager()

        manager.speakSentences(listOf("A sentence to speak."))
        advanceUntilIdle()

        assertNotNull(manager.state.value.errorMessage)
        assertFalse(manager.state.value.isSpeaking)
    }

    @Test
    fun `stop clears the session so nothing is left playing`() = runTest(dispatcher) {
        val manager = manager()
        manager.speakChapters(listOf(chapter(0, "Something to say.")), startChapterIndex = 0)
        advanceUntilIdle()

        manager.stop()
        advanceUntilIdle()

        assertNull(manager.state.value.nowPlaying)
        assertFalse(manager.state.value.isSpeaking)
        assertFalse(manager.state.value.isPaused)
        assertEquals(0, manager.state.value.currentSentenceIndex)
    }

    /** Switching engines must re-fetch voices and land on one that engine actually offers. */
    @Test
    fun `switching engine adopts a voice from the new engine`() = runTest(dispatcher) {
        val manager = manager()

        manager.setEngine(EngineId.EDGE)
        advanceUntilIdle()

        assertEquals(EngineId.EDGE, manager.state.value.engineId)
        assertEquals("en-US-AriaNeural", manager.state.value.selectedVoicePath)
    }

    /** A persisted engine and voice pair has to be applied together or the voice is lost to the race. */
    @Test
    fun `engine and voice are applied together`() = runTest(dispatcher) {
        online.voices = listOf(voice("en-US-GuyNeural", "Guy"), voice("en-US-AriaNeural", "Aria"))
        val manager = manager()

        manager.setEngineAndVoice(EngineId.EDGE, "en-US-GuyNeural")
        advanceUntilIdle()

        assertEquals("en-US-GuyNeural", manager.state.value.selectedVoicePath)
    }

    /**
     * Half-switching is what produced a bundled offline narrator labelled "Online": the engine moved
     * to Edge, its voice list failed to load, and the previous engine's voices stayed in place under
     * the new engine's name.
     */
    @Test
    fun `an engine whose voices fail to load does not become the active engine`() = runTest(dispatcher) {
        online.voices = emptyList()
        val manager = manager()
        val voiceBefore = manager.state.value.selectedVoicePath

        manager.setEngine(EngineId.EDGE)
        advanceUntilIdle()

        assertEquals(EngineId.OFFLINE, manager.state.value.engineId)
        assertEquals(voiceBefore, manager.state.value.selectedVoicePath)
        assertNotNull(manager.state.value.errorMessage)
    }

    /**
     * While the new engine's voices are still loading the app must not already claim that engine:
     * that window is what showed a bundled offline narrator labelled "Online".
     */
    @Test
    fun `the engine does not change until its voices have loaded`() = runTest(dispatcher) {
        val manager = manager()

        manager.setEngine(EngineId.EDGE)
        // Deliberately no advanceUntilIdle: this is the in-flight window.

        assertEquals(EngineId.OFFLINE, manager.state.value.engineId)
        assertEquals(SherpaTtsEngine.DEFAULT_VOICE, manager.state.value.selectedVoicePath)
        assertTrue(manager.state.value.isLoadingVoices)

        advanceUntilIdle()
        assertEquals(EngineId.EDGE, manager.state.value.engineId)
        assertEquals("en-US-AriaNeural", manager.state.value.selectedVoicePath)
    }

    @Test
    fun `speech rate is clamped to a usable range`() = runTest(dispatcher) {
        val manager = manager()

        manager.setSpeechRate(9f)
        assertEquals(2f, manager.state.value.speechRate, 0.001f)

        manager.setSpeechRate(0.01f)
        assertEquals(0.5f, manager.state.value.speechRate, 0.001f)
    }

    /** The estimated clock backs the lock-screen scrubber, so it must grow with the chapter. */
    @Test
    fun `estimated duration reflects the length of the chapter`() = runTest(dispatcher) {
        val manager = manager()
        val long = (1..40).joinToString(" ") { "Sentence number $it is here." }

        manager.speakSentences(listOf(long))
        advanceUntilIdle()

        assertTrue(
            "expected a non-zero estimate, got " + manager.state.value.estimatedDurationMs,
            manager.state.value.estimatedDurationMs > 0
        )
    }

    /** A scrub past the end must land on the last sentence rather than run off the list. */
    @Test
    fun `seeking beyond the end clamps to the final sentence`() = runTest(dispatcher) {
        val manager = manager()
        manager.speakSentences(listOf("First one.", "Second one.", "Third one."))
        advanceUntilIdle()

        manager.seekToMillis(Long.MAX_VALUE / 2)
        advanceUntilIdle()

        assertEquals(2, manager.state.value.currentSentenceIndex)
    }

    @Test
    fun `seeking to zero returns to the first sentence`() = runTest(dispatcher) {
        val manager = manager()
        manager.speakSentences(listOf("First one.", "Second one.", "Third one."))
        advanceUntilIdle()
        manager.seekToSentence(2)
        advanceUntilIdle()

        manager.seekToMillis(0L)
        advanceUntilIdle()

        assertEquals(0, manager.state.value.currentSentenceIndex)
    }

    @Test
    fun `skip is bounded by the sentences available`() = runTest(dispatcher) {
        val manager = manager()
        manager.speakSentences(listOf("One here.", "Two here."))
        advanceUntilIdle()

        manager.skip(50)
        advanceUntilIdle()
        assertEquals(1, manager.state.value.currentSentenceIndex)

        manager.skip(-50)
        advanceUntilIdle()
        assertEquals(0, manager.state.value.currentSentenceIndex)
    }

    @Test
    fun `the sleep timer falls silent and keeps the place`() = runTest(dispatcher) {
        playableAudio()
        val manager = manager()
        manager.speakChapters(listOf(chapter(0, "One one. Two two. Three three.")), 0, 1)
        runCurrent()
        manager.setSleepTimer(15)
        advanceTimeBy(15 * 60_000L + 1)
        assertTrue(manager.state.value.isPaused)
        assertNull(manager.state.value.sleepTimerMinutes)
        assertEquals(1, manager.state.value.currentSentenceIndex)
        assertEquals("Book", manager.state.value.nowPlaying?.bookTitle)
        manager.stop()
    }

    @Test
    fun `clearing the sleep timer removes it from state`() = runTest(dispatcher) {
        val manager = manager()

        manager.setSleepTimer(15)
        assertEquals(15, manager.state.value.sleepTimerMinutes)

        manager.setSleepTimer(null)
        assertNull(manager.state.value.sleepTimerMinutes)
    }

    /** Lets the fake phone play: every file lasts 200 ms, and both clocks move together. */
    private fun TestScope.listen(ms: Long = 5_000) {
        repeat((ms / 50).toInt()) {
            advanceTimeBy(50)
            runCurrent()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        }
    }

    private fun playableAudio() = ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(200, 5) }

    private fun TtsState.isLoading() = isPreparing && !isSpeaking

    /** The endless loading a reader met: one line the voice cannot say used to kill the queue for good. */
    @Test
    fun `a line with nothing to say is passed over`() = runTest(dispatcher) {
        playableAudio()
        val manager = manager()
        manager.speakChapters(listOf(chapter(0, "First one. . . . * * * Last one. . .")), startChapterIndex = 0)
        listen()

        assertTrue(manager.state.value.isFinished)
        assertFalse(manager.state.value.isLoading())
        assertNull(manager.state.value.errorMessage)
        assertEquals(listOf("First one.", "* * * Last one."), offline.spoken)
    }

    @Test
    fun `one line the voice fails on does not stop the book`() = runTest(dispatcher) {
        playableAudio()
        offline.failOn = setOf("Broken one.")
        val manager = manager()
        manager.speakChapters(listOf(chapter(0, "First one. Broken one. Last one.")), startChapterIndex = 0)
        listen()

        assertTrue(manager.state.value.isFinished)
        assertNull(manager.state.value.errorMessage)
    }

    @Test
    fun `a voice that breaks half way ends in an error, not in loading`() = runTest(dispatcher) {
        playableAudio()
        offline.failOn = setOf("Two b.", "Three c.", "Four d.", "Five e.")
        val manager = manager()
        manager.speakChapters(listOf(chapter(0, "One a. Two b. Three c. Four d. Five e.")), startChapterIndex = 0)
        listen()

        assertFalse(manager.state.value.isLoading())
        assertNotNull(manager.state.value.errorMessage)
    }

    @Test
    fun `next goes on into the next chapter and ends quietly at the end of the book`() = runTest(dispatcher) {
        playableAudio()
        val manager = manager()
        val book = listOf(chapter(0, "Only one."), chapter(1, "  "), chapter(2, "The end."), chapter(3, "* * *"))
        manager.speakChapters(book, startChapterIndex = 0)
        listen(100)

        manager.skip(+1)
        listen(100)
        assertEquals(2, manager.state.value.nowPlaying?.chapterIndex)

        repeat(3) { manager.skip(+1); listen(100) }
        manager.skipSeconds(+15)
        listen(100)
        assertTrue(manager.state.value.isFinished)
        assertFalse(manager.state.value.isPreparing)
        assertFalse(manager.state.value.isSpeaking)

        manager.togglePlayback()
        listen(100)
        assertEquals("play after the end starts over", 0, manager.state.value.nowPlaying?.chapterIndex)
    }

    @Test
    fun `previous at the start of a chapter goes to the end of the one before`() = runTest(dispatcher) {
        playableAudio()
        val manager = manager()
        manager.speakChapters(listOf(chapter(0, "One. Two."), chapter(1, "Three.")), startChapterIndex = 1)
        listen(100)

        manager.skip(-1)
        assertEquals(0, manager.state.value.nowPlaying?.chapterIndex)
        assertEquals(1, manager.state.value.currentSentenceIndex)

        repeat(3) { manager.skip(-1) }
        assertEquals(0, manager.state.value.currentSentenceIndex)
        assertFalse(manager.state.value.isFinished)
    }

    @Test
    fun `skipping while paused moves the place and stays paused`() = runTest(dispatcher) {
        playableAudio()
        val manager = manager()
        manager.speakChapters(listOf(chapter(0, "One here. Two here. Three here.")), startChapterIndex = 0)
        listen(100)
        manager.pause()

        manager.skip(+1)
        listen(1_000)
        assertTrue(manager.state.value.isPaused)
        assertEquals(1, manager.state.value.currentSentenceIndex)

        manager.resume()
        listen(100)
        assertTrue(manager.state.value.isSpeaking)
        assertEquals(1, manager.state.value.currentSentenceIndex)
    }

    /** Next used to throw away the sentences already made and make the wanted one again. */
    @Test
    fun `next and back use the speech that is already made`() = runTest(dispatcher) {
        playableAudio()
        val manager = manager()
        val long = "A long sentence that goes on for quite a while, with a comma or two, and then some more words after it."
        manager.speakChapters(listOf(chapter(0, "One here. Two here. $long Four here. Five here.")), startChapterIndex = 0)
        listen(150)
        val made = offline.spoken.toList()

        manager.skip(+2)
        assertEquals(2, manager.state.value.currentSentenceIndex)
        listen(50)
        assertTrue(manager.state.value.isSpeaking)
        assertEquals("nothing is made twice", made, offline.spoken)

        manager.skip(-1)
        listen(300)
        assertTrue("going back asks for the same pieces, which the cache has", made.containsAll(offline.spoken.drop(made.size)))
    }

    /** A deleted book went on being read, and the notification's play button could bring it back. */
    @Test
    fun `deleting the playing book ends it for good`() = runTest(dispatcher) {
        playableAudio()
        val manager = manager()
        manager.speakChapters(listOf(chapter(0, "One. Two. Three. Four.")), startChapterIndex = 0)
        listen(100)

        manager.stopBook("another book")
        assertTrue(manager.state.value.isSpeaking)

        manager.stopBook("book")
        val made = offline.spoken.size
        manager.togglePlayback()
        manager.skip(+1)
        manager.resume()
        listen()
        assertNull(manager.state.value.nowPlaying)
        assertFalse(manager.state.value.isSpeaking || manager.state.value.isPreparing || manager.state.value.isPaused)
        assertEquals(made, offline.spoken.size)
    }

    @Test
    fun `an unreadable end of a book does not leave the old chapter playing`() = runTest(dispatcher) {
        playableAudio()
        val manager = manager()
        val book = listOf(chapter(0, "Something. More."), chapter(1, "   "))
        manager.speakChapters(book, startChapterIndex = 0)
        listen(100)

        manager.speakChapters(book, startChapterIndex = 1)
        assertFalse(manager.state.value.isSpeaking || manager.state.value.isPreparing)
    }

    /** The wait a reader met after each sentence, on a phone that made speech more slowly than it was read. */
    @Test
    fun `a slow voice gathers a few sentences instead of stopping after each one`() = runTest(dispatcher) {
        playableAudio()
        offline.takesMs = 300 // Each sentence is heard for 200.
        val manager = manager()
        manager.speakSentences((1..20).map { "Sentence number $it." })
        var waits = 0
        var waiting = true
        repeat(400) {
            listen(50)
            val now = manager.state.value.isLoading()
            if (now && !waiting) waits++
            waiting = now
        }
        assertTrue(manager.state.value.isFinished)
        assertEquals(20, offline.spoken.size)
        assertTrue("stopped $waits times", waits in 1..5)
        assertTrue(manager.timings.value.longestWaitMs!! > 0)
    }

    @Test
    fun `a quick voice reads on without a stop, into the next chapter too`() = runTest(dispatcher) {
        playableAudio()
        offline.takesMs = 60
        val manager = manager()
        manager.speakChapters(listOf(chapter(0, "One. Two. Three. Four. Five."), chapter(1, "Six. Seven.")), startChapterIndex = 0)
        var loading = 0
        listen(300)
        repeat(60) { listen(50); if (manager.state.value.isLoading()) loading++ }
        assertTrue(manager.state.value.isFinished)
        assertTrue("the opening of the next chapter was not ready", offline.spoken.indexOf("Six.") == 5 && offline.spoken.count { it == "Six." } == 2)
        assertTrue("loading $loading times", loading <= 2)
    }

    private fun chapter(index: Int, text: String) = TtsChapter(
        nowPlaying = NowPlaying("book", "Book", index, "Chapter " + (index + 1)),
        text = text
    )

    /** Writes a real, tiny file so the manager's checks on synthesis output behave as in production. */
    private class FakeEngine(
        override val requiresNetwork: Boolean,
        var voices: List<EngineVoice>,
        var failSynthesis: Boolean = false
    ) : TtsEngine {
        override val id: String get() = if (requiresNetwork) "edge" else "offline"
        override val displayName: String get() = "Fake engine"
        var synthesisCalls = 0
        val spoken = mutableListOf<String>()
        var failOn = emptySet<String>()
        var takesMs = 0L

        override suspend fun listVoices(): List<EngineVoice> = voices

        override suspend fun synthesize(text: String, voiceId: String, speed: Float): File? {
            synthesisCalls++
            kotlinx.coroutines.delay(takesMs)
            if (failSynthesis || text in failOn) return null
            spoken += text
            return File.createTempFile("fake-tts", ".wav").apply {
                writeBytes(ByteArray(128))
                deleteOnExit()
            }
        }
    }
}
