package com.voxleaf.reader.tts

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Speech already made, kept so that stopping, starting again or going back a sentence is heard at
 * once. The oldest goes first when it grows past [maxBytes]. A failed read or write only costs time.
 */
internal class SpeechCache(private val directory: File, private val maxBytes: Long = 48L * 1024 * 1024) {

    /** Copies the saved speech to [target], or returns false when there is none. */
    @Synchronized
    fun copyTo(key: String, target: File): Boolean {
        val saved = file(key)
        if (!saved.isFile) return false
        return try {
            target.parentFile?.mkdirs()
            saved.copyTo(target, overwrite = true)
            saved.setLastModified(System.currentTimeMillis())
            true
        } catch (_: IOException) {
            target.delete()
            false
        }
    }

    @Synchronized
    fun save(key: String, speech: File) {
        val partial = File(directory, "partial")
        try {
            directory.mkdirs()
            speech.copyTo(partial, overwrite = true)
            partial.renameTo(file(key))
        } catch (_: IOException) {
            partial.delete()
        }
        val files = directory.listFiles().orEmpty().sortedBy(File::lastModified)
        var size = files.sumOf(File::length)
        for (oldest in files) {
            if (size <= maxBytes) break
            size -= oldest.length()
            oldest.delete()
        }
    }

    @Synchronized
    fun clear() {
        directory.deleteRecursively()
    }

    private fun file(key: String): File {
        val name = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(directory, "$name.wav")
    }
}
