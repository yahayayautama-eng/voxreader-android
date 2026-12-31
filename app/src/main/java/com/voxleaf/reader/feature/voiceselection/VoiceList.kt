package com.voxleaf.reader.feature.voiceselection

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.voxleaf.reader.R
import com.voxleaf.reader.core.ui.components.MarkedRow
import com.voxleaf.reader.tts.EngineVoice

/** "US, female", or the bare locale for languages the app has no short name for. */
@Composable
internal fun EngineVoice.describe(): String {
    val accent = when {
        locale.startsWith("en-US") -> stringResource(R.string.voice_accent_us)
        locale.startsWith("en-GB") -> stringResource(R.string.voice_accent_uk)
        locale.startsWith("zh") -> stringResource(R.string.voice_accent_zh)
        else -> locale
    }
    val kind = when (gender?.lowercase()) {
        "female" -> stringResource(R.string.voice_female)
        "male" -> stringResource(R.string.voice_male)
        else -> return accent
    }
    return stringResource(R.string.voice_description, accent, kind)
}

/** The voices as plain rows: name, what it sounds like, and whether it is in use or part of Pro. */
@Composable
fun VoiceList(
    voices: List<EngineVoice>,
    selectedId: String,
    isPro: Boolean,
    onSelect: (EngineVoice) -> Unit,
    onLocked: (EngineVoice) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier) {
        voices.forEach { voice ->
            VoiceRow(voice, voice.id == selectedId, isPro, onSelect, onLocked)
        }
    }
}

@Composable
internal fun VoiceRow(
    voice: EngineVoice,
    inUse: Boolean,
    isPro: Boolean,
    onSelect: (EngineVoice) -> Unit,
    onLocked: (EngineVoice) -> Unit
) {
    val locked = voice.requiresPro && !isPro
    MarkedRow(
        selected = inUse,
        onClick = { if (locked) onLocked(voice) else onSelect(voice) },
        modifier = Modifier.testTag("voice_card_${voice.id}")
    ) {
        Text(voice.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        Text(
            voice.describe(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        when {
            inUse -> Text(
                stringResource(R.string.voice_in_use),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            locked -> Text(
                stringResource(R.string.voice_pro),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
