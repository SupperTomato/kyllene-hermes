package dev.hermeskotlin.ui.chat

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Shown in place of a widget when the phone's Android System WebView is too old to isolate it: an Update WebView
 * button that opens the provider's store listing (or the system's update settings for the built-in provider) and a
 * Retry that checks the provider again without fetching the widget again.
 */
@Composable
internal fun WidgetWebViewRecovery(openUpdate: () -> Boolean, onRetry: () -> Unit) {
    var updateFailed by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(Res.string.portmedia_widget_needs_webview),
            style = Theme[typography][bodySmall],
            color = Theme[colors][text],
        )
        if (updateFailed) {
            Text(
                stringResource(Res.string.portmedia_widget_update_unavailable),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stack = maxWidth < 240.dp * LocalDensity.current.fontScale
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val button = Modifier.heightIn(min = 48.dp)
                Button(
                    stringResource(Res.string.portmedia_widget_update_action),
                    onClick = { updateFailed = !openUpdate() },
                    modifier = if (stack) button.fillMaxWidth() else button.weight(1.4f),
                )
                Button(
                    stringResource(Res.string.chat_retry),
                    onClick = {
                        updateFailed = false
                        onRetry()
                    },
                    modifier = if (stack) button.fillMaxWidth() else button.weight(1f),
                    variant = ButtonVariant.Outline,
                )
            }
        }
    }
}

/** The intents to try, in order, to update the WebView provider [providerPackage]. */
internal fun webViewUpdateIntents(providerPackage: String?): List<Intent> {
    // The Android Open Source Project provider comes with the system image: only a system update changes it.
    if (providerPackage == "com.android.webview") {
        return listOf(Intent("android.settings.SYSTEM_UPDATE_SETTINGS"), Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
    }
    val packageId = Uri.encode(providerPackage ?: "com.google.android.webview")
    return listOf(
        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageId")),
        Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageId")),
    )
}

/** Opens the first of [webViewUpdateIntents] something handles; false when nothing does. */
internal fun openWebViewUpdate(context: Context, providerPackage: String?): Boolean =
    webViewUpdateIntents(providerPackage).any { intent ->
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
