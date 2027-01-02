package com.voxleaf.reader.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.voxleaf.reader.BuildConfig
import com.voxleaf.reader.R
import com.voxleaf.reader.billing.ProStore
import com.voxleaf.reader.core.ui.components.Button
import com.voxleaf.reader.core.ui.components.ChoiceButton
import com.voxleaf.reader.core.ui.components.OutlinedButton
import com.voxleaf.reader.core.ui.components.PaperCard
import com.voxleaf.reader.core.ui.components.VoxIcons
import com.voxleaf.reader.data.local.datastore.AppSettingsManager
import com.voxleaf.reader.data.repository.BackupResult
import com.voxleaf.reader.data.repository.LibraryBackupManager
import com.voxleaf.reader.data.repository.LibraryStorageSummary
import com.voxleaf.reader.domain.repository.BookRepository
import com.voxleaf.reader.feature.reader.speedLabel
import com.voxleaf.reader.feature.stats.ListeningTotals
import com.voxleaf.reader.feature.stats.formatDuration
import com.voxleaf.reader.feature.stats.listeningTotals
import com.voxleaf.reader.tts.TtsManager
import com.voxleaf.reader.tts.TtsState
import com.voxleaf.reader.ui.theme.ControlShape
import com.voxleaf.reader.ui.theme.ReaderSerif
import com.voxleaf.reader.ui.theme.UiSans
import com.voxleaf.reader.ui.theme.UtilityMono
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: AppSettingsManager,
    private val backupManager: LibraryBackupManager,
    private val ttsManager: TtsManager,
    bookRepository: BookRepository,
    proStore: ProStore
) : ViewModel() {

    val isPro: Flow<Boolean> = proStore.isPro
    val playback: StateFlow<TtsState> = ttsManager.state

    val listening: StateFlow<ListeningTotals> = bookRepository.getListeningDays()
        .map { listeningTotals(it, LocalDate.now()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ListeningTotals())

    fun setSpeechRate(rate: Float) = ttsManager.setSpeechRate(rate)

    fun setSleepTimer(minutes: Int?) = ttsManager.setSleepTimer(minutes)

    val autoPlay: StateFlow<Boolean> = settings.autoPlayFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val highlightSentences: StateFlow<Boolean> = settings.highlightSentencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val appTheme: StateFlow<String> = settings.themeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "SYSTEM")

    val readerFontFamily: StateFlow<String> = settings.readerFontFamilyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "SERIF")

    val readerFontSize: StateFlow<Int> = settings.readerFontSizeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 18)

    val readerLineSpacing: StateFlow<Float> = settings.readerLineSpacingFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1.75f)

    val hideContentInRecents: StateFlow<Boolean> = settings.hideContentInRecentsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _backupMessage = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val backupMessage: StateFlow<String?> = _backupMessage
    private val _storageSummary = kotlinx.coroutines.flow.MutableStateFlow(LibraryStorageSummary(0, 0))
    val storageSummary: StateFlow<LibraryStorageSummary> = _storageSummary

    init { refreshStorage() }

    fun setAutoPlay(enabled: Boolean) = viewModelScope.launch { settings.setAutoPlay(enabled) }

    fun setHighlightSentences(enabled: Boolean) =
        viewModelScope.launch { settings.setHighlightSentences(enabled) }

    fun setAppTheme(theme: String) = viewModelScope.launch { settings.setTheme(theme) }

    fun setReaderFontFamily(family: String) = viewModelScope.launch { settings.setReaderFontFamily(family) }

    fun setReaderFontSize(size: Int) = viewModelScope.launch { settings.setReaderFontSize(size) }

    fun setReaderLineSpacing(spacing: Float) = viewModelScope.launch { settings.setReaderLineSpacing(spacing) }

    fun setHideContentInRecents(enabled: Boolean) = viewModelScope.launch {
        settings.setHideContentInRecents(enabled)
    }

    fun exportBackup(uri: android.net.Uri) = viewModelScope.launch {
        _backupMessage.value = when (val result = backupManager.exportTo(uri)) {
            is BackupResult.Success -> result.message
            is BackupResult.Error -> result.message
        }
    }

    fun restoreBackup(uri: android.net.Uri) = viewModelScope.launch {
        _backupMessage.value = when (val result = backupManager.restoreFrom(uri)) {
            is BackupResult.Success -> result.message
            is BackupResult.Error -> result.message
        }
        refreshStorage()
    }

    private fun refreshStorage() = viewModelScope.launch { _storageSummary.value = backupManager.storageSummary() }
}

@Composable
fun SettingsScreen(
    onNavigateToVoiceSelection: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onNavigateToStats: () -> Unit = {},
    onNavigateToPro: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val autoPlay by viewModel.autoPlay.collectAsStateWithLifecycle()
    val highlightSentences by viewModel.highlightSentences.collectAsStateWithLifecycle()
    val appTheme by viewModel.appTheme.collectAsStateWithLifecycle()
    val readerFontFamily by viewModel.readerFontFamily.collectAsStateWithLifecycle()
    val readerFontSize by viewModel.readerFontSize.collectAsStateWithLifecycle()
    val readerLineSpacing by viewModel.readerLineSpacing.collectAsStateWithLifecycle()
    val hideContentInRecents by viewModel.hideContentInRecents.collectAsStateWithLifecycle()
    val backupMessage by viewModel.backupMessage.collectAsStateWithLifecycle()
    val storageSummary by viewModel.storageSummary.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val listening by viewModel.listening.collectAsStateWithLifecycle()
    val isPro by viewModel.isPro.collectAsStateWithLifecycle(initialValue = true)
    val backupFilename = stringResource(R.string.settings_backup_filename)
    var pendingRestore by remember { mutableStateOf<Uri?>(null) }
    val context = LocalContext.current
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let(viewModel::exportBackup) }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingRestore = uri
    }

    SettingsScreenContent(
        state = SettingsUiState(
            hasPlan = BuildConfig.DAILY_LISTEN_LIMIT_SECONDS > 0,
            isPro = isPro,
            voiceName = playback.availableVoices.firstOrNull { it.id == playback.selectedVoicePath }?.displayName,
            speechRate = playback.speechRate,
            sleepTimerMinutes = playback.sleepTimerMinutes,
            autoPlay = autoPlay,
            highlightSentences = highlightSentences,
            appTheme = appTheme,
            fontFamily = readerFontFamily,
            fontSize = readerFontSize,
            lineSpacing = readerLineSpacing,
            hideContentInRecents = hideContentInRecents,
            listening = listening,
            storage = storageSummary,
            backupMessage = backupMessage
        ),
        actions = SettingsActions(
            onPro = onNavigateToPro,
            onVoice = onNavigateToVoiceSelection,
            onStats = onNavigateToStats,
            onAbout = onNavigateToAbout,
            onFeedback = { sendFeedback(context) },
            onSpeechRate = viewModel::setSpeechRate,
            onSleepTimer = viewModel::setSleepTimer,
            onAutoPlay = { viewModel.setAutoPlay(it) },
            onHighlight = { viewModel.setHighlightSentences(it) },
            onAppTheme = { viewModel.setAppTheme(it) },
            onFontFamily = { viewModel.setReaderFontFamily(it) },
            onFontSize = { viewModel.setReaderFontSize(it) },
            onLineSpacing = { viewModel.setReaderLineSpacing(it) },
            onHideInRecents = { viewModel.setHideContentInRecents(it) },
            onBackUp = { exportLauncher.launch(backupFilename) },
            onRestore = { restoreLauncher.launch(BACKUP_TYPES) }
        )
    )

    pendingRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text(stringResource(R.string.settings_restore_title)) },
            text = { Text(stringResource(R.string.settings_restore_message)) },
            confirmButton = {
                Button(onClick = {
                    pendingRestore = null
                    viewModel.restoreBackup(uri)
                }) { Text(stringResource(R.string.settings_restore_confirm)) }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingRestore = null }) {
                    Text(stringResource(R.string.settings_backup_cancel))
                }
            }
        )
    }
}

internal data class SettingsUiState(
    val hasPlan: Boolean = false,
    val isPro: Boolean = false,
    val voiceName: String? = null,
    val speechRate: Float = 1f,
    val sleepTimerMinutes: Int? = null,
    val autoPlay: Boolean = false,
    val highlightSentences: Boolean = true,
    val appTheme: String = "SYSTEM",
    val fontFamily: String = "SERIF",
    val fontSize: Int = 18,
    val lineSpacing: Float = 1.75f,
    val hideContentInRecents: Boolean = false,
    val listening: ListeningTotals = ListeningTotals(),
    val storage: LibraryStorageSummary = LibraryStorageSummary(0, 0),
    val backupMessage: String? = null
)

internal data class SettingsActions(
    val onPro: () -> Unit = {},
    val onVoice: () -> Unit = {},
    val onStats: () -> Unit = {},
    val onAbout: () -> Unit = {},
    val onFeedback: () -> Unit = {},
    val onSpeechRate: (Float) -> Unit = {},
    val onSleepTimer: (Int?) -> Unit = {},
    val onAutoPlay: (Boolean) -> Unit = {},
    val onHighlight: (Boolean) -> Unit = {},
    val onAppTheme: (String) -> Unit = {},
    val onFontFamily: (String) -> Unit = {},
    val onFontSize: (Int) -> Unit = {},
    val onLineSpacing: (Float) -> Unit = {},
    val onHideInRecents: (Boolean) -> Unit = {},
    val onBackUp: () -> Unit = {},
    val onRestore: () -> Unit = {}
)

@Composable
internal fun SettingsScreenContent(state: SettingsUiState, actions: SettingsActions) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 24.dp)
        ) {
            Text(
                stringResource(R.string.title_settings),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (state.hasPlan) PlanCard(state.isPro, actions.onPro)
            SettingsCard(stringResource(R.string.settings_playback)) {
                Quiet(stringResource(R.string.reader_sleep_timer))
                Picker(
                    current = state.sleepTimerMinutes,
                    choices = listOf(null, 5, 10, 15, 30, 60),
                    label = { it?.let { m -> stringResource(R.string.rd_minutes, m) } ?: stringResource(R.string.settings_off) },
                    onSelect = actions.onSleepTimer,
                    modifier = Modifier.testTag("settings_sleep_timer")
                )
                Quiet(stringResource(R.string.settings_default_speed, speedLabel(state.speechRate)))
                val speedName = stringResource(R.string.player_speed, speedLabel(state.speechRate))
                Slider(
                    value = state.speechRate,
                    onValueChange = { actions.onSpeechRate((it * 20).roundToInt() / 20f) },
                    valueRange = 0.5f..2f,
                    modifier = Modifier.semantics { contentDescription = speedName }
                )
                LinkRow(
                    stringResource(R.string.reader_voice),
                    state.voiceName,
                    actions.onVoice,
                    "settings_voice_item"
                )
                SwitchRow(
                    stringResource(R.string.st_autoplay_title), state.autoPlay, actions.onAutoPlay,
                    "settings_autoplay_switch"
                )
            }
            SettingsCard(stringResource(R.string.st_reading)) {
                Quiet(stringResource(R.string.settings_text_size, state.fontSize))
                val sizeName = stringResource(R.string.settings_text_size, state.fontSize)
                Slider(
                    value = state.fontSize.toFloat(),
                    onValueChange = { actions.onFontSize(it.roundToInt()) },
                    valueRange = 12f..36f,
                    modifier = Modifier.semantics { contentDescription = sizeName }
                )
                Text(
                    stringResource(R.string.settings_quiet_pleasure),
                    fontFamily = when (state.fontFamily) {
                        "SANS_SERIF" -> UiSans
                        "MONOSPACE" -> UtilityMono
                        else -> ReaderSerif
                    },
                    fontSize = state.fontSize.sp,
                    lineHeight = (state.fontSize * state.lineSpacing).sp
                )
                Quiet(stringResource(R.string.reader_font))
                Choices(
                    listOf(
                        "SERIF" to stringResource(R.string.reader_font_book),
                        "SANS_SERIF" to stringResource(R.string.reader_font_clean),
                        "MONOSPACE" to stringResource(R.string.reader_font_mono)
                    ),
                    selected = { it.equals(state.fontFamily, ignoreCase = true) },
                    onSelect = actions.onFontFamily
                )
                Quiet(stringResource(R.string.reader_line_spacing))
                Choices(
                    listOf(
                        1.4f to stringResource(R.string.st_spacing_compact),
                        1.75f to stringResource(R.string.st_spacing_normal),
                        2.1f to stringResource(R.string.st_spacing_relaxed)
                    ),
                    selected = { kotlin.math.abs(it - state.lineSpacing) < 0.05f },
                    onSelect = actions.onLineSpacing
                )
                Quiet(stringResource(R.string.st_app_theme))
                Picker(
                    current = state.appTheme.uppercase(),
                    choices = listOf("LIGHT", "DARK", "SYSTEM"),
                    label = {
                        stringResource(
                            when (it) {
                                "LIGHT" -> R.string.reader_theme_light
                                "DARK" -> R.string.reader_theme_dark
                                else -> R.string.st_system
                            }
                        )
                    },
                    onSelect = actions.onAppTheme,
                    modifier = Modifier.testTag("settings_app_theme")
                )
                SwitchRow(
                    stringResource(R.string.st_highlight_title), state.highlightSentences, actions.onHighlight,
                    "settings_highlight_switch"
                )
                SwitchRow(
                    stringResource(R.string.settings_privacy_recents), state.hideContentInRecents,
                    actions.onHideInRecents, "settings_hide_recents_switch"
                )
            }
            SettingsCard(stringResource(R.string.settings_your_listening)) {
                Text(
                    stringResource(
                        R.string.settings_listening_today,
                        spokenTime(state.listening.today),
                        spokenTime(state.listening.week)
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                Quiet(
                    stringResource(
                        R.string.settings_listening_streak,
                        state.listening.streak,
                        spokenTime(state.listening.allTime)
                    )
                )
                LinkRow(stringResource(R.string.st_stats_title), null, actions.onStats, "settings_stats_item")
            }
            SettingsCard(stringResource(R.string.settings_your_data)) {
                Quiet(stringResource(R.string.settings_your_data_line))
                Quiet(
                    pluralStringResource(
                        R.plurals.settings_storage_summary,
                        state.storage.bookCount,
                        state.storage.bookCount,
                        formatStorageBytes(state.storage.bytes)
                    )
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = actions.onBackUp,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("settings_export_backup")
                    ) { Text(stringResource(R.string.settings_back_up)) }
                    OutlinedButton(
                        onClick = actions.onRestore,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("settings_restore_backup")
                    ) { Text(stringResource(R.string.settings_restore_confirm)) }
                }
                state.backupMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Quiet(
                    stringResource(
                        if (BuildConfig.ONLINE_VOICES) R.string.st_privacy_text_online else R.string.st_privacy_text_offline
                    )
                )
            }
            SettingsCard(stringResource(R.string.title_about)) {
                LinkRow(
                    stringResource(R.string.st_about_app),
                    BuildConfig.VERSION_NAME,
                    actions.onAbout,
                    "settings_about_item"
                )
                LinkRow(stringResource(R.string.st_feedback), null, actions.onFeedback, "settings_feedback_item")
            }
            Quiet(stringResource(R.string.settings_footer))
        }
    }
}

@Composable
private fun PlanCard(isPro: Boolean, onPro: () -> Unit) {
    PaperCard(modifier = Modifier.fillMaxWidth().testTag("settings_pro_item")) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.settings_plan),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                if (!isPro) {
                    Button(onClick = onPro, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.pro_get))
                    }
                }
            }
            Quiet(stringResource(if (isPro) R.string.settings_plan_pro else R.string.settings_plan_free_hour))
        }
    }
}

/**
 * Hands feedback to the user's email app, so the app itself still needs no network permission and
 * nothing leaves the device unless the user sends it. Version and device go in the body because
 * there is no crash reporting to supply them.
 */
private fun sendFeedback(context: Context) {
    val body = "\n\n—\nVox Reader ${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR})\n" +
        "Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}"
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$FEEDBACK_EMAIL"))
        .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.st_feedback_subject))
        .putExtra(Intent.EXTRA_TEXT, body)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, context.getString(R.string.st_feedback_no_app, FEEDBACK_EMAIL), Toast.LENGTH_LONG).show()
    }
}

/** Settings reads as a sentence, so nothing yet is "0m" rather than the stats page's dash. */
private fun spokenTime(seconds: Int): String = if (seconds <= 0) "0m" else formatDuration(seconds)

private const val FEEDBACK_EMAIL = "hello@tendercrafthq.com"

private fun formatStorageBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.1f GB".format(bytes / (1024f * 1024f * 1024f))
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024f * 1024f))
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024f)
    else -> "$bytes B"
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    PaperCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

@Composable
private fun Quiet(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant
)

/** The current choice in a bordered field that opens the rest as a menu. */
@Composable
private fun <T> Picker(
    current: T,
    choices: List<T>,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, ControlShape)
                .clickable(role = Role.DropdownList) { expanded = true }
                .padding(horizontal = 12.dp)
        ) {
            Text(label(current), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Icon(VoxIcons.Down, contentDescription = null, modifier = Modifier.size(22.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(label(choice)) },
                    onClick = {
                        expanded = false
                        onSelect(choice)
                    }
                )
            }
        }
    }
}

@Composable
private fun <T> Choices(choices: List<Pair<T, String>>, selected: (T) -> Boolean, onSelect: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        choices.forEach { (value, label) ->
            ChoiceButton(label, selected(value), { onSelect(value) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun LinkRow(title: String, value: String?, onClick: () -> Unit, testTag: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(testTag)
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        value?.let { Quiet(it) }
        Icon(
            VoxIcons.Next,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, testTag: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            // The whole row is one switch, not a label beside a small target.
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .testTag(testTag)
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                uncheckedThumbColor = MaterialTheme.colorScheme.outline
            )
        )
    }
}

// Older phones and some cloud drives do not know a .json file by its type, and the picker then greys it out.
private val BACKUP_TYPES = arrayOf("application/json", "text/plain", "application/octet-stream")
