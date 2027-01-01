package com.voxleaf.reader.feature.library

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxleaf.reader.R
import com.voxleaf.reader.core.ui.LibraryMaxContentWidth
import com.voxleaf.reader.data.repository.TITLE_PARAMETER
import com.voxleaf.reader.core.ui.components.BookSpine
import com.voxleaf.reader.core.ui.components.Button
import com.voxleaf.reader.core.ui.components.EmptyState
import com.voxleaf.reader.core.ui.components.ErrorState
import com.voxleaf.reader.core.ui.components.OutlinedButton
import com.voxleaf.reader.core.ui.components.PaperCard
import com.voxleaf.reader.core.ui.components.ShelfSkeleton
import com.voxleaf.reader.core.ui.components.VoxIcons
import com.voxleaf.reader.core.ui.components.toDisplayTitle
import com.voxleaf.reader.core.ui.libraryColumnCount
import com.voxleaf.reader.domain.repository.Book
import com.voxleaf.reader.ui.theme.ControlShape
import com.voxleaf.reader.ui.theme.ReaderSerif
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun LibraryScreen(
    onNavigateToBook: (String) -> Unit,
    onNavigateToImport: () -> Unit,
    onNavigateToReader: (String) -> Unit = {},
    onNavigateToSearch: () -> Unit = {},
    onPasteText: (uri: String) -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
    sharedScope: SharedTransitionScope? = null,
    animatedScope: AnimatedVisibilityScope? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showPaste by rememberSaveable { mutableStateOf(false) }
    if (showPaste) {
        PasteTextDialog(
            onDismiss = { showPaste = false },
            onAdd = { title, text ->
                showPaste = false
                scope.launch { onPasteText(savePastedText(context, title, text)) }
            }
        )
    }

    LibraryScreenContent(
        uiState = uiState,
        onResume = onNavigateToReader,
        onSearch = onNavigateToSearch,
        onPaste = { showPaste = true },
        sharedScope = sharedScope,
        animatedScope = animatedScope,
        onAction = { action ->
            viewModel.handleAction(action)
            if (action is LibraryUiAction.OnBookClick) {
                onNavigateToBook(action.bookId)
            } else if (action is LibraryUiAction.OnAddBookClick) {
                onNavigateToImport()
            }
        }
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun LibraryScreenContent(
    uiState: LibraryUiState,
    onAction: (LibraryUiAction) -> Unit,
    onResume: (String) -> Unit = {},
    onSearch: () -> Unit = {},
    onPaste: () -> Unit = {},
    sharedScope: SharedTransitionScope? = null,
    animatedScope: AnimatedVisibilityScope? = null
) {
    val successState = uiState as? LibraryUiState.Success
    val isSelectionMode = successState?.isSelectionMode == true
    BackHandler(enabled = isSelectionMode) {
        onAction(LibraryUiAction.OnClearSelection)
    }

    Scaffold(
        modifier = Modifier
            .testTag("library_root")
            .onPreviewKeyEvent { event ->
                if (
                    isSelectionMode &&
                    event.key == Key.Escape &&
                    event.type == KeyEventType.KeyDown
                ) {
                    onAction(LibraryUiAction.OnClearSelection)
                    true
                } else {
                    false
                }
            },
        containerColor = MaterialTheme.colorScheme.background,
        // The app shell around this screen has already cleared the system bars.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (successState?.isSelectionMode == true) {
                SelectionContextBar(successState, onAction)
            }
        }
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            when (uiState) {
                is LibraryUiState.Loading -> ShelfSkeleton(columns = 3)
                is LibraryUiState.Error -> ErrorState(
                    message = uiState.message,
                    onRetry = { onAction(LibraryUiAction.OnRetryClick) }
                )
                is LibraryUiState.Empty -> EmptyState(
                    title = stringResource(R.string.lib_empty_title),
                    message = stringResource(R.string.lib_empty_message),
                    actionLabel = stringResource(R.string.lib_import_document),
                    icon = VoxIcons.Book,
                    onAction = { onAction(LibraryUiAction.OnAddBookClick) }
                ) {
                    OutlinedButton(onClick = onPaste, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.library_paste_text))
                    }
                }
                is LibraryUiState.Success -> LibraryShelf(
                    uiState, onAction, onResume, onSearch, onPaste, sharedScope, animatedScope
                )
            }
        }
    }

    if (successState?.showDeleteConfirmation == true) {
        DeleteSelectionConfirmation(successState, onAction)
    }
    if ((successState?.deleteFailureCount ?: 0) > 0) {
        DeleteFailureDialog(successState!!, onAction)
    }
}

@Composable
private fun SelectionContextBar(
    uiState: LibraryUiState.Success,
    onAction: (LibraryUiAction) -> Unit
) {
    val displayedIds = uiState.allBooks.mapTo(mutableSetOf()) { it.id }
    val allDisplayedSelected = displayedIds.isNotEmpty() &&
        displayedIds.all(uiState.selectedBookIds::contains)
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().testTag("library_selection_bar")
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = LibraryMaxContentWidth)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { onAction(LibraryUiAction.OnClearSelection) },
                    enabled = !uiState.isDeleting
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.library_close))
                }
                Text(
                    text = pluralStringResource(
                        R.plurals.library_selection_count,
                        uiState.selectionCount,
                        uiState.selectionCount
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp).testTag("library_selection_count")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { onAction(LibraryUiAction.OnSelectAll(displayedIds)) },
                    enabled = displayedIds.isNotEmpty() && !uiState.isDeleting
                ) {
                    Text(
                        stringResource(
                            if (allDisplayedSelected) {
                                R.string.library_deselect_all
                            } else {
                                R.string.library_select_all
                            }
                        )
                    )
                }
                TextButton(
                    onClick = { onAction(LibraryUiAction.OnRequestDelete) },
                    enabled = uiState.selectionCount > 0 && !uiState.isDeleting,
                    modifier = Modifier.testTag("library_delete_selected")
                ) {
                    Icon(Icons.Outlined.Delete, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.library_delete))
                }
            }
        }
    }
}

@Composable
private fun DeleteSelectionConfirmation(
    uiState: LibraryUiState.Success,
    onAction: (LibraryUiAction) -> Unit
) {
    val count = uiState.selectionCount
    AlertDialog(
        onDismissRequest = { onAction(LibraryUiAction.OnCancelDelete) },
        title = {
            Text(pluralStringResource(R.plurals.library_delete_title, count, count))
        },
        text = {
            Text(pluralStringResource(R.plurals.library_delete_message, count, count))
        },
        confirmButton = {
            TextButton(
                onClick = { onAction(LibraryUiAction.OnConfirmDelete) },
                enabled = count > 0 && !uiState.isDeleting,
                modifier = Modifier.testTag("library_confirm_delete")
            ) {
                Text(stringResource(R.string.library_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = { onAction(LibraryUiAction.OnCancelDelete) }) {
                Text(stringResource(R.string.library_cancel))
            }
        }
    )
}

@Composable
private fun DeleteFailureDialog(
    uiState: LibraryUiState.Success,
    onAction: (LibraryUiAction) -> Unit
) {
    val count = uiState.deleteFailureCount
    AlertDialog(
        onDismissRequest = { onAction(LibraryUiAction.OnDismissDeleteFailure) },
        title = { Text(stringResource(R.string.library_delete_failure_title)) },
        text = {
            Text(pluralStringResource(R.plurals.library_delete_failure_message, count, count))
        },
        confirmButton = {
            TextButton(onClick = { onAction(LibraryUiAction.OnDismissDeleteFailure) }) {
                Text(stringResource(R.string.library_close))
            }
        }
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun LibraryShelf(
    uiState: LibraryUiState.Success,
    onAction: (LibraryUiAction) -> Unit,
    onResume: (String) -> Unit,
    onSearch: () -> Unit,
    onPaste: () -> Unit,
    sharedScope: SharedTransitionScope?,
    animatedScope: AnimatedVisibilityScope?
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val contentWidth = minOf(maxWidth, LibraryMaxContentWidth)
        // A list is one book to a row on a phone; on a wide window two or three keep rows readable.
        val columns = if (uiState.isGridView) {
            libraryColumnCount(contentWidth)
        } else {
            (contentWidth / LIST_ROW_WIDTH).toInt().coerceIn(1, 3)
        }
        val horizontalPadding = if (contentWidth < 600.dp) 16.dp else 32.dp

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = 18.dp,
                bottom = 24.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(if (uiState.isGridView) 14.dp else 28.dp),
            verticalArrangement = Arrangement.spacedBy(if (uiState.isGridView) 18.dp else 0.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = LibraryMaxContentWidth)
                .fillMaxSize()
                .testTag("library_grid_$columns")
        ) {
            if (!uiState.isSelectionMode) {
                fullWidth(columns) { LibraryHeader(uiState.searchQuery, onAction, onSearch, onPaste) }
                uiState.recentBooks.firstOrNull()?.let { book ->
                    fullWidth(columns) { ContinueReading(book, onAction, onResume) }
                }
                fullWidth(columns) { LibraryControls(uiState, onAction) }
            }

            if (uiState.allBooks.isEmpty()) {
                fullWidth(columns) {
                    EmptyState(
                        message = if (uiState.searchQuery.isNotBlank()) {
                            stringResource(R.string.lib_search_no_match, uiState.searchQuery)
                        } else {
                            stringResource(R.string.library_no_filter_results)
                        },
                        icon = VoxIcons.Search,
                        modifier = Modifier.height(220.dp)
                    )
                }
            } else {
                items(uiState.allBooks, key = { it.id }) { book ->
                    BookItem(
                        book = book,
                        asCover = uiState.isGridView,
                        isSelectionMode = uiState.isSelectionMode,
                        isSelected = book.id in uiState.selectedBookIds,
                        onAction = onAction,
                        sharedScope = sharedScope,
                        animatedScope = animatedScope
                    )
                }
            }
        }
    }
}

private val LIST_ROW_WIDTH = 360.dp

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.fullWidth(
    columns: Int,
    content: @Composable () -> Unit
) = item(span = { GridItemSpan(columns) }) { content() }

@Composable
private fun LibraryHeader(
    searchQuery: String,
    onAction: (LibraryUiAction) -> Unit,
    onSearch: () -> Unit,
    onPaste: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.title_library),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { onAction(LibraryUiAction.OnAddBookClick) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("add_book_fab")
            ) { Text(stringResource(R.string.library_import_book)) }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { onAction(LibraryUiAction.OnSearchQueryChange(it)) },
                placeholder = {
                    Text(
                        stringResource(R.string.library_search_yours),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                trailingIcon = {
                    // The full search looks through genres and descriptions as well as titles.
                    IconButton(onClick = onSearch) {
                        Icon(VoxIcons.Search, stringResource(R.string.title_search), Modifier.size(22.dp))
                    }
                },
                textStyle = MaterialTheme.typography.bodyMedium,
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.weight(1f).testTag("library_search_input")
            )
            OutlinedButton(onClick = onPaste, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.library_paste_text))
            }
        }
    }
}

@Composable
private fun QuietLabel(text: String, modifier: Modifier = Modifier) = Text(
    text = text,
    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = modifier
)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ContinueReading(book: Book, onAction: (LibraryUiAction) -> Unit, onResume: (String) -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 20.dp).widthIn(max = 560.dp)
    ) {
        QuietLabel(stringResource(R.string.library_continue))
        PaperCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onAction(LibraryUiAction.OnBookClick(book.id)) }
                ) {
                    BookSpine(
                        title = book.title,
                        bookId = book.id,
                        coverPath = book.coverImagePath,
                        modifier = Modifier.size(width = 58.dp, height = 82.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                        Text(
                            book.title.toDisplayTitle(),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = ReaderSerif,
                                fontWeight = FontWeight.Normal,
                                lineHeight = 25.sp
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (book.author.isNotBlank()) QuietLine(book.author)
                        QuietLine(
                            stringResource(
                                R.string.library_place,
                                book.currentChapterIndex + 1,
                                book.totalChapters,
                                book.progressLabel()
                            )
                        )
                    }
                }
                val resumeDescription = stringResource(R.string.lib_resume, book.title)
                Button(
                    onClick = { onResume(book.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("library_resume")
                        .semantics { contentDescription = resumeDescription }
                ) { Text(stringResource(R.string.library_resume_button)) }
            }
        }
    }
}

@Composable
private fun QuietLine(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    modifier = modifier
)

@Composable
private fun LibraryControls(uiState: LibraryUiState.Success, onAction: (LibraryUiAction) -> Unit) {
    var sortMenuExpanded by remember { mutableStateOf(false) }
    val selectedSortLabel = stringResource(uiState.selectedSort.labelRes)
    val sortDescription = stringResource(R.string.library_sort_description, selectedSortLabel)
    Column(modifier = Modifier.padding(top = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            QuietLabel(
                stringResource(R.string.library_all_books, uiState.allBooks.size),
                modifier = Modifier.weight(1f)
            )
            Box {
                TextButton(
                    onClick = { sortMenuExpanded = true },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier
                        .testTag("library_sort_button")
                        .semantics { contentDescription = sortDescription }
                ) {
                    Text(selectedSortLabel, style = MaterialTheme.typography.bodySmall)
                    Icon(VoxIcons.Down, contentDescription = null, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false }
                ) {
                    LibrarySort.entries.forEach { sort ->
                        DropdownMenuItem(
                            text = { Text(stringResource(sort.labelRes)) },
                            onClick = {
                                sortMenuExpanded = false
                                onAction(LibraryUiAction.OnSortSelect(sort))
                            }
                        )
                    }
                }
            }
            IconButton(
                onClick = { onAction(LibraryUiAction.OnToggleViewMode) },
                modifier = Modifier.testTag("library_view_mode")
            ) {
                Icon(
                    if (uiState.isGridView) VoxIcons.List else VoxIcons.Grid,
                    contentDescription = stringResource(
                        if (uiState.isGridView) R.string.library_show_list else R.string.library_show_grid
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(uiState.filters, key = { it.name }) { filter ->
                LibraryFilterChip(
                    label = stringResource(filter.labelRes),
                    selected = filter == uiState.selectedFilter && uiState.selectedMetadataCategory == null,
                    testTag = "library_filter_${filter.name.lowercase()}",
                    onClick = { onAction(LibraryUiAction.OnFilterSelect(filter)) }
                )
            }
            items(uiState.metadataCategories, key = { "genre_$it" }) { category ->
                LibraryFilterChip(
                    label = category,
                    selected = category == uiState.selectedMetadataCategory,
                    testTag = "library_filter_genre_${category.lowercase()}",
                    onClick = { onAction(LibraryUiAction.OnMetadataCategorySelect(category)) }
                )
            }
        }
    }
}

@Composable
private fun LibraryFilterChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(48.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .background(
                    if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                    ControlShape
                )
                .border(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ControlShape
                )
                .padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

/** One book, as a row or as a cover. Both carry the same actions and read the same to TalkBack. */
@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalFoundationApi::class)
@Composable
private fun BookItem(
    book: Book,
    asCover: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onAction: (LibraryUiAction) -> Unit,
    sharedScope: SharedTransitionScope?,
    animatedScope: AnimatedVisibilityScope?
) {
    val stateLabel = stringResource(
        if (isSelected) R.string.library_selected else R.string.library_not_selected
    )
    val cardDescription = book.accessibilityDescription()
    val progress = book.libraryProgressFraction()
    val itemModifier = Modifier
        .combinedClickable(
            onClick = {
                onAction(
                    if (isSelectionMode) {
                        LibraryUiAction.OnToggleBookSelection(book.id)
                    } else {
                        LibraryUiAction.OnBookClick(book.id)
                    }
                )
            },
            onLongClick = { onAction(LibraryUiAction.OnSelectBook(book.id)) }
        )
        .testTag("book_card_${book.id}")
        .semantics(mergeDescendants = true) {
            contentDescription = cardDescription
            role = Role.Button
            if (isSelectionMode) {
                selected = isSelected
                stateDescription = stateLabel
            }
            progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
        }
    val selectedBorder = if (isSelected) {
        Modifier.border(3.dp, MaterialTheme.colorScheme.primary, ControlShape)
    } else {
        Modifier
    }
    val cover: @Composable (Modifier) -> Unit = { modifier ->
        BookSpine(
            title = book.title,
            bookId = book.id,
            coverPath = book.coverImagePath,
            cornerRadius = if (asCover) 6 else 4,
            sharedScope = sharedScope,
            animatedScope = animatedScope,
            modifier = modifier.then(selectedBorder)
        )
    }
    val words: @Composable () -> Unit = {
        Text(
            text = book.title.toDisplayTitle(),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (asCover) 2 else 1,
            overflow = TextOverflow.Ellipsis
        )
        if (asCover) {
            if (book.author.isNotBlank()) QuietLine(book.author)
            QuietLine(book.progressLabel())
        } else {
            QuietLine(listOf(book.author, book.progressLabel()).filter(String::isNotBlank).joinToString(" · "))
        }
    }

    if (asCover) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = itemModifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                cover(Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                Spacer(modifier = Modifier.height(4.dp))
                words()
            }
            BookMenu(book, isSelected, onAction, Modifier.align(Alignment.End))
        }
    } else {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = itemModifier.weight(1f).padding(vertical = 12.dp)
                ) {
                    cover(Modifier.size(width = 42.dp, height = 60.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { words() }
                }
                BookMenu(book, isSelected, onAction)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun BookMenu(
    book: Book,
    isSelected: Boolean,
    onAction: (LibraryUiAction) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val description = stringResource(R.string.library_more_options, book.title.toDisplayTitle())
    Box(modifier) {
        IconButton(onClick = { expanded = true }, modifier = Modifier.testTag("book_overflow_${book.id}")) {
            Icon(
                VoxIcons.More,
                contentDescription = description,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = {
                    Text(stringResource(if (isSelected) R.string.library_deselect else R.string.library_select))
                },
                onClick = {
                    expanded = false
                    onAction(
                        if (isSelected) {
                            LibraryUiAction.OnToggleBookSelection(book.id)
                        } else {
                            LibraryUiAction.OnSelectBook(book.id)
                        }
                    )
                }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (book.isFavorite) R.string.library_remove_favorite else R.string.library_add_favorite
                        )
                    )
                },
                onClick = {
                    expanded = false
                    onAction(LibraryUiAction.OnToggleFavorite(book.id))
                }
            )
        }
    }
}

@Composable
private fun PasteTextDialog(onDismiss: () -> Unit, onAdd: (title: String, text: String) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    // Not saveable: a pasted chapter can be larger than the state Android keeps for a paused app.
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_paste_text)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.library_paste_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.library_paste_body)) },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth().testTag("paste_text_field")
                )
            }
        },
        confirmButton = {
            Button(onClick = { onAdd(title, text) }, enabled = text.isNotBlank()) {
                Text(stringResource(R.string.library_paste_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_cancel)) }
        }
    )
}

/**
 * Pasted text goes through the ordinary document import, so it needs a file with a readable name. A title that
 * was typed goes along as it is: the import otherwise calls a text after its first line.
 */
internal suspend fun savePastedText(context: Context, title: String, text: String): String =
    withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "pasted").apply {
            deleteRecursively()
            mkdirs()
        }
        val name = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().take(80).trim('.', ' ')
            .ifEmpty { context.getString(R.string.library_paste_untitled) }
        val file = File(folder, "$name.txt").apply { writeText(text) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            .buildUpon().apply { if (title.isNotBlank()) appendQueryParameter(TITLE_PARAMETER, title.trim()) }.toString()
    }

@Composable
private fun Book.progressLabel(): String =
    if (isUnreadInLibrary()) {
        stringResource(R.string.library_not_started)
    } else {
        stringResource(R.string.library_percent_read, (libraryProgressFraction() * 100).roundToInt())
    }

@Composable
private fun Book.accessibilityDescription(): String =
    listOfNotNull(
        title.toDisplayTitle(),
        author.takeIf { it.isNotBlank() },
        stringResource(com.voxleaf.reader.R.string.library_progress_a11y, (libraryProgressFraction() * 100).roundToInt())
    ).joinToString(", ")
