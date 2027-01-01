package com.voxleaf.reader

import com.voxleaf.reader.billing.ProStore
import com.voxleaf.reader.billing.rememberProPurchase
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxleaf.reader.core.ui.PrivacyConsentScreen
import com.voxleaf.reader.core.ui.VoxLeafApp
import com.voxleaf.reader.tts.ListeningTracker
import com.voxleaf.reader.tts.TtsManager
import com.voxleaf.reader.data.local.datastore.AppSettingsManager
import com.voxleaf.reader.feature.library.savePastedText
import com.voxleaf.reader.ui.theme.MyApplicationTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var ttsManager: TtsManager

    @Inject
    lateinit var settingsManager: AppSettingsManager

    @Inject
    lateinit var listeningTracker: ListeningTracker

    @Inject
    lateinit var proStore: ProStore

    private val incomingDocumentUris = MutableStateFlow<List<String>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        receive(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsManager.hideContentInRecentsFlow.collect { hide ->
                    if (hide) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }
            }
        }
        // Reconcile the cached Pro state with the store; harmless when it can't be reached.
        lifecycleScope.launch { proStore.refresh() }
        ttsManager.prepareVoice(load = false)
        enableEdgeToEdge()
        setContent {
            // The stored preference is three-state: an explicit LIGHT/DARK choice, or SYSTEM,
            // which defers to the device setting. Read here rather than inside the app tree so a
            // change recomposes the whole theme, including window chrome.
            val themePreference by settingsManager.themeFlow.collectAsStateWithLifecycle(initialValue = "SYSTEM")
            val useDarkTheme = when (themePreference) {
                "LIGHT" -> false
                "DARK" -> true
                else -> isSystemInDarkTheme()
            }
            // Null until DataStore answers, so the consent screen never flashes for returning users.
            val privacyAccepted: Boolean? by settingsManager.privacyAcceptedFlow
                .collectAsStateWithLifecycle(initialValue = null)
            MyApplicationTheme(darkTheme = useDarkTheme) {
                when {
                    BuildConfig.REQUIRE_PRIVACY_CONSENT && privacyAccepted == null -> Unit
                    BuildConfig.REQUIRE_PRIVACY_CONSENT && privacyAccepted == false -> PrivacyConsentScreen(
                        onAgree = { lifecycleScope.launch { settingsManager.setPrivacyAccepted(true) } },
                        onDecline = ::finish
                    )
                    else -> VoxLeafApp(
                        ttsManager = ttsManager,
                        incomingDocumentUris = incomingDocumentUris,
                        onIncomingDocumentsConsumed = {
                            incomingDocumentUris.value = emptyList()
                            intent.action = null
                        }
                    )
                }
                val limitReached by listeningTracker.limitReached.collectAsStateWithLifecycle()
                if (limitReached) {
                    val price by proStore.price.collectAsStateWithLifecycle()
                    val purchasePro = rememberProPurchase(proStore)
                    AlertDialog(
                        onDismissRequest = listeningTracker::dismissLimit,
                        title = { Text(stringResource(R.string.limit_title)) },
                        text = {
                            Text(stringResource(R.string.limit_body, BuildConfig.DAILY_LISTEN_LIMIT_SECONDS / 60))
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                listeningTracker.dismissLimit()
                                purchasePro()
                            }) {
                                Text(
                                    price?.let { stringResource(R.string.pro_unlock_price, it) }
                                        ?: stringResource(R.string.pro_unlock)
                                )
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = listeningTracker::dismissLimit) {
                                Text(stringResource(R.string.pro_not_now))
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }

    /** Takes in what another app opened with this one or shared to it: documents, or words on their own. */
    private fun receive(intent: Intent) {
        val documents = extractIncomingDocumentUris(intent).map(Uri::toString)
        incomingDocumentUris.value = documents
        if (documents.isNotEmpty()) return
        val shared = extractSharedText(intent) ?: return
        if (shared.text.isEmpty()) {
            Toast.makeText(this, R.string.share_only_link, Toast.LENGTH_LONG).show()
            intent.action = null
            return
        }
        lifecycleScope.launch {
            val title = shared.title.ifEmpty { getString(R.string.share_untitled) }
            incomingDocumentUris.value = listOf(savePastedText(this@MainActivity, title, shared.text))
        }
    }
}

/** Words shared from another app. [text] is empty when all that came was the address of a page. */
internal data class SharedText(val title: String, val text: String)

internal fun extractSharedText(intent: Intent?): SharedText? {
    if (intent?.action != Intent.ACTION_SEND) return null
    val sent = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
    if (sent.isEmpty()) return null
    // A browser puts the page's address after the words that were picked; nobody wants that read aloud.
    val text = sent.replace(TRAILING_ADDRESS, "").trim()
    val title = (intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: intent.getStringExtra(Intent.EXTRA_TITLE)).orEmpty().trim()
    // Some apps send the page's name and address and nothing else, which is not something to read either.
    return SharedText(title, if (text == title && text != sent) "" else text)
}

private val TRAILING_ADDRESS = Regex("(^|\\s)https?://\\S+$")

internal fun extractIncomingDocumentUris(intent: Intent?): List<Uri> {
    if (intent == null) return emptyList()
    val acceptedAction = intent.action in setOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE, Intent.ACTION_VIEW)
    if (!acceptedAction) return emptyList()
    val uris = buildList {
        intent.data?.let(::add)
        intent.clipData?.let { clip ->
            repeat(clip.itemCount) { index -> clip.getItemAt(index).uri?.let(::add) }
        }
        @Suppress("DEPRECATION")
        when (intent.action) {
            Intent.ACTION_SEND -> (intent.getParcelableExtra<android.os.Parcelable>(Intent.EXTRA_STREAM) as? Uri)?.let(::add)
            Intent.ACTION_SEND_MULTIPLE ->
                intent.getParcelableArrayListExtra<android.os.Parcelable>(Intent.EXTRA_STREAM)
                    ?.filterIsInstance<Uri>()
                    ?.let(::addAll)
        }
    }
    return uris.distinctBy(Uri::toString).take(MAX_SHARED_DOCUMENTS)
}

private const val MAX_SHARED_DOCUMENTS = 20
