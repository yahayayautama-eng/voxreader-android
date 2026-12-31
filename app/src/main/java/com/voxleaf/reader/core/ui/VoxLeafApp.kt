package com.voxleaf.reader.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxleaf.reader.core.ui.components.VoxIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.voxleaf.reader.R
import com.voxleaf.reader.core.navigation.Screen
import com.voxleaf.reader.core.navigation.VoxLeafNavGraph
import com.voxleaf.reader.core.ui.player.GlobalPlayerBar
import com.voxleaf.reader.tts.TtsManager
import kotlinx.coroutines.flow.StateFlow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoxLeafApp(
    ttsManager: TtsManager,
    incomingDocumentUris: StateFlow<List<String>>? = null,
    onIncomingDocumentsConsumed: () -> Unit = {}
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val currentRoute = currentDestination?.route
    val openedUris by (incomingDocumentUris ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList()) })
        .collectAsState()
    // Pasted text joins the same import path as a document opened from another app.
    var pastedUris by remember { mutableStateOf(emptyList<String>()) }
    val sharedUris = openedUris + pastedUris

    // Not before the opening screen has gone: on its way out it puts the library in place of everything
    // above it, which used to close the import of a file opened from another app before it began.
    val hasOpened = currentRoute != null && !currentRoute.contains(Screen.Splash::class.qualifiedName!!)
    LaunchedEffect(sharedUris, hasOpened) {
        if (sharedUris.isNotEmpty() && hasOpened) {
            navController.navigate(Screen.Import) { launchSingleTop = true }
        }
    }

    val isTopLevelDestination = currentRoute?.contains(Screen.Library::class.qualifiedName!!) == true ||
            currentRoute?.contains(Screen.Bookmarks::class.qualifiedName!!) == true ||
            currentRoute?.contains(Screen.VoiceSelection::class.qualifiedName!!) == true ||
            currentRoute?.contains(Screen.Settings::class.qualifiedName!!) == true

    val isReaderScreen = currentRoute?.contains(Screen.Reader::class.qualifiedName!!) == true

    // The tabs share one slim brand bar and carry their own page titles below it.
    val showTopBar = currentRoute?.contains(Screen.Splash::class.qualifiedName!!) != true &&
            !isReaderScreen &&
            !isTopLevelDestination

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val navigationChrome = navigationChromeFor(maxWidth)
        val showRail = navigationChrome == NavigationChrome.RAIL &&
            currentRoute != null &&
            currentRoute?.contains(Screen.Splash::class.qualifiedName!!) != true &&
            !isReaderScreen

        Row(modifier = Modifier.fillMaxSize()) {
            if (showRail) {
                VoxLeafNavRail(navController = navController, currentRoute = currentRoute)
            }
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                // The reader paints its own page colour up to the edges, so it does its own spacing.
                contentWindowInsets = if (isReaderScreen) WindowInsets(0) else ScaffoldDefaults.contentWindowInsets,
                topBar = {
                    if (isTopLevelDestination) {
                        BrandBar()
                    } else if (showTopBar) {
                        TopAppBar(
                            title = {
                                Text(
                                    text = getTitleForRoute(currentRoute),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            navigationIcon = {
                                IconButton(onClick = { navController.navigateUp() }) {
                                    Icon(
                                        imageVector = VoxIcons.Back,
                                        contentDescription = stringResource(R.string.ui_navigate_up)
                                    )
                                }
                            }
                        )
                    }
                },
                bottomBar = {
                    Column {
                        val showTabs = isTopLevelDestination && navigationChrome == NavigationChrome.BOTTOM_BAR
                        // Hidden on the Reader itself, which already has its own full player bar.
                        if (!isReaderScreen) {
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                GlobalPlayerBar(
                                    onNavigateToReader = { bookId, chapterIndex, sentenceIndex ->
                                        navController.navigate(Screen.Reader(bookId, chapterIndex, sentenceIndex))
                                    },
                                    // Without the tabs under it, the strip itself keeps clear of the phone's own bottom line.
                                    modifier = Modifier.widthIn(max = ShellPlayerMaxWidth).then(
                                        if (showTabs) Modifier
                                        else Modifier.background(MaterialTheme.colorScheme.surfaceContainer).navigationBarsPadding()
                                    )
                                )
                            }
                        }
                        if (showTabs) {
                            VoxLeafBottomBar(navController = navController, currentRoute = currentRoute)
                        }
                    }
                }
            ) { innerPadding ->
                VoxLeafNavGraph(
                    ttsManager = ttsManager,
                    navController = navController,
                    modifier = Modifier.padding(innerPadding),
                    incomingDocumentUris = sharedUris,
                    onIncomingDocumentsConsumed = {
                        pastedUris = emptyList()
                        onIncomingDocumentsConsumed()
                    },
                    onPasteText = { uri -> pastedUris = listOf(uri) }
                )
            }
        }
    }
}

internal fun NavHostController.navigateToTab(screen: Screen) = navigate(screen) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun VoxLeafNavRail(navController: NavHostController, currentRoute: String?) {
    val showLabels = LocalDensity.current.fontScale < 1.8f
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxHeight().testTag("navigation_rail")
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        navTabs().forEach { tab ->
            val selected = routeBelongsToTab(currentRoute, tab.screen)
            val label = stringResource(tab.labelRes)
            NavigationRailItem(
                selected = selected,
                onClick = { navController.navigateToTab(tab.screen) },
                icon = {
                    Icon(
                        tab.icon,
                        contentDescription = if (showLabels) null else label
                    )
                },
                label = if (showLabels) {
                    {
                        Text(
                            label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    null
                },
                alwaysShowLabel = showLabels,
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.outlineVariant,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

private data class NavTab(val screen: Screen, val icon: ImageVector, val labelRes: Int)

private fun navTabs() = listOf(
    NavTab(Screen.Library, VoxIcons.Library, R.string.title_library),
    NavTab(Screen.Bookmarks, VoxIcons.Bookmark, R.string.title_bookmarks),
    NavTab(Screen.VoiceSelection, VoxIcons.Voice, R.string.tab_voice),
    NavTab(Screen.Settings, VoxIcons.Settings, R.string.title_settings),
)

internal fun routeBelongsToTab(currentRoute: String?, screen: Screen): Boolean = when (screen) {
    Screen.Library -> currentRoute?.contains(Screen.Library::class.qualifiedName!!) == true ||
        currentRoute?.contains(Screen.BookDetails::class.qualifiedName!!) == true ||
        currentRoute?.contains(Screen.Import::class.qualifiedName!!) == true ||
        currentRoute?.contains(Screen.Search::class.qualifiedName!!) == true
    Screen.Settings -> currentRoute?.contains(Screen.Settings::class.qualifiedName!!) == true ||
        currentRoute?.contains(Screen.Stats::class.qualifiedName!!) == true ||
        currentRoute?.contains(Screen.About::class.qualifiedName!!) == true ||
        currentRoute?.contains(Screen.Pro::class.qualifiedName!!) == true
    else -> currentRoute?.contains(screen::class.qualifiedName!!) == true
}

/** The app's name on every tab, with today's remaining free listening when there is a limit. */
@Composable
private fun BrandBar(viewModel: ListeningAllowanceViewModel = hiltViewModel()) {
    val minutesLeft by viewModel.minutesLeft.collectAsStateWithLifecycle()
    BrandBarContent(minutesLeft)
}

@Composable
internal fun BrandBarContent(minutesLeft: Int?) {
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp)
        ) {
            Icon(
                VoxIcons.Book,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            minutesLeft?.let {
                Text(
                    stringResource(R.string.time_left_today, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun VoxLeafBottomBar(navController: NavHostController, currentRoute: String?) =
    BottomTabs(currentRoute) { navController.navigateToTab(it) }

@Composable
internal fun BottomTabs(currentRoute: String?, onSelect: (Screen) -> Unit) {
    Column(
        modifier = Modifier
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .testTag("bottom_navigation")
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            navTabs().forEach { tab ->
                val selected = routeBelongsToTab(currentRoute, tab.screen)
                val color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .weight(1f)
                        .selectable(selected = selected, role = Role.Tab) { onSelect(tab.screen) }
                        .padding(horizontal = 2.dp, vertical = 9.dp)
                ) {
                    Icon(tab.icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                    Text(
                        text = stringResource(tab.labelRes),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun getTitleForRoute(route: String?): String {
    if (route == null) return stringResource(R.string.app_name)
    return when {
        route.contains(Screen.Library::class.qualifiedName!!) -> stringResource(R.string.title_library)
        route.contains(Screen.Bookmarks::class.qualifiedName!!) -> stringResource(R.string.title_bookmarks)
        route.contains(Screen.Search::class.qualifiedName!!) -> stringResource(R.string.title_search)
        route.contains(Screen.Settings::class.qualifiedName!!) -> stringResource(R.string.title_settings)
        route.contains(Screen.Stats::class.qualifiedName!!) -> stringResource(R.string.title_stats)
        route.contains(Screen.Import::class.qualifiedName!!) -> stringResource(R.string.title_import)
        route.contains(Screen.BookDetails::class.qualifiedName!!) -> stringResource(R.string.title_book_details)
        route.contains(Screen.Reader::class.qualifiedName!!) -> stringResource(R.string.title_reader)
        route.contains(Screen.VoiceSelection::class.qualifiedName!!) -> stringResource(R.string.tab_voice)
        route.contains(Screen.Pro::class.qualifiedName!!) -> stringResource(R.string.pro_title)
        route.contains(Screen.About::class.qualifiedName!!) -> stringResource(R.string.title_about)
        else -> stringResource(R.string.app_name)
    }
}
