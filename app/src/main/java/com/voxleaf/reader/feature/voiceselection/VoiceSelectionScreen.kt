package com.voxleaf.reader.feature.voiceselection

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxleaf.reader.BuildConfig
import com.voxleaf.reader.R
import com.voxleaf.reader.core.ui.components.ChoiceButton
import com.voxleaf.reader.core.ui.components.OutlinedButton
import com.voxleaf.reader.core.ui.components.PaperCard
import com.voxleaf.reader.tts.EngineId
import com.voxleaf.reader.tts.EngineVoice
import com.voxleaf.reader.tts.TtsState
import com.voxleaf.reader.tts.VoiceTimings
import com.voxleaf.reader.ui.theme.ReaderSerif

@Composable
fun VoiceSelectionScreen(
    onNavigateToPro: () -> Unit = {},
    viewModel: VoiceSelectionViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val timings by viewModel.timings.collectAsStateWithLifecycle()
    // Pro until the store says otherwise, so a paying reader never sees a lock flash past.
    val isPro by viewModel.isPro.collectAsStateWithLifecycle(initialValue = true)
    VoiceScreenContent(
        uiState = uiState,
        isPro = isPro,
        onSelect = { viewModel.setVoice(it.id) },
        onSample = viewModel::playSample,
        onEngine = viewModel::setEngine,
        onNavigateToPro = onNavigateToPro,
        // English only and in test builds only: a phone's own numbers can't be measured anywhere else.
        testNote = if (BuildConfig.DEBUG) timings.describe() else null
    )
}

@Composable
internal fun VoiceScreenContent(
    uiState: TtsState,
    isPro: Boolean,
    onSelect: (EngineVoice) -> Unit,
    onSample: (voiceId: String, text: String) -> Unit,
    onEngine: (EngineId) -> Unit = {},
    onNavigateToPro: () -> Unit = {},
    testNote: String? = null
) {
    var query by rememberSaveable { mutableStateOf("") }
    val online = uiState.engineId == EngineId.EDGE
    val voices = remember(uiState.availableVoices, query, online) {
        uiState.availableVoices.filter {
            !online || query.isBlank() || it.displayName.contains(query, ignoreCase = true) ||
                it.locale.contains(query, ignoreCase = true)
        }
    }
    val current = uiState.availableVoices.firstOrNull { it.id == uiState.selectedVoicePath }
    val sampleLine = stringResource(R.string.voice_quiet_line)

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 24.dp),
            modifier = Modifier.widthIn(max = 720.dp).fillMaxSize()
        ) {
            item(key = "head") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        stringResource(R.string.tab_voice),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (BuildConfig.ONLINE_VOICES) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ChoiceButton(
                                label = stringResource(R.string.vs_offline),
                                selected = !online,
                                onClick = { onEngine(EngineId.OFFLINE) },
                                modifier = Modifier.weight(1f).testTag("engine_chip_offline")
                            )
                            ChoiceButton(
                                label = stringResource(R.string.vs_edge_online),
                                selected = online,
                                onClick = { onEngine(EngineId.EDGE) },
                                modifier = Modifier.weight(1f).testTag("engine_chip_edge")
                            )
                        }
                    }
                    PaperCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            current?.let {
                                Text(
                                    "${it.displayName} · ${it.describe()}",
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                            Text(
                                stringResource(if (online) R.string.voice_online_note else R.string.voice_installed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                sampleLine,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = ReaderSerif,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Normal,
                                    fontSize = 19.sp,
                                    lineHeight = 26.sp
                                )
                            )
                            OutlinedButton(
                                onClick = { onSample(uiState.selectedVoicePath, sampleLine) },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("voice_play_sample")
                            ) { Text(stringResource(R.string.voice_play_sample)) }
                        }
                    }
                    testNote?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (online) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text(stringResource(R.string.vs_search_placeholder)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("voice_search_field")
                        )
                    }
                    uiState.errorMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (uiState.isLoadingVoices) {
                item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else {
                item(key = "gap") { Box(Modifier.padding(top = 10.dp)) }
                items(voices, key = { it.id }) { voice ->
                    VoiceRow(
                        voice = voice,
                        inUse = voice.id == uiState.selectedVoicePath,
                        isPro = isPro,
                        onSelect = onSelect,
                        onLocked = { onNavigateToPro() }
                    )
                }
            }
        }
    }
}

private fun VoiceTimings.describe(): String? {
    val start = firstSoundMs?.let { "%.1f s to the first sound".format(it / 1000f) }
    val speed = speedFactor?.let { "speech made %.1f times as fast as it plays".format(it) }
    val wait = longestWaitMs?.let { "longest wait between sentences %.1f s".format(it / 1000f) }
    return listOfNotNull(start, speed, wait).takeIf { it.isNotEmpty() }?.joinToString(", ", prefix = "Test build: ")
}
