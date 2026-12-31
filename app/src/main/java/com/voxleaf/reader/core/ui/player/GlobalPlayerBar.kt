package com.voxleaf.reader.core.ui.player

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.voxleaf.reader.R
import com.voxleaf.reader.core.ui.components.BookSpine
import com.voxleaf.reader.core.ui.components.SkipSecondsIcon
import com.voxleaf.reader.core.ui.components.VoxIcons
import com.voxleaf.reader.core.ui.components.toDisplayTitle
import com.voxleaf.reader.domain.repository.BookRepository
import com.voxleaf.reader.feature.reader.ReaderViewModel.Companion.SKIP_SECONDS
import com.voxleaf.reader.tts.TtsManager
import com.voxleaf.reader.ui.theme.ReaderSerif
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class PlayerBarState(
    val bookId: String,
    val title: String,
    val coverPath: String?,
    val chapterIndex: Int,
    val sentenceIndex: Int,
    val bookProgress: Float,
    val isPlaying: Boolean,
    val isFinished: Boolean = false,
    /** Shown in place of the chapter line while something needs saying. */
    val status: PlayerStatus? = null
)

sealed interface PlayerStatus {
    data object Preparing : PlayerStatus
    data class Failed(val message: String) : PlayerStatus
}

/** How far through the whole book this sentence is, counting every chapter as the same length. */
internal fun bookProgress(chapterIndex: Int, totalChapters: Int, sentenceIndex: Int, totalSentences: Int): Float {
    if (totalChapters <= 0) return 0f
    val withinChapter = if (totalSentences > 0) sentenceIndex.toFloat() / totalSentences else 0f
    return ((chapterIndex + withinChapter) / totalChapters).coerceIn(0f, 1f)
}

@HiltViewModel
class GlobalPlayerViewModel @Inject constructor(
    private val ttsManager: TtsManager,
    bookRepository: BookRepository
) : ViewModel() {
    val state: StateFlow<PlayerBarState?> = combine(ttsManager.state, bookRepository.getBooks()) { tts, books ->
        tts.nowPlaying?.let { playing ->
            PlayerBarState(
                bookId = playing.bookId,
                title = playing.bookTitle,
                coverPath = playing.coverImagePath,
                chapterIndex = playing.chapterIndex,
                sentenceIndex = tts.currentSentenceIndex,
                bookProgress = bookProgress(
                    playing.chapterIndex,
                    books.firstOrNull { it.id == playing.bookId }?.totalChapters ?: 0,
                    tts.currentSentenceIndex,
                    tts.totalSentences
                ),
                isPlaying = tts.isSpeaking || tts.isPreparing,
                isFinished = tts.isFinished,
                status = when {
                    tts.isPreparing -> PlayerStatus.Preparing
                    tts.errorMessage != null -> PlayerStatus.Failed(tts.errorMessage)
                    else -> null
                }
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun playPause() = ttsManager.togglePlayback()

    fun skipSeconds(delta: Int) = ttsManager.skipSeconds(delta)
}

/** Playback outside the reader: the same strip as the reader's own player, with fewer controls. */
@Composable
fun GlobalPlayerBar(
    onNavigateToReader: (bookId: String, chapterIndex: Int, sentenceIndex: Int) -> Unit,
    viewModel: GlobalPlayerViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    GlobalPlayerBarContent(
        state = state ?: return,
        onOpen = { onNavigateToReader(it.bookId, it.chapterIndex, it.sentenceIndex) },
        onPlayPause = viewModel::playPause,
        onSkipSeconds = viewModel::skipSeconds,
        modifier = modifier
    )
}

@Composable
internal fun GlobalPlayerBarContent(
    state: PlayerBarState,
    onOpen: (PlayerBarState) -> Unit,
    onPlayPause: () -> Unit,
    onSkipSeconds: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    PlayerSurface(progress = state.bookProgress, modifier = modifier.testTag("global_player_bar")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
        ) {
            PlayerBookLine(
                bookId = state.bookId,
                title = state.title,
                coverPath = state.coverPath,
                line = state.status.label()
                    ?: stringResource(R.string.player_place, state.chapterIndex + 1, (state.bookProgress * 100).toInt()),
                modifier = Modifier.weight(1f).clickable(role = Role.Button) { onOpen(state) }
            )
            IconButton(onClick = { onSkipSeconds(-SKIP_SECONDS) }) {
                SkipSecondsIcon(
                    forward = false,
                    seconds = SKIP_SECONDS,
                    description = stringResource(R.string.player_back_seconds, SKIP_SECONDS)
                )
            }
            PlayButton(
                isPlaying = state.isPlaying,
                description = stringResource(if (state.isPlaying) R.string.pb_pause else R.string.pb_play),
                onClick = onPlayPause,
                modifier = Modifier.testTag("global_player_play_pause")
            )
            IconButton(onClick = { onSkipSeconds(SKIP_SECONDS) }, enabled = !state.isFinished) {
                SkipSecondsIcon(
                    forward = true,
                    seconds = SKIP_SECONDS,
                    description = stringResource(R.string.player_forward_seconds, SKIP_SECONDS)
                )
            }
        }
    }
}

@Composable
private fun PlayerStatus?.label(): String? = when (this) {
    null -> null
    PlayerStatus.Preparing -> stringResource(R.string.reader_preparing_playback)
    is PlayerStatus.Failed -> message
}

/** The player's panel: a hairline, a thin line for place in the book, then the controls. */
@Composable
internal fun PlayerSurface(progress: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier = modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.outlineVariant)) {
            Box(
                Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content)
    }
}

/** Small cover, book title in the book face, and one line beneath it. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun PlayerBookLine(
    bookId: String,
    title: String,
    coverPath: String?,
    line: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
    ) {
        BookSpine(
            title = title,
            bookId = bookId,
            coverPath = coverPath,
            cornerRadius = 3,
            modifier = Modifier.size(width = 30.dp, height = 42.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title.toDisplayTitle(),
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = ReaderSerif,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing()
    }
}

@Composable
internal fun PlayButton(
    isPlaying: Boolean,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Icon(
            if (isPlaying) VoxIcons.Pause else VoxIcons.Play,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(22.dp)
        )
    }
}
