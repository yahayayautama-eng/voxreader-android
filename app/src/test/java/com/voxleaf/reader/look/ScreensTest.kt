package com.voxleaf.reader.look

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import com.voxleaf.reader.core.navigation.Screen
import com.voxleaf.reader.core.ui.BottomTabs
import com.voxleaf.reader.core.ui.BrandBarContent
import com.voxleaf.reader.core.ui.player.GlobalPlayerBarContent
import com.voxleaf.reader.core.ui.player.PlayerBarState
import com.voxleaf.reader.domain.model.tts.TextChunk
import com.voxleaf.reader.domain.repository.Book
import com.voxleaf.reader.domain.repository.Bookmark
import com.voxleaf.reader.domain.repository.Chapter
import com.voxleaf.reader.feature.bookmarks.BookmarkShelf
import com.voxleaf.reader.feature.bookmarks.BookmarksScreenContent
import com.voxleaf.reader.feature.bookmarks.BookmarksUiState
import com.voxleaf.reader.feature.library.LibraryScreenContent
import com.voxleaf.reader.feature.library.LibraryUiState
import com.voxleaf.reader.feature.pro.ProScreenContent
import com.voxleaf.reader.feature.reader.ReaderScreenContent
import com.voxleaf.reader.feature.reader.ReaderUiState
import com.voxleaf.reader.feature.settings.SettingsActions
import com.voxleaf.reader.feature.settings.SettingsScreenContent
import com.voxleaf.reader.feature.settings.SettingsUiState
import com.voxleaf.reader.feature.stats.ListeningTotals
import com.voxleaf.reader.feature.voiceselection.VoiceScreenContent
import com.voxleaf.reader.tts.SherpaTtsEngine
import com.voxleaf.reader.tts.TtsState
import com.voxleaf.reader.tts.TtsTextParser
import com.voxleaf.reader.ui.theme.MyApplicationTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws every main screen, light and dark, on a 360dp phone. Run with -Proborazzi.test.record=true to
 * write the pictures to build/outputs/roborazzi; without it the test only proves each screen composes.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xhdpi")
class ScreensTest {

    private val austen = "“Oh! my dear,” cried his wife, “I cannot bear to hear that mentioned. Pray do not talk of " +
        "that odious man. I do think it is the hardest thing in the world, that your estate should be entailed " +
        "away from your own children; and I am sure, if I had been you, I should have tried long ago to do " +
        "something or other about it.”\n\nJane and Elizabeth attempted to explain to her the nature of an entail. " +
        "They had often attempted it before: but it was a subject on which Mrs. Bennet was beyond the reach of reason."
    private val chapters = List(38) { Chapter(it + 1, "Pride and Prejudice · Part ${it + 1}", austen) }
    private val pride = Book(
        "pride", "Pride and Prejudice", "Jane Austen",
        totalChapters = 38, currentChapterIndex = 7, chapters = chapters
    )
    private val books = listOf(
        pride,
        Book("oliver", "Oliver Twist", "Charles Dickens", totalChapters = 40, currentChapterIndex = 2),
        Book("time", "The Time Machine", "H. G. Wells", totalChapters = 12),
        Book("moby", "Moby-Dick; or, The Whale", "Herman Melville", totalChapters = 135, currentChapterIndex = 88)
    )
    private val sentences = TtsTextParser.sentences(austen)
    private val reading = ReaderUiState(
        isLoading = false, book = pride, currentChapterIndex = 7, currentChapter = chapters[7],
        currentSentenceIndex = 2, isTtsPlaying = true,
        ttsVoice = SherpaTtsEngine.windowsVoiceId(0), availableVoices = SherpaTtsEngine.WINDOWS_VOICES,
        textChunks = sentences.mapIndexed { index, text -> TextChunk("$index", text) }
    )
    private val voices = TtsState(
        selectedVoicePath = SherpaTtsEngine.windowsVoiceId(0), availableVoices = SherpaTtsEngine.WINDOWS_VOICES
    )

    @Test fun libraryList() = both("library", Screen.Library) {
        LibraryScreenContent(
            LibraryUiState.Success(recentBooks = books.take(1), allBooks = books, isGridView = false), onAction = {}
        )
    }

    @Test fun libraryGrid() = both("library-grid", Screen.Library) {
        LibraryScreenContent(LibraryUiState.Success(allBooks = books, isGridView = true), onAction = {})
    }

    @Test fun libraryEmpty() = both("library-empty", Screen.Library, playing = false) {
        LibraryScreenContent(LibraryUiState.Empty, onAction = {})
    }

    @Test fun reader() = both("reader") { ReaderScreenContent(reading, onAction = {}) }

    @Test fun voice() = both("voice", Screen.VoiceSelection) {
        VoiceScreenContent(voices, isPro = false, onSelect = {}, onSample = { _, _ -> })
    }

    @Test fun bookmarks() = both("bookmarks", Screen.Bookmarks) {
        val shelf = BookmarkShelf(
            "pride", "Pride and Prejudice",
            listOf(Bookmark("b", "pride", 7, "Part 8", "“I cannot bear to hear that mentioned.”", timestamp = 0L))
        )
        BookmarksScreenContent(
            BookmarksUiState(allBookmarkShelves = listOf(shelf), bookmarkShelves = listOf(shelf)),
            {}, {}, {}, {}, {}, {}
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h1900dp-xhdpi")
    fun settings() = both("settings", Screen.Settings) {
        SettingsScreenContent(
            SettingsUiState(hasPlan = true, voiceName = "Classic", listening = ListeningTotals(1080, 7500, 4, 33120)),
            SettingsActions()
        )
    }

    @Test fun pro() = both("pro") {
        Box(Modifier.background(MaterialTheme.colorScheme.background)) {
            ProScreenContent(isPro = false, price = null, freeVoices = 3, allVoices = 11, onBuy = {}, onRestore = {})
        }
    }

    /** Large text is where a tight phone layout breaks first. */
    @Test
    @Config(fontScale = 1.5f)
    fun readerLargeText() = both("reader-large-text") { ReaderScreenContent(reading, onAction = {}) }

    private fun both(name: String, tab: Screen? = null, playing: Boolean = true, screen: @Composable () -> Unit) {
        listOf(false, true).forEach { dark ->
            captureRoboImage("build/outputs/roborazzi/$name-${if (dark) "dark" else "light"}.png") {
                MyApplicationTheme(darkTheme = dark) {
                    if (tab == null) screen() else InShell(tab, playing, screen)
                }
            }
        }
    }

    @Composable
    private fun InShell(tab: Screen, playing: Boolean, screen: @Composable () -> Unit) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            BrandBarContent(minutesLeft = 42)
            Box(Modifier.weight(1f)) { screen() }
            if (playing) {
                GlobalPlayerBarContent(
                    PlayerBarState("pride", "Pride and Prejudice", null, 7, 0, 0.19f, isPlaying = true), {}, {}, {}
                )
            }
            BottomTabs(tab::class.qualifiedName) {}
        }
    }
}
