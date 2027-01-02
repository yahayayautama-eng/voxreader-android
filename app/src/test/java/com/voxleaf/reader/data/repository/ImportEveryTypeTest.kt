package com.voxleaf.reader.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.voxleaf.reader.data.local.AppDatabase
import com.voxleaf.reader.data.local.entity.BookmarkEntity
import com.voxleaf.reader.data.local.entity.ListeningDayEntity
import com.voxleaf.reader.domain.usecase.ImportState
import com.voxleaf.reader.tts.TtsTextParser
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.fakes.RoboCursor
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** From the file a person picks to the stored book, and on through deleting, backup and restore. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImportEveryTypeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: AppDatabase
    private lateinit var importer: TextBookImporterImpl
    private lateinit var books: RoomBookRepository
    private lateinit var backup: LibraryBackupManager

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        importer = TextBookImporterImpl(context, database, mockk(), mockk())
        books = RoomBookRepository(context, database.bookDao(), database.bookmarkDao(), database.highlightDao(), database.listeningDao())
        backup = LibraryBackupManager(context, database)
    }

    @After
    fun tearDown() = database.close()

    private fun zip(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
    }.toByteArray()

    private val epub = zip(
        "META-INF/container.xml" to "<container><rootfiles><rootfile full-path=\"b.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>",
        "b.opf" to "<package><metadata><dc:title>River</dc:title></metadata><manifest><item id=\"a\" href=\"a.xhtml\"/></manifest><spine><itemref idref=\"a\"/></spine></package>",
        "a.xhtml" to "<html><body><p>It rained. The river rose.</p></body></html>"
    )
    private val docx = zip("word/document.xml" to "<w:document><w:body><w:p><w:r><w:t>It rained. The river rose.</w:t></w:r></w:p></w:body></w:document>")
    private val fb2 = "<?xml version=\"1.0\"?><FictionBook><body><section><p>It rained. The river rose.</p></section></body></FictionBook>".toByteArray()
    private val txt = "It rained. The river rose.".toByteArray()

    private suspend fun import(name: String, bytes: ByteArray, query: String = ""): ImportState {
        val uri = Uri.parse("content://files/${name.hashCode()}-${bytes.size}$query")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { bytes.inputStream() }
        shadowOf(context.contentResolver).setCursor(uri, RoboCursor().apply {
            setColumnNames(listOf(OpenableColumns.DISPLAY_NAME))
            setResults(arrayOf(arrayOf<Any>(name)))
        })
        return importer(uri).last()
    }

    private fun keptFiles() = File(context.filesDir, "imports").listFiles().orEmpty().size

    @Test
    fun `every kind of file ends up as the same two sentences`() = runTest {
        listOf("a.txt" to txt, "a.epub" to epub, "a.docx" to docx, "a.fb2" to fb2).forEach { (name, bytes) ->
            val state = import(name, bytes)
            assertTrue("$name: $state", state is ImportState.Success)
            val book = books.getBookById((state as ImportState.Success).bookId)!!
            assertEquals(name, "It rained. The river rose.", book.chapters.single().content)
        }
    }

    @Test
    fun `a text keeps the title it was given and is otherwise called after its first line`() = runTest {
        suspend fun title(state: ImportState) = books.getBookById((state as ImportState.Success).bookId)!!.title
        assertEquals("What now?", title(import("What now.txt", txt, "?title=What%20now%3F")))
        assertEquals("It rained. The river rose.", title(import("Pasted text.txt", txt)))
    }

    @Test
    fun `a damaged, empty or mislabelled file ends with a message and leaves nothing behind`() = runTest {
        val before = keptFiles()
        val noise = ByteArray(5_000) { (it * 31 % 256).toByte() }
        val names = listOf("a.txt", "a.epub", "a.docx", "a.fb2", "a.fbz", "a.mobi", "a.azw3", "a.pdf")
        names.forEach { name ->
            listOf(ByteArray(0), noise).forEach { bytes ->
                assertTrue("$name, ${bytes.size} bytes", import(name, bytes) is ImportState.Error)
            }
        }
        listOf("a.epub" to epub, "a.docx" to docx).forEach { (name, bytes) ->
            assertTrue("half of $name", import(name, bytes.copyOf(bytes.size / 2)) is ImportState.Error)
        }
        assertTrue(import("a.exe", noise) is ImportState.Error)
        assertEquals(before, keptFiles())
        assertTrue(books.getBooks().first().isEmpty())
    }

    @Test
    fun `a long text without blank lines gets parts and one without full stops can be opened`() = runTest {
        val long = (1..4_000).joinToString("\n") { "Line $it of a file that never leaves a blank line." }
        val book = books.getBookById((import("long.txt", long.toByteArray()) as ImportState.Success).bookId)!!
        assertTrue(book.chapters.size > 20)
        assertEquals(4_000, book.chapters.sumOf { TtsTextParser.sentences(it.content).size })

        val endless = (1..400_000).joinToString(" ") { "word$it" }
        val second = books.getBookById((import("endless.txt", endless.toByteArray()) as ImportState.Success).bookId)!!
        assertEquals(endless.filterNot(Char::isWhitespace).length, second.chapters.sumOf { chapter -> chapter.content.count { !it.isWhitespace() } })
    }

    @Test
    fun `the library list leaves the text out and deleting takes the files along`() = runTest {
        val id = (import("a.txt", txt) as ImportState.Success).bookId
        val cover = File(context.filesDir, "covers").apply { mkdirs() }.resolve("$id.png").apply { writeText("picture") }
        database.bookDao().insertBook(database.bookDao().getAllBookEntities().single().copy(coverImagePath = cover.absolutePath))
        val source = File(database.bookDao().getSourceFilePath(id)!!)
        assertTrue(source.isFile)
        assertTrue(books.getBooks().first().single().chapters.isEmpty())

        books.removeBook(id)
        assertFalse(source.exists())
        assertFalse(cover.exists())
        assertNull(books.getBookById(id))
    }

    @Test
    fun `restoring brings back what is missing and never undoes newer reading`() = runTest {
        val kept = (import("kept.txt", txt) as ImportState.Success).bookId
        val lost = (import("lost.epub", epub) as ImportState.Success).bookId
        books.updateBookProgress(lost, 0, 1)
        database.bookmarkDao().insertBookmarks(listOf(BookmarkEntity("m", lost, 0, 1, "One", "The river rose.", 1L, "note")))
        database.listeningDao().insertListeningDays(listOf(ListeningDayEntity("2026-12-30", kept, 60)))
        // A chapter without a name used to stop the whole backup.
        database.openHelper.writableDatabase.execSQL("UPDATE sections SET title = ' ' WHERE bookId = ?", arrayOf(kept))

        val file = Uri.parse("content://files/backup.json")
        val written = ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStreamSupplier(file) { written }
        assertTrue(backup.exportTo(file) is BackupResult.Success)

        books.removeBook(lost)
        database.bookDao().updateReadingProgress(kept, 0, 1, System.currentTimeMillis() + 60_000)
        database.listeningDao().insertListeningDays(listOf(ListeningDayEntity("2026-12-30", kept, 900)))
        val source = database.bookDao().getSourceFilePath(kept)

        shadowOf(context.contentResolver).registerInputStreamSupplier(file) { written.toByteArray().inputStream() }
        repeat(2) { assertTrue(backup.restoreFrom(file) is BackupResult.Success) }

        assertEquals(1, books.getBookById(lost)!!.currentPosition)
        assertEquals("It rained. The river rose.", books.getBookById(lost)!!.chapters.single().content)
        assertEquals("note", books.getBookmarks().first().single().note)
        assertEquals(1, books.getBookById(kept)!!.currentPosition)
        assertEquals(source, database.bookDao().getSourceFilePath(kept))
        assertEquals(900, database.listeningDao().getAllListeningDaysNow().single().seconds)

        shadowOf(context.contentResolver).registerInputStreamSupplier(file) { "{ broken".byteInputStream() }
        assertTrue(backup.restoreFrom(file) is BackupResult.Error)
        assertEquals(2, books.getBooks().first().size)
    }
}
