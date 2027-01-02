package com.voxleaf.reader.feature.reader

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxleaf.reader.BuildConfig
import com.voxleaf.reader.R
import com.voxleaf.reader.core.ui.components.Button
import com.voxleaf.reader.core.ui.components.ChoiceButton
import com.voxleaf.reader.core.ui.components.ErrorState
import com.voxleaf.reader.core.ui.components.LoadingState
import com.voxleaf.reader.core.ui.components.MarkedRow
import com.voxleaf.reader.core.ui.components.OutlinedButton
import com.voxleaf.reader.core.ui.components.SkipSecondsIcon
import com.voxleaf.reader.core.ui.components.VoxIcons
import com.voxleaf.reader.core.ui.components.toDisplayTitle
import com.voxleaf.reader.core.ui.player.PlayButton
import com.voxleaf.reader.core.ui.player.PlayerBookLine
import com.voxleaf.reader.core.ui.player.PlayerSurface
import com.voxleaf.reader.core.ui.player.bookProgress
import com.voxleaf.reader.domain.repository.Chapter
import com.voxleaf.reader.domain.repository.Highlight
import com.voxleaf.reader.feature.reader.ReaderViewModel.Companion.SKIP_SECONDS
import com.voxleaf.reader.feature.voiceselection.VoiceList
import com.voxleaf.reader.tts.EngineId
import com.voxleaf.reader.tts.SherpaTtsEngine
import com.voxleaf.reader.tts.TtsTextParser
import com.voxleaf.reader.ui.theme.BlackPage
import com.voxleaf.reader.ui.theme.ControlShape
import com.voxleaf.reader.ui.theme.HighlightColor
import com.voxleaf.reader.ui.theme.MyApplicationTheme
import com.voxleaf.reader.ui.theme.Night
import com.voxleaf.reader.ui.theme.NightInk
import com.voxleaf.reader.ui.theme.NightSentenceTint
import com.voxleaf.reader.ui.theme.Paper
import com.voxleaf.reader.ui.theme.PaperInk
import com.voxleaf.reader.ui.theme.PaperSentenceTint
import com.voxleaf.reader.ui.theme.ReaderSerif
import com.voxleaf.reader.ui.theme.SepiaInk
import com.voxleaf.reader.ui.theme.SepiaPage
import com.voxleaf.reader.ui.theme.SepiaSentenceTint
import com.voxleaf.reader.ui.theme.UiSans
import com.voxleaf.reader.ui.theme.UtilityMono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

fun fontFamilyForReader(fontFamily: ReaderFontFamily): FontFamily = when (fontFamily) {
    ReaderFontFamily.SERIF -> ReaderSerif
    ReaderFontFamily.SANS_SERIF -> UiSans
    ReaderFontFamily.MONOSPACE -> UtilityMono
}

/** The page behind the words, and whether the controls around it should be the light or dark set. */
internal data class ReaderPage(val background: Color, val ink: Color, val tint: Color, val isDark: Boolean)

internal fun ReaderTheme.page(appIsDark: Boolean): ReaderPage = when (this) {
    ReaderTheme.APP -> (if (appIsDark) ReaderTheme.NIGHT else ReaderTheme.LIGHT).page(appIsDark)
    ReaderTheme.LIGHT, ReaderTheme.IVORY -> ReaderPage(Paper, PaperInk, PaperSentenceTint, isDark = false)
    ReaderTheme.SEPIA -> ReaderPage(SepiaPage, SepiaInk, SepiaSentenceTint, isDark = false)
    ReaderTheme.NIGHT, ReaderTheme.DARK -> ReaderPage(Night, NightInk, NightSentenceTint, isDark = true)
    ReaderTheme.OLED -> ReaderPage(BlackPage, NightInk, NightSentenceTint, isDark = true)
}

@Composable
fun ReaderScreen(
    bookId: String,
    bookmarkChapterIndex: Int? = null,
    bookmarkSentenceIndex: Int? = null,
    listen: Boolean = false,
    onNavigateBack: () -> Unit = {},
    onNavigateToPro: () -> Unit = {},
    viewModel: ReaderViewModel = hiltViewModel()
) {
    LaunchedEffect(bookId, bookmarkChapterIndex, bookmarkSentenceIndex) {
        viewModel.loadBook(bookId, bookmarkChapterIndex, bookmarkSentenceIndex, listen)
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isPro by viewModel.isPro.collectAsStateWithLifecycle(initialValue = true)
    ReaderScreenContent(
        uiState = uiState,
        isPro = isPro,
        onAction = viewModel::handleAction,
        onRetry = { viewModel.loadBook(bookId, bookmarkChapterIndex, bookmarkSentenceIndex) },
        onNavigateBack = onNavigateBack,
        onNavigateToPro = onNavigateToPro
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderScreenContent(
    uiState: ReaderUiState,
    onAction: (ReaderUiAction) -> Unit,
    isPro: Boolean = true,
    onRetry: () -> Unit = {},
    onNavigateBack: () -> Unit = {},
    onNavigateToPro: () -> Unit = {}
) {
    val page = uiState.readerTheme.page(appIsDark = MaterialTheme.colorScheme.background.luminance() < 0.5f)
    // The page can be dark in a light app and the other way round; its controls follow the page.
    MyApplicationTheme(darkTheme = page.isDark) {
        ReaderLayout(uiState, page, isPro, onAction, onRetry, onNavigateBack, onNavigateToPro)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderLayout(
    uiState: ReaderUiState,
    page: ReaderPage,
    isPro: Boolean,
    onAction: (ReaderUiAction) -> Unit,
    onRetry: () -> Unit,
    onNavigateBack: () -> Unit,
    onNavigateToPro: () -> Unit
) {
    var showVoiceSheet by remember { mutableStateOf(false) }
    var showContentsSheet by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    // Chapter and sentence on the page when the bookmark was asked for; null while none is being made.
    var bookmarkPlace by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var followReading by rememberSaveable { mutableStateOf(true) }
    var contentsQuery by rememberSaveable { mutableStateOf("") }
    var bookmarkNote by remember { mutableStateOf("") }
    Scaffold(
        containerColor = page.background,
        contentColor = page.ink,
        topBar = {
            ReaderTopBar(
                title = uiState.book?.title ?: stringResource(R.string.reader_title_fallback),
                page = page,
                followReading = followReading,
                onBack = onNavigateBack,
                onBookmark = { bookmarkPlace = uiState.currentChapterIndex to uiState.currentSentenceIndex },
                onAppearance = { showAppearanceSheet = true },
                onSwitchTheme = {
                    onAction(ReaderUiAction.OnChangeTheme(if (page.isDark) ReaderTheme.LIGHT else ReaderTheme.NIGHT))
                },
                onSearch = { showSearchSheet = true },
                onContents = { showContentsSheet = true },
                onFollowChange = { followReading = it }
            )
        },
        bottomBar = {
            ReaderPlayer(
                uiState = uiState,
                onAction = onAction,
                onSleepTimer = { showSleepTimerDialog = true },
                onVoiceSettings = { showVoiceSheet = true }
            )
        }
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            when {
                uiState.isLoading -> LoadingState()
                uiState.errorMessage != null -> ErrorState(message = uiState.errorMessage, onRetry = onRetry)
                uiState.currentChapter != null -> {
                    val scrollState = rememberScrollState()
                    val chapter = uiState.currentChapter
                    LaunchedEffect(uiState.book?.id, uiState.currentChapterIndex) { scrollState.scrollTo(0) }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            // Prose past ~75 characters a line is hard to track back; centre the measure on tablets.
                            .align(Alignment.TopCenter)
                            .widthIn(max = 680.dp)
                            .fillMaxHeight()
                            .verticalScroll(scrollState)
                            .padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 40.dp)
                    ) {
                        Text(
                            text = chapter.title,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = ReaderSerif,
                                fontWeight = FontWeight.Normal,
                                letterSpacing = 1.5.sp,
                                textAlign = TextAlign.Center
                            ),
                            color = page.ink,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp).semantics { heading() }
                        )
                        val sentences = remember(uiState.textChunks) { uiState.textChunks.map { it.text } }
                        FlowingChapterText(
                            sentences = sentences,
                            separators = remember(chapter, sentences) {
                                TtsTextParser.separators(chapter.content, sentences)
                            },
                            currentSentenceIndex = uiState.currentSentenceIndex,
                            fontSizeSp = uiState.fontSizeSp,
                            lineSpacingMultiplier = uiState.lineSpacingMultiplier,
                            fontFamily = fontFamilyForReader(uiState.readerFontFamily),
                            page = page,
                            tintCurrent = uiState.tintSpokenSentence,
                            follow = followReading,
                            isPlaying = uiState.isTtsPlaying,
                            highlights = uiState.chapterHighlights,
                            scrollState = scrollState,
                            onSeekToSentence = { onAction(ReaderUiAction.OnSeekToSentence(it)) },
                            onMarkSentence = { onAction(ReaderUiAction.OnStartMarking(it)) }
                        )
                    }
                }
            }
            uiState.bookmarkAddedMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp)
                        .background(MaterialTheme.colorScheme.tertiaryContainer, ControlShape)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            if (showSearchSheet) {
                ModalBottomSheet(onDismissRequest = { showSearchSheet = false }) {
                    BookSearchSheet(uiState.book?.chapters.orEmpty()) { hit ->
                        onAction(ReaderUiAction.OnJumpTo(hit.chapterIndex, hit.sentenceIndex))
                        showSearchSheet = false
                    }
                }
            }
            // Reader Theme & Formatting Bottom Sheet
            if (showContentsSheet) {
                ModalBottomSheet(onDismissRequest = { showContentsSheet = false }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.72f)
                            .padding(horizontal = 24.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.reader_contents),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                        OutlinedTextField(
                            value = contentsQuery,
                            onValueChange = { contentsQuery = it },
                            label = { Text(stringResource(R.string.reader_contents_search)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("reader_contents_search")
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        val chapters = uiState.book?.chapters.orEmpty().withIndex().filter { indexed ->
                            contentsQuery.isBlank() || indexed.value.title.contains(contentsQuery, ignoreCase = true)
                        }
                        val openAt = chapters.indexOfFirst { it.index == uiState.currentChapterIndex }
                        LazyColumn(
                            state = rememberLazyListState((openAt - 2).coerceAtLeast(0)),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(chapters, key = { it.index }) { (index, chapter) ->
                                MarkedRow(
                                    selected = index == uiState.currentChapterIndex,
                                    onClick = {
                                        onAction(ReaderUiAction.OnChangeChapter(index))
                                        showContentsSheet = false
                                    },
                                    modifier = Modifier.testTag("contents_chapter_$index")
                                ) {
                                    Text(chapter.title, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
            if (showAppearanceSheet) {
                ModalBottomSheet(onDismissRequest = { showAppearanceSheet = false }) {
                    ReaderAppearanceControls(
                        uiState = uiState,
                        onAction = onAction,
                        onDone = { showAppearanceSheet = false }
                    )
                }
            }
            if (showVoiceSheet) {
                ModalBottomSheet(onDismissRequest = { showVoiceSheet = false }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.reader_voice),
                            style = MaterialTheme.typography.titleLarge
                        )
                        // Builds without online voices have only one engine, so there is nothing to choose.
                        if (BuildConfig.ONLINE_VOICES) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    EngineId.OFFLINE to R.string.reader_voice_on_device,
                                    EngineId.EDGE to R.string.reader_voice_online
                                ).forEach { (engine, label) ->
                                    ChoiceButton(
                                        label = stringResource(label),
                                        selected = uiState.ttsEngineId == engine,
                                        onClick = { onAction(ReaderUiAction.OnSetTtsEngine(engine)) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        VoiceList(
                            voices = uiState.availableVoices,
                            selectedId = uiState.ttsVoice,
                            isPro = isPro,
                            onSelect = { onAction(ReaderUiAction.OnSetTtsVoice(it.id)) },
                            onLocked = {
                                showVoiceSheet = false
                                onNavigateToPro()
                            }
                        )
                    }
                }
            }
            // Bookmark Dialog
            bookmarkPlace?.let { (chapterIndex, sentenceIndex) ->
                AlertDialog(
                    onDismissRequest = { bookmarkPlace = null },
                    title = { Text(stringResource(R.string.reader_add_bookmark)) },
                    text = {
                        Column {
                            Text(stringResource(R.string.rd_bookmark_prompt))
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedTextField(
                                value = bookmarkNote,
                                onValueChange = { bookmarkNote = it },
                                label = { Text(stringResource(R.string.rd_note_optional)) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            TextButton(
                                onClick = {
                                    bookmarkPlace = null
                                    // Once the voice has turned the page the sentence is no longer on it to be marked.
                                    val onThisPage = chapterIndex == uiState.currentChapterIndex
                                    onAction(ReaderUiAction.OnStartMarking(if (onThisPage) sentenceIndex else uiState.currentSentenceIndex))
                                },
                                modifier = Modifier.testTag("highlight_current_sentence_button")
                            ) { Text(stringResource(R.string.reader_highlight_instead)) }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                onAction(ReaderUiAction.OnAddBookmark(bookmarkNote, chapterIndex, sentenceIndex))
                                bookmarkNote = ""
                                bookmarkPlace = null
                            }
                        ) {
                            Text(stringResource(R.string.ui_save))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { bookmarkPlace = null }) {
                            Text(stringResource(R.string.library_cancel))
                        }
                    }
                )
            }
            uiState.marking?.let { marked ->
                HighlightSheet(
                    sentence = marked.text,
                    existing = marked.existing,
                    onSave = { colorIndex, note ->
                        onAction(ReaderUiAction.OnSaveHighlight(colorIndex, note))
                    },
                    onRemove = { onAction(ReaderUiAction.OnRemoveHighlight(marked.sentenceIndex)) },
                    onDismiss = { onAction(ReaderUiAction.OnDismissMarking) }
                )
            }
            if (showSleepTimerDialog) {
                AlertDialog(
                    onDismissRequest = { showSleepTimerDialog = false },
                    title = { Text(stringResource(R.string.reader_sleep_timer)) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.rd_sleep_prompt))
                            listOf(5, 10, 15, 30).forEach { minutes ->
                                OutlinedButton(
                                    onClick = {
                                        onAction(ReaderUiAction.OnSleepTimer(minutes))
                                        showSleepTimerDialog = false
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(stringResource(R.string.rd_minutes, minutes)) }
                            }
                            if (uiState.sleepTimerMinutes != null) {
                                TextButton(onClick = {
                                    onAction(ReaderUiAction.OnSleepTimer(null))
                                    showSleepTimerDialog = false
                                }) { Text(stringResource(R.string.rd_timer_off)) }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showSleepTimerDialog = false }) { Text(stringResource(R.string.library_cancel)) } }
                )
            }
        }
    }
}

/**
 * Marker sheet for one passage. Colour first, note second: picking a colour is the whole interaction
 * for most marks, and demanding a note before saving would make the common case the slow one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderAppearanceControls(
    uiState: ReaderUiState,
    onAction: (ReaderUiAction) -> Unit,
    onDone: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(stringResource(R.string.reader_text_appearance), style = MaterialTheme.typography.titleLarge)
        Text(
            text = stringResource(R.string.settings_quiet_pleasure),
            fontFamily = fontFamilyForReader(uiState.readerFontFamily),
            fontSize = uiState.fontSizeSp.sp,
            lineHeight = (uiState.fontSizeSp * uiState.lineSpacingMultiplier).sp
        )
        Text(stringResource(R.string.reader_theme), style = MaterialTheme.typography.titleSmall)
        READER_THEME_CHOICES.chunked(3).forEach { themes ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                themes.forEach { (theme, label) ->
                    ChoiceButton(
                        label = stringResource(label),
                        selected = uiState.readerTheme == theme,
                        onClick = { onAction(ReaderUiAction.OnChangeTheme(theme)) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(3 - themes.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Text(stringResource(R.string.reader_font), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ReaderFontFamily.entries.forEach { family ->
                ChoiceButton(
                    label = stringResource(
                        when (family) {
                            ReaderFontFamily.SERIF -> R.string.reader_font_book
                            ReaderFontFamily.SANS_SERIF -> R.string.reader_font_clean
                            ReaderFontFamily.MONOSPACE -> R.string.reader_font_mono
                        }
                    ),
                    selected = uiState.readerFontFamily == family,
                    onClick = { onAction(ReaderUiAction.OnChangeFontFamily(family)) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(stringResource(R.string.reader_text_size, uiState.fontSizeSp))
            val decreaseTextSize = stringResource(R.string.reader_decrease_text_size)
            val increaseTextSize = stringResource(R.string.reader_increase_text_size)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onAction(ReaderUiAction.OnChangeFontSize(-1)) },
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = decreaseTextSize
                    }
                ) { Text(stringResource(R.string.reader_text_smaller)) }
                OutlinedButton(
                    onClick = { onAction(ReaderUiAction.OnChangeFontSize(1)) },
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = increaseTextSize
                    }
                ) { Text(stringResource(R.string.reader_text_larger)) }
            }
        }
        Text(stringResource(R.string.reader_line_spacing))
        Slider(
            value = uiState.lineSpacingMultiplier,
            onValueChange = { onAction(ReaderUiAction.OnChangeLineSpacing(it)) },
            valueRange = 1.2f..2.2f,
            steps = 4
        )
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.done))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HighlightSheet(
    sentence: String,
    existing: Highlight?,
    onSave: (colorIndex: Int, note: String) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedColor by remember(existing) { mutableStateOf(existing?.colorIndex ?: 0) }
    var note by remember(existing) { mutableStateOf(existing?.note.orEmpty()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = if (existing == null) stringResource(R.string.rd_highlight_passage) else stringResource(R.string.rd_edit_highlight),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = sentence,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = ReaderSerif),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HighlightColor.entries.forEachIndexed { index, color ->
                    val selected = index == selectedColor
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(color.fill.copy(alpha = if (selected) 1f else 0.55f))
                            .border(
                                width = if (selected) 3.dp else 0.dp,
                                color = MaterialTheme.colorScheme.onSurface,
                                shape = CircleShape
                            )
                            .clickable { selectedColor = index }
                            .testTag("highlight_color_$index")
                    ) {
                        if (selected) {
                            Text(
                                text = "✓",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.Black
                            )
                        }
                    }
                }
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(stringResource(R.string.rd_note_optional)) },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (existing != null) {
                    OutlinedButton(
                        onClick = onRemove,
                        modifier = Modifier.weight(1f).testTag("remove_highlight_button")
                    ) { Text(stringResource(R.string.saved_item_remove)) }
                }
                Button(
                    onClick = { onSave(selectedColor, note) },
                    modifier = Modifier.weight(1f).testTag("save_highlight_button")
                ) { Text(stringResource(R.string.ui_save)) }
            }
        }
    }
}

/**
 * Chapter body as continuous prose with the spoken sentence highlighted in place. Rendering one Text
 * per sentence breaks the paragraph into stacked blocks; a single annotated string keeps it reading
 * like a book while the tint tracks [currentSentenceIndex].
 */
@Composable
private fun FlowingChapterText(
    sentences: List<String>,
    separators: List<String>,
    currentSentenceIndex: Int,
    fontSizeSp: Int,
    lineSpacingMultiplier: Float,
    fontFamily: FontFamily,
    page: ReaderPage,
    tintCurrent: Boolean,
    follow: Boolean,
    isPlaying: Boolean,
    highlights: Map<Int, Highlight>,
    scrollState: ScrollState,
    onSeekToSentence: (Int) -> Unit,
    onMarkSentence: (Int) -> Unit
) {
    // Sentence n occupies [starts[n], starts[n+1]) in the joined text; used for both tint and tap mapping.
    val starts = remember(sentences, separators) {
        var cursor = 0
        sentences.mapIndexed { index, sentence ->
            val start = cursor
            cursor += sentence.length + separators[index].length
            start
        }
    }
    val annotated = remember(sentences, separators, currentSentenceIndex, page, tintCurrent, highlights) {
        buildAnnotatedString {
            sentences.forEachIndexed { index, sentence ->
                val background = when {
                    tintCurrent && index == currentSentenceIndex -> page.tint
                    else -> highlights[index]?.let { HighlightColor.at(it.colorIndex).fill.copy(alpha = 0.32f) }
                        ?: Color.Transparent
                }
                withStyle(SpanStyle(color = page.ink, background = background)) { append(sentence) }
                if (index != sentences.lastIndex) append(separators[index])
            }
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var textTop by remember { mutableStateOf(0) }

    // Listening is hands-free, so the page follows the voice. It stays put once the reader has turned
    // following off, and while nothing is playing, so it never fights a deliberate scroll.
    LaunchedEffect(currentSentenceIndex, isPlaying, follow, layout) {
        if (!isPlaying || !follow) return@LaunchedEffect
        val result = layout ?: return@LaunchedEffect
        val start = starts.getOrNull(currentSentenceIndex) ?: return@LaunchedEffect
        val line = result.getLineForOffset(start.coerceAtMost(result.layoutInput.text.length - 1))
        val target = textTop + result.getLineTop(line).toInt() - SPOKEN_LINE_TOP_INSET_PX
        scrollState.animateScrollTo(target.coerceIn(0, scrollState.maxValue))
    }

    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyLarge.copy(
            fontSize = fontSizeSp.sp,
            lineHeight = (fontSizeSp * lineSpacingMultiplier).sp,
            fontFamily = fontFamily
        ),
        onTextLayout = { layout = it },
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { textTop = it.positionInParent().y.toInt() }
            .pointerInput(starts) {
                fun sentenceAt(offset: androidx.compose.ui.geometry.Offset): Int? {
                    val result = layout ?: return null
                    val charIndex = result.getOffsetForPosition(offset)
                    return starts.indexOfLast { it <= charIndex }.takeIf { it >= 0 }
                }
                detectTapGestures(
                    // Tap moves the voice; long-press marks the passage.
                    onTap = { offset -> sentenceAt(offset)?.let(onSeekToSentence) },
                    onLongPress = { offset -> sentenceAt(offset)?.let(onMarkSentence) }
                )
            }
    )
}

/** Keeps the spoken line off the very top edge so the reader can see what came before it. */
private const val SPOKEN_LINE_TOP_INSET_PX = 220

private val READER_THEME_CHOICES = listOf(
    ReaderTheme.APP to R.string.reader_theme_app,
    ReaderTheme.LIGHT to R.string.reader_theme_light,
    ReaderTheme.NIGHT to R.string.reader_theme_dark,
    ReaderTheme.SEPIA to R.string.reader_theme_sepia,
    ReaderTheme.OLED to R.string.reader_theme_black
)

@Composable
private fun ReaderTopBar(
    title: String,
    page: ReaderPage,
    followReading: Boolean,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onAppearance: () -> Unit,
    onSwitchTheme: () -> Unit,
    onSearch: () -> Unit,
    onContents: () -> Unit,
    onFollowChange: (Boolean) -> Unit
) {
    Column(modifier = Modifier.background(page.background).statusBarsPadding()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp)
        ) {
            BarIcon(VoxIcons.Back, R.string.reader_back, onBack)
            Text(
                text = title.toDisplayTitle(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            BarIcon(VoxIcons.Bookmark, R.string.reader_add_bookmark, onBookmark, "reader_bookmark_button")
            BarIcon(VoxIcons.TextSize, R.string.reader_text_appearance, onAppearance, "reader_appearance_button")
            BarIcon(VoxIcons.Theme, R.string.reader_switch_theme, onSwitchTheme, "reader_theme_button")
            BarIcon(VoxIcons.Search, R.string.reader_search_book, onSearch, "reader_search_button")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = onContents)
                    .testTag("reader_contents_button")
            ) {
                Icon(VoxIcons.List, contentDescription = null, tint = page.ink, modifier = Modifier.size(22.dp))
                Text(
                    stringResource(R.string.reader_contents),
                    style = MaterialTheme.typography.bodyMedium,
                    color = page.ink
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .toggleable(value = followReading, role = Role.Switch, onValueChange = onFollowChange)
                    .testTag("reader_follow")
            ) {
                Text(
                    stringResource(R.string.reader_follow),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (followReading) page.ink else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .background(
                            if (followReading) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                            ControlShape
                        )
                        .border(
                            1.dp,
                            if (followReading) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            ControlShape
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun BarIcon(icon: ImageVector, description: Int, onClick: () -> Unit, tag: String = "") {
    IconButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
        Icon(
            icon,
            contentDescription = stringResource(description),
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun BookSearchSheet(chapters: List<Chapter>, onOpen: (BookSearchHit) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    // Null while nothing has been searched for yet, so "no matches" never shows before a search ran.
    val hits by produceState<List<BookSearchHit>?>(null, chapters, query) {
        value = if (query.trim().length < 2) {
            null
        } else {
            delay(200)
            withContext(Dispatchers.Default) { searchBook(chapters, query) }
        }
    }
    Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.86f).padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.reader_search_book)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("reader_search_field")
        )
        Spacer(modifier = Modifier.height(8.dp))
        val found = hits
        if (found != null && found.isEmpty()) {
            Text(
                stringResource(R.string.reader_search_none, query.trim()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(found.orEmpty(), key = { "${it.chapterIndex}:${it.sentenceIndex}" }) { hit ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onOpen(hit) }
                        .padding(vertical = 12.dp)
                ) {
                    Text(
                        stringResource(R.string.reader_search_place, hit.chapterIndex + 1, hit.chapterTitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        hit.sentence,
                        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = ReaderSerif),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

private val READING_SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

internal fun speedLabel(rate: Float): String =
    "%.2f".format(java.util.Locale.ROOT, rate).removeSuffix("0") + "×"

@Composable
internal fun ReaderPlayer(
    uiState: ReaderUiState,
    onAction: (ReaderUiAction) -> Unit,
    onSleepTimer: () -> Unit,
    onVoiceSettings: () -> Unit
) {
    val book = uiState.book ?: return
    val progress = bookProgress(
        uiState.currentChapterIndex, book.chapters.size, uiState.currentSentenceIndex, uiState.textChunks.size
    )
    val isPlaying = uiState.isTtsPlaying || uiState.isTtsPreparing
    PlayerSurface(progress = progress) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .wrapContentWidth()
                // Spread across a tablet, controls that belong together would sit inches apart.
                .widthIn(max = 560.dp)
        ) {
            PlayerBookLine(
                bookId = book.id,
                title = book.title,
                coverPath = book.coverImagePath,
                line = when {
                    uiState.isTtsPreparing -> stringResource(R.string.reader_preparing_playback)
                    uiState.ttsErrorMessage != null -> uiState.ttsErrorMessage
                    else -> stringResource(
                        R.string.player_place, uiState.currentChapterIndex + 1, (progress * 100).toInt()
                    )
                },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)
            ) {
                Text(
                    stringResource(R.string.player_place_saved),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    modifier = Modifier
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(9.dp))
                        .padding(horizontal = 7.dp, vertical = 1.dp)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                val chapter = uiState.currentChapterIndex
                PlayerIcon(VoxIcons.PreviousChapter, R.string.reader_previous_chapter, enabled = chapter > 0) {
                    onAction(ReaderUiAction.OnChangeChapter(chapter - 1))
                }
                SkipButton(forward = false) { onAction(ReaderUiAction.OnSkipBack) }
                PlayerIcon(VoxIcons.Previous, R.string.reader_previous_sentence) {
                    onAction(ReaderUiAction.OnPreviousSentence)
                }
                PlayButton(
                    isPlaying = isPlaying,
                    description = stringResource(
                        if (isPlaying) R.string.reader_pause_speech else R.string.reader_play_speech
                    ),
                    onClick = { onAction(ReaderUiAction.OnPlayPauseTts) },
                    modifier = Modifier.testTag("tts_play_pause_button")
                )
                PlayerIcon(VoxIcons.Next, R.string.reader_next_sentence, enabled = !uiState.isFinished) {
                    onAction(ReaderUiAction.OnNextSentence)
                }
                SkipButton(forward = true, enabled = !uiState.isFinished) { onAction(ReaderUiAction.OnSkipForward) }
                PlayerIcon(
                    VoxIcons.NextChapter,
                    R.string.reader_next_chapter,
                    enabled = chapter < book.chapters.lastIndex
                ) { onAction(ReaderUiAction.OnChangeChapter(chapter + 1)) }
            }
            PlayerExtras(uiState, onAction, onSleepTimer, onVoiceSettings)
        }
    }
}

@Composable
private fun RowScope.PlayerIcon(
    icon: ImageVector,
    description: Int,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.weight(1f)) {
        Icon(icon, contentDescription = stringResource(description), modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun RowScope.SkipButton(forward: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.weight(1f)) {
        SkipSecondsIcon(
            forward = forward,
            seconds = SKIP_SECONDS,
            description = stringResource(
                if (forward) R.string.player_forward_seconds else R.string.player_back_seconds,
                SKIP_SECONDS
            )
        )
    }
}

/** Speed, sleep timer and voice, on the player's bottom line. */
@Composable
private fun PlayerExtras(
    uiState: ReaderUiState,
    onAction: (ReaderUiAction) -> Unit,
    onSleepTimer: () -> Unit,
    onVoiceSettings: () -> Unit
) {
    var speedsOpen by remember { mutableStateOf(false) }
    val speed = speedLabel(uiState.ttsRate)
    val speedDescription = stringResource(R.string.player_speed, speed)
    // Chinese sentences are read by a Chinese voice whatever narrator is chosen, so the label names
    // the voice actually speaking the current sentence.
    val sentence = uiState.textChunks.getOrNull(uiState.currentSentenceIndex)?.text
    val spokenVoice = if (uiState.ttsEngineId == EngineId.OFFLINE && sentence != null) {
        SherpaTtsEngine.spokenVoiceId(sentence, uiState.ttsVoice)
    } else {
        uiState.ttsVoice
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
    ) {
        Box {
            ExtraButton(
                onClick = { speedsOpen = true },
                modifier = Modifier.semantics { contentDescription = speedDescription }
            ) {
                Text(speed, style = MaterialTheme.typography.bodySmall)
                Icon(VoxIcons.Down, contentDescription = null, modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = speedsOpen, onDismissRequest = { speedsOpen = false }) {
                READING_SPEEDS.forEach { rate ->
                    DropdownMenuItem(
                        text = { Text(speedLabel(rate)) },
                        onClick = {
                            speedsOpen = false
                            onAction(ReaderUiAction.OnSetTtsSpeed(rate))
                        }
                    )
                }
            }
        }
        ExtraButton(onClick = onSleepTimer) {
            Icon(VoxIcons.Moon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                uiState.sleepTimerMinutes?.let { stringResource(R.string.player_timer_minutes, it) }
                    ?: stringResource(R.string.reader_sleep_timer),
                style = MaterialTheme.typography.bodySmall
            )
        }
        ExtraButton(onClick = onVoiceSettings, modifier = Modifier.testTag("reader_voice_button")) {
            Icon(
                VoxIcons.Voice,
                contentDescription = stringResource(R.string.reader_voice),
                modifier = Modifier.size(20.dp)
            )
            Text(
                uiState.availableVoices.firstOrNull { it.id == spokenVoice }?.displayName
                    ?: stringResource(R.string.reader_default_voice),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ExtraButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .then(modifier)
    ) { content() }
}
