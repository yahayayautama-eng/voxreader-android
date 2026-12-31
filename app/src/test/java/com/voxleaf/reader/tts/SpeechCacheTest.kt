package com.voxleaf.reader.tts

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SpeechCacheTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `gives back what was saved and forgets the oldest when full`() {
        val cache = SpeechCache(folder.newFolder("speech"), maxBytes = 250)
        val speech = folder.newFile("speech.wav").apply { writeBytes(ByteArray(100) { it.toByte() }) }
        val copy = java.io.File(folder.root, "copy.wav")

        assertFalse(cache.copyTo("a", copy))
        cache.save("a", speech)
        assertTrue(cache.copyTo("a", copy))
        assertArrayEquals(speech.readBytes(), copy.readBytes())

        folder.root.resolve("speech").listFiles()!!.forEach { it.setLastModified(1_000) }
        cache.save("b", speech)
        cache.save("c", speech)
        assertFalse(cache.copyTo("a", copy))
        assertTrue(cache.copyTo("b", copy) && cache.copyTo("c", copy))

        cache.clear()
        assertFalse(cache.copyTo("c", copy))
    }
}
