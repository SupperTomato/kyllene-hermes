package dev.hermeskotlin.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource

@Composable
actual fun rememberMessages4Phone(): Messages4Phone? {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { version++ }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { version++ }
    return remember(version) { AndroidMessages4Phone(context) { ask.launch(it) } }
}

private class AndroidMessages4Phone(private val context: Context, private val ask: (Array<String>) -> Unit) : Messages4Phone {
    override val listenerOn: Boolean = messages4ListenerOn(context)

    override fun openListenerSettings() = messages4OpenListenerSettings(context)

    override fun missing(need: Messages4Need): Boolean = !granted(permission(need))

    override fun request(need: Messages4Need) = ask(arrayOf(permission(need)))

    private fun permission(need: Messages4Need) = when (need) {
        Messages4Need.ReadSms -> Manifest.permission.READ_SMS
        Messages4Need.ReceiveSms -> Manifest.permission.RECEIVE_SMS
        Messages4Need.SendSms -> Manifest.permission.SEND_SMS
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    override suspend fun apps(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val packages = context.packageManager
            packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL)
                .map { it.activityInfo.packageName to it.loadLabel(packages).toString() }
                .filter { (id, _) -> id != context.packageName }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
        }.getOrDefault(emptyList())
    }

    override fun label(app: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(app, 0)).toString()
    }.getOrDefault(app)
}

/** Whether Luna's notification listener has access. */
internal fun messages4ListenerOn(context: Context): Boolean = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

internal fun messages4OpenListenerSettings(context: Context) {
    val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

/*
 * The round-4 tools' needs on the Phone tools page (Tools3Permissions.android.kt and PhoneToolAccess.android.kt call
 * these with one line each): the Texts tool reads texts; the Notifications tool needs notification access; Reveal a code
 * needs one of the two to find a code in.
 */

/** The permissions [tool] still lacks. */
internal fun messages4Missing(context: Context, tool: PhoneTool): Array<String> {
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    return when (tool) {
        PhoneTool.Messages -> if (granted(Manifest.permission.READ_SMS)) emptyArray() else arrayOf(Manifest.permission.READ_SMS)
        else -> emptyArray()
    }
}

internal fun messages4NeedText(tool: PhoneTool): StringResource? = when (tool) {
    PhoneTool.Messages -> Res.string.m4ui_need_sms
    else -> null
}

/** Whether [tool] waits on notification access. */
internal fun messages4NeedsListener(context: Context, tool: PhoneTool): Boolean = when (tool) {
    PhoneTool.Notifications -> !messages4ListenerOn(context)
    PhoneTool.OtpReveal -> !messages4ListenerOn(context) &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED
    else -> false
}

internal fun messages4ListenerText(tool: PhoneTool): StringResource =
    if (tool == PhoneTool.OtpReveal) Res.string.m4ui_need_reveal else Res.string.m4ui_need_listener
