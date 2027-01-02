package com.voxleaf.reader.billing

import android.app.Activity
import android.content.ContextWrapper
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.voxleaf.reader.R
import kotlinx.coroutines.launch

/** Returns an action that opens Google Play's payment sheet, or says plainly that it can't. */
@Composable
fun rememberProPurchase(store: ProStore): () -> Unit {
    val context = LocalContext.current
    val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>()
        .firstOrNull()
    val scope = rememberCoroutineScope()
    return {
        scope.launch {
            if (activity == null || !store.launchPurchase(activity)) {
                Toast.makeText(context, R.string.pro_unavailable, Toast.LENGTH_LONG).show()
            }
        }
    }
}
