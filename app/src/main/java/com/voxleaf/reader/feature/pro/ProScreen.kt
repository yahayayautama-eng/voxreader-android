package com.voxleaf.reader.feature.pro

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxleaf.reader.R
import com.voxleaf.reader.billing.ProStore
import com.voxleaf.reader.billing.rememberProPurchase
import com.voxleaf.reader.core.ui.components.Button
import com.voxleaf.reader.tts.TtsManager
import com.voxleaf.reader.ui.theme.ReaderSerif
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@HiltViewModel
class ProViewModel @Inject constructor(val proStore: ProStore, ttsManager: TtsManager) : ViewModel() {
    val voices = ttsManager.state
}

@Composable
fun ProScreen(viewModel: ProViewModel = hiltViewModel()) {
    val store = viewModel.proStore
    val isPro by store.isPro.collectAsStateWithLifecycle(initialValue = false)
    val price by store.price.collectAsStateWithLifecycle()
    val state by viewModel.voices.collectAsStateWithLifecycle()
    val purchase = rememberProPurchase(store)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(Unit) { store.refresh() }
    ProScreenContent(
        isPro = isPro,
        price = price,
        freeVoices = state.availableVoices.count { !it.requiresPro },
        allVoices = state.availableVoices.size,
        onBuy = purchase,
        onRestore = {
            scope.launch {
                store.refresh()
                val message = if (store.isPro.first()) R.string.st_pro_restored else R.string.st_pro_not_found
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    )
}

@Composable
internal fun ProScreenContent(
    isPro: Boolean,
    price: String?,
    freeVoices: Int,
    allVoices: Int,
    onBuy: () -> Unit,
    onRestore: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 24.dp)
        ) {
            Text(
                stringResource(R.string.pro_headline),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = ReaderSerif,
                    fontWeight = FontWeight.Normal,
                    fontSize = 27.sp,
                    lineHeight = 33.sp
                ),
                modifier = Modifier.padding(bottom = 20.dp)
            )
            val yes = stringResource(R.string.pro_yes)
            CompareRow("", stringResource(R.string.pro_free), stringResource(R.string.voice_pro), header = true)
            CompareRow(
                stringResource(R.string.pro_row_listening),
                stringResource(R.string.pro_hour_a_day),
                stringResource(R.string.pro_unlimited)
            )
            // Only worth a line when some voices really are held back.
            if (freeVoices < allVoices) {
                CompareRow(
                    stringResource(R.string.pro_row_voices),
                    freeVoices.toString(),
                    stringResource(R.string.pro_all_voices, allVoices)
                )
            }
            CompareRow(stringResource(R.string.pro_row_formats), yes, yes)
            CompareRow(stringResource(R.string.pro_row_bookmarks), yes, yes)
            CompareRow(stringResource(R.string.pro_row_backup), yes, yes)

            if (isPro) {
                Text(
                    stringResource(R.string.st_pro_owned),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(top = 22.dp).testTag("pro_owned")
                )
            } else {
                Button(
                    onClick = onBuy,
                    modifier = Modifier
                        .padding(top = 22.dp)
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("pro_buy")
                ) {
                    Text(
                        price?.let { stringResource(R.string.pro_get_price, it) } ?: stringResource(R.string.pro_get)
                    )
                }
                TextButton(
                    onClick = onRestore,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pro_restore")
                ) { Text(stringResource(R.string.st_pro_restore)) }
                Text(
                    stringResource(R.string.pro_store_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CompareRow(label: String, free: String, pro: String, header: Boolean = false) {
    val plain = MaterialTheme.typography.bodySmall
    val strong = MaterialTheme.typography.titleSmall
    val ink = MaterialTheme.colorScheme.onSurface
    Column {
        if (header) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics(mergeDescendants = true) { }
        ) {
            val cells: List<Triple<String, Float, Color>> = listOf(
                Triple(label, 1.3f, ink),
                Triple(free, 0.9f, if (header) ink else MaterialTheme.colorScheme.onSurfaceVariant),
                Triple(pro, 0.9f, if (header) MaterialTheme.colorScheme.primary else ink)
            )
            cells.forEach { (text, weight, color) ->
                Text(text, style = if (header) strong else plain, color = color, modifier = Modifier.weight(weight))
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
