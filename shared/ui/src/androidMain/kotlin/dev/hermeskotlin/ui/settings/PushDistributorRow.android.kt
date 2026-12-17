package dev.hermeskotlin.ui.settings

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** The apps that answer UnifiedPush's register broadcast, Kyllene itself left out. */
@Composable
internal actual fun rememberPushDistributors(): List<PushDistributorChoice> {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            pm.queryBroadcastReceivers(Intent("org.unifiedpush.android.distributor.REGISTER"), 0)
                .mapNotNull { it.activityInfo?.applicationInfo }
                .filter { it.packageName != context.packageName }
                .distinctBy { it.packageName }
                .map { PushDistributorChoice(it.packageName, pm.getApplicationLabel(it).toString()) }
        }.getOrDefault(emptyList())
    }
}
