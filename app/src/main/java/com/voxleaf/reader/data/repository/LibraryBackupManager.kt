package com.voxleaf.reader.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.voxleaf.reader.R
import com.voxleaf.reader.data.local.AppDatabase
import com.voxleaf.reader.data.local.entity.BookEntity
import com.voxleaf.reader.data.local.entity.BookmarkEntity
import com.voxleaf.reader.data.local.entity.HighlightEntity
import com.voxleaf.reader.data.local.entity.ListeningDayEntity
import com.voxleaf.reader.data.local.entity.ReadingProgressEntity
import com.voxleaf.reader.data.local.entity.SectionEntity
import com.voxleaf.reader.data.local.entity.TextChunkEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface BackupResult {
    data class Success(val message: String) : BackupResult
    data class Error(val message: String) : BackupResult
}

/** A failure whose message is already localized; any other failure gets the generic text. */
private class BackupException(message: String) : Exception(message)

data class LibraryStorageSummary(val bytes: Long, val bookCount: Int)

@Singleton
class LibraryBackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase
) {
    private val json = Json { ignoreUnknownKeys = false; encodeDefaults = true }

    suspend fun storageSummary(): LibraryStorageSummary = withContext(Dispatchers.IO) {
        val bytes = context.filesDir.walkTopDown().filter(File::isFile).sumOf(File::length) +
            context.getDatabasePath(DATABASE_NAME).takeIf(File::isFile)?.length().orZero()
        LibraryStorageSummary(bytes, database.bookDao().getAllBookEntities().size)
    }

    suspend fun exportTo(uri: Uri): BackupResult = withContext(Dispatchers.IO) {
        runCatching {
            val payload = LibraryBackupPayload(
                exportedAt = System.currentTimeMillis(),
                // One book with a nameless chapter must not leave somebody without any backup at all.
                books = database.bookDao().getAllBookEntities().map {
                    it.copy(sourceFilePath = null, coverImagePath = null, title = it.title.take(MAX_TITLE_CHARS).ifBlank { "Untitled" })
                },
                sections = database.bookDao().getAllSectionEntities().map {
                    it.copy(title = it.title.ifBlank { "Chapter ${it.chapterNumber}" })
                },
                chunks = database.bookDao().getAllTextChunkEntities().filter { it.text.isNotBlank() },
                progress = database.bookDao().getAllReadingProgressEntities(),
                bookmarks = database.bookmarkDao().getAllBookmarksNow(),
                highlights = database.highlightDao().getAllHighlightsNow(),
                listeningDays = database.listeningDao().getAllListeningDaysNow()
            )
            validate(payload)
            val stagingRoot = File(context.cacheDir, STAGING_DIRECTORY).apply { mkdirs() }.canonicalFile
            val staging = File(stagingRoot, "export-${System.nanoTime()}.json").canonicalFile
            require(staging.parentFile == stagingRoot)
            try {
                staging.bufferedWriter(Charsets.UTF_8).use { it.write(json.encodeToString(payload)) }
                if (staging.length() > MAX_BACKUP_BYTES) {
                    throw BackupException(context.getString(R.string.backup_error_export_too_large))
                }
                val output = context.contentResolver.openOutputStream(uri, "wt")
                    ?: throw BackupException(context.getString(R.string.backup_error_destination))
                output.buffered().use { destination -> staging.inputStream().buffered().use { it.copyTo(destination) } }
                BackupResult.Success(
                    context.resources.getQuantityString(R.plurals.backup_saved, payload.books.size, payload.books.size)
                )
            } finally {
                staging.delete()
            }
        }.getOrElse {
            BackupResult.Error((it as? BackupException)?.message ?: context.getString(R.string.backup_error_export))
        }
    }

    suspend fun restoreFrom(uri: Uri): BackupResult = withContext(Dispatchers.IO) {
        runCatching {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw BackupException(context.getString(R.string.backup_error_source))
            val bytes = input.buffered().use { stream ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_BACKUP_BYTES) {
                        throw BackupException(context.getString(R.string.backup_error_restore_too_large))
                    }
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }
            val payload = json.decodeFromString<LibraryBackupPayload>(bytes.toString(Charsets.UTF_8))
            validate(payload)
            val normalizedBooks = payload.books.map { book ->
                book.copy(
                    sourceFilePath = null,
                    coverImagePath = null,
                    totalChapters = payload.sections.count { it.bookId == book.id }
                )
            }
            database.withTransaction { merge(payload, normalizedBooks) }
            BackupResult.Success(
                context.resources.getQuantityString(R.plurals.backup_restored, payload.books.size, payload.books.size)
            )
        }.getOrElse {
            BackupResult.Error((it as? BackupException)?.message ?: context.getString(R.string.backup_error_restore))
        }
    }

    /**
     * Adds what the phone doesn't have. A book already here keeps its text, cover and source file, and the
     * later of the two reading places; listening time is never lowered. Restoring used to put the backup in
     * place of all of these, so an old backup threw away everything read since.
     */
    private suspend fun merge(payload: LibraryBackupPayload, books: List<BookEntity>) {
        val present = database.bookDao().getAllBookEntities().mapTo(mutableSetOf()) { it.id }
        val places = database.bookDao().getAllReadingProgressEntities().associateBy { it.bookId }
        val listened = database.listeningDao().getAllListeningDaysNow().associate { (it.date to it.bookId) to it.seconds }
        val sections = payload.sections.filter { it.bookId !in present }
        val sectionIds = sections.mapTo(mutableSetOf()) { it.id }
        database.bookDao().insertBooks(books.filter { it.id !in present })
        database.bookDao().insertSections(sections)
        database.bookDao().insertTextChunks(payload.chunks.filter { it.sectionId in sectionIds })
        database.bookDao().insertReadingProgress(
            payload.progress.filter { saved -> places[saved.bookId].let { it == null || saved.lastUpdatedAt > it.lastUpdatedAt } }
        )
        database.bookmarkDao().insertBookmarks(payload.bookmarks)
        database.highlightDao().insertHighlights(payload.highlights)
        database.listeningDao().insertListeningDays(
            payload.listeningDays.filter { it.seconds > (listened[it.date to it.bookId] ?: 0) }
        )
    }

    internal fun validate(payload: LibraryBackupPayload) {
        require(payload.version == BACKUP_VERSION) { "Unsupported Vox Reader backup version." }
        require(payload.books.size <= MAX_BOOKS) { "Backup contains too many documents." }
        require(payload.sections.size <= MAX_SECTIONS) { "Backup contains too many sections." }
        require(payload.chunks.size <= MAX_CHUNKS) { "Backup contains too many text passages." }
        require(payload.books.map { it.id }.distinct().size == payload.books.size) { "Backup contains duplicate document IDs." }
        require(payload.sections.map { it.id }.distinct().size == payload.sections.size) { "Backup contains duplicate section IDs." }
        require(payload.chunks.map { it.id }.distinct().size == payload.chunks.size) { "Backup contains duplicate passage IDs." }
        val bookIds = payload.books.mapTo(mutableSetOf()) { it.id }
        val sectionIds = payload.sections.mapTo(mutableSetOf()) { it.id }
        require(payload.books.all { it.id.isNotBlank() && it.title.isNotBlank() && it.title.length <= MAX_TITLE_CHARS }) {
            "Backup contains invalid document metadata."
        }
        require(payload.sections.all {
            it.bookId in bookIds && it.chapterNumber > 0 && it.title.isNotBlank() &&
                it.detectionConfidence in 0f..1f
        }) { "Backup contains an invalid section reference." }
        require(payload.chunks.all { it.sectionId in sectionIds && it.sequenceNumber >= 0 && it.text.isNotBlank() }) {
            "Backup contains an invalid text passage."
        }
        require(payload.chunks.sumOf { it.text.length.toLong() } <= MAX_TEXT_CHARS) { "Backup text is too large." }
        require(payload.progress.all { it.bookId in bookIds && it.currentChapterIndex >= 0 && it.currentPosition >= 0 }) {
            "Backup contains invalid reading progress."
        }
        require(payload.bookmarks.all { it.bookId in bookIds && it.chapterIndex >= 0 && it.sentenceIndex >= 0 }) {
            "Backup contains an invalid bookmark."
        }
        require(payload.highlights.all { it.bookId in bookIds && it.chapterIndex >= 0 && it.sentenceIndex >= 0 }) {
            "Backup contains an invalid highlight."
        }
        require(payload.listeningDays.all { it.date.matches(ISO_DATE) && it.seconds >= 0 }) {
            "Backup contains invalid listening history."
        }
    }

    private fun Long?.orZero() = this ?: 0L

    private companion object {
        const val DATABASE_NAME = "voxleaf_db"
        const val STAGING_DIRECTORY = "library-backup-staging"
        const val BACKUP_VERSION = 1
        const val MAX_BACKUP_BYTES = 150L * 1024L * 1024L
        const val MAX_BOOKS = 10_000
        const val MAX_SECTIONS = 500_000
        const val MAX_CHUNKS = 2_000_000
        const val MAX_TITLE_CHARS = 10_000
        const val MAX_TEXT_CHARS = 100_000_000L
        val ISO_DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
    }
}

@Serializable
internal data class LibraryBackupPayload(
    val version: Int = 1,
    val exportedAt: Long,
    val books: List<BookEntity>,
    val sections: List<SectionEntity>,
    val chunks: List<TextChunkEntity>,
    val progress: List<ReadingProgressEntity>,
    val bookmarks: List<BookmarkEntity>,
    val highlights: List<HighlightEntity>,
    val listeningDays: List<ListeningDayEntity>
)
