package com.voxleaf.reader.feature.voiceselection

import androidx.lifecycle.ViewModel
import com.voxleaf.reader.billing.ProStore
import com.voxleaf.reader.tts.EngineId
import com.voxleaf.reader.tts.TtsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

@HiltViewModel
class VoiceSelectionViewModel @Inject constructor(
    private val ttsManager: TtsManager,
    proStore: ProStore
) : ViewModel() {

    /** TtsManager is the single source of truth for voices/engine now — no separate copy to drift. */
    val uiState = ttsManager.state
    val isPro: Flow<Boolean> = proStore.isPro
    val timings = ttsManager.timings

    init {
        ttsManager.refreshVoices()
    }

    fun setEngine(id: EngineId) = ttsManager.setEngine(id)

    fun setVoice(voicePath: String) = ttsManager.setVoice(voicePath)

    fun playSample(voiceId: String, text: String) = ttsManager.previewVoice(voiceId, text)
}
