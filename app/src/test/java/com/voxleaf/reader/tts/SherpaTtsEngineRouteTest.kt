package com.voxleaf.reader.tts

import com.voxleaf.reader.tts.SherpaTtsEngine.Companion.kokoroText
import com.voxleaf.reader.tts.SherpaTtsEngine.Companion.kokoroVoiceId
import com.voxleaf.reader.tts.SherpaTtsEngine.Companion.route
import com.voxleaf.reader.tts.SherpaTtsEngine.Companion.spokenVoiceId
import com.voxleaf.reader.tts.SherpaTtsEngine.Companion.voiceId
import com.voxleaf.reader.tts.SherpaTtsEngine.Companion.voiceThreads
import com.voxleaf.reader.tts.SherpaTtsEngine.Companion.windowsVoiceId
import com.voxleaf.reader.tts.SherpaTtsEngine.Route
import com.voxleaf.reader.tts.SherpaTtsEngine.VoiceModel.KOKORO
import com.voxleaf.reader.tts.SherpaTtsEngine.VoiceModel.PIPER
import org.junit.Assert.assertEquals
import org.junit.Test

class SherpaTtsEngineRouteTest {
    @Test
    fun `english text with a piper voice stays on piper`() {
        assertEquals(Route(PIPER, 109), route("Chapter one.", voiceId(109), englishOnly = false))
    }

    @Test
    fun `chinese text always goes to kokoro, keeping a chosen chinese speaker`() {
        assertEquals(Route(KOKORO, 3), route("今天下雨了。", voiceId(109), englishOnly = false))
        assertEquals(Route(KOKORO, 3), route("今天下雨了。", kokoroVoiceId(1), englishOnly = false))
        assertEquals(Route(KOKORO, 58), route("今天下雨了。", kokoroVoiceId(58), englishOnly = false))
    }

    @Test
    fun `english text with a kokoro voice stays on kokoro in an english speaker`() {
        assertEquals(Route(KOKORO, 2), route("Chapter one.", kokoroVoiceId(2), englishOnly = false))
        assertEquals(Route(KOKORO, 0), route("Chapter one.", kokoroVoiceId(58), englishOnly = false))
    }

    @Test
    fun `unknown voice ids fall back to the default piper narrator`() {
        assertEquals(Route(PIPER, 79), route("Chapter one.", "old-engine-voice", englishOnly = false))
    }

    @Test
    fun `spoken voice names the kokoro speaker that reads chinese, not the chosen narrator`() {
        assertEquals(kokoroVoiceId(3), spokenVoiceId("今天下雨了。", voiceId(79), englishOnly = false))
        assertEquals(voiceId(79), spokenVoiceId("Chapter one.", voiceId(79), englishOnly = false))
    }

    @Test
    fun `full-width chinese punctuation becomes ascii kokoro can tokenize`() {
        assertEquals("他说:“你好,世界!”(完)", kokoroText("他说：「你好，世界！」（完）"))
        assertEquals("Plain text.", kokoroText("Plain text."))
    }

    @Test
    fun `windows voices always speak with their own kokoro speaker`() {
        assertEquals(Route(KOKORO, 7), route("Chapter one.", windowsVoiceId(7), englishOnly = true))
        assertEquals(windowsVoiceId(7), spokenVoiceId("Chapter one.", windowsVoiceId(7), englishOnly = true))
    }

    @Test
    fun `the voice runs on the quick cores of a phone`() {
        // Xiaomi 14T: one core at 3.35 GHz, three at 3.2, four small ones at 2.2.
        assertEquals(4, voiceThreads(8, List(4) { 2_200_000 } + List(3) { 3_200_000 } + 3_350_000))
        assertEquals(2, voiceThreads(8, List(6) { 2_000_000 } + List(2) { 2_400_000 }))
        assertEquals(4, voiceThreads(8, List(8) { 1_800_000 }))
        assertEquals(4, voiceThreads(8, emptyList()))
        assertEquals(2, voiceThreads(2, listOf(2_000_000, 2_000_000)))
    }

    @Test
    fun `the windows set has eleven voices and three are free`() {
        assertEquals(11, SherpaTtsEngine.WINDOWS_VOICES.size)
        assertEquals(
            listOf("Classic", "Adam", "Emma"),
            SherpaTtsEngine.WINDOWS_VOICES.filterNot { it.requiresPro }.map { it.displayName }
        )
    }
}
