package com.voxleaf.reader

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityIntentTest {
    @Test
    fun `send view and send multiple expose only distinct document uris`() {
        val one = Uri.parse("content://documents/one.pdf")
        val two = Uri.parse("content://documents/two.epub")
        val resolver = ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver
        val multiple = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(one, two, one))
            clipData = ClipData.newUri(resolver, "shared", two)
        }

        assertEquals(listOf(one), extractIncomingDocumentUris(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, one)))
        assertEquals(listOf(two), extractIncomingDocumentUris(Intent(Intent.ACTION_VIEW, two)))
        assertEquals(listOf(two, one), extractIncomingDocumentUris(multiple))
    }

    @Test
    fun `non document actions and text without a stream are ignored`() {
        assertTrue(extractIncomingDocumentUris(Intent(Intent.ACTION_MAIN)).isEmpty())
        assertTrue(
            extractIncomingDocumentUris(
                Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "words, which are taken in another way")
            ).isEmpty()
        )
    }

    @Test
    fun `shared words become text to read, without the address a browser adds`() {
        fun share(text: String, subject: String? = null) =
            extractSharedText(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, subject))

        assertEquals(SharedText("", "A line from a message."), share(" A line from a message. "))
        assertEquals(SharedText("Ice", "The river froze."), share("The river froze.\n https://example.org/a#:~:text=The", "Ice"))
        assertEquals(SharedText("", "See https://example.org first."), share("See https://example.org first."))
        assertEquals("", share("https://example.org/page", "A page")!!.text)
        assertEquals("", share("A page https://example.org/page", "A page")!!.text)
        assertEquals("A page", share("A page", "A page")!!.text)
        assertEquals(null, share("  "))
        assertEquals(null, extractSharedText(Intent(Intent.ACTION_VIEW).putExtra(Intent.EXTRA_TEXT, "x")))
    }
}
