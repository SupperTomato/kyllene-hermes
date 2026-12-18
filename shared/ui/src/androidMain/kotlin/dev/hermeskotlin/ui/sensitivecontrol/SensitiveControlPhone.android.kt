package dev.hermeskotlin.ui.sensitivecontrol

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** The Hermes keyboard's and the talk key's services, as Android names them in its lists (androidApp). */
const val SENSITIVE_KEYBOARD_SERVICE = "dev.hermeskotlin.android.sensitivecontrol.SensitiveKeyboardService"
const val SENSITIVE_TALK_KEY_SERVICE = "dev.hermeskotlin.android.sensitivecontrol.SensitiveTalkKeyService"

/** A generation that moves on every return to the screen: the person may have just done a step in Android's pages. */
@Composable
private fun rememberResumes(): Pair<Int, () -> Unit> {
    var generation by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) generation++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return generation to { generation++ }
}

@Composable
actual fun rememberSensitiveControlPhone(): SensitiveControlPhone? {
    val context = LocalContext.current
    val (generation, again) = rememberResumes()
    val termux = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { again() }
    return remember(generation) { AndroidSensitiveControlPhone(context) { termux.launch(SensitiveTermuxContract.PERMISSION) } }
}

@Composable
actual fun rememberSensitiveTermuxRunner(): SensitiveTermuxRunner? {
    val context = LocalContext.current
    val (generation, again) = rememberResumes()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { again() }
    return remember(generation) { AndroidSensitiveTermuxRunner(context) { ask.launch(SensitiveTermuxContract.PERMISSION) } }
}

/** Whether Termux is installed (visible through the manifest's `<queries>`). */
internal fun sensitiveTermuxInstalled(context: Context): Boolean = runCatching {
    context.packageManager.getPackageInfo(SensitiveTermuxContract.PACKAGE, 0)
    true
}.getOrDefault(false)

internal fun sensitiveTermuxAllowed(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, SensitiveTermuxContract.PERMISSION) == PackageManager.PERMISSION_GRANTED

/** The RUN_COMMAND intent for [command]: a new, visible session in Termux's home ([SensitiveTermuxContract]). */
fun sensitiveTermuxIntent(command: SensitiveTermuxCommand): Intent = Intent(SensitiveTermuxContract.ACTION)
    .setClassName(SensitiveTermuxContract.PACKAGE, SensitiveTermuxContract.SERVICE)
    .putExtra(SensitiveTermuxContract.EXTRA_COMMAND_PATH, command.path)
    .putExtra(SensitiveTermuxContract.EXTRA_ARGUMENTS, command.arguments.toTypedArray())
    .putExtra(SensitiveTermuxContract.EXTRA_WORKDIR, SensitiveTermuxContract.HOME)
    .putExtra(SensitiveTermuxContract.EXTRA_BACKGROUND, false)
    .putExtra(SensitiveTermuxContract.EXTRA_SESSION_ACTION, SensitiveTermuxContract.SESSION_ACTION_SWITCH_AND_OPEN)
    .putExtra(SensitiveTermuxContract.EXTRA_COMMAND_LABEL, "Kyllene")

private class AndroidSensitiveTermuxRunner(private val context: Context, private val askPermission: () -> Unit) : SensitiveTermuxRunner {
    override val installed: Boolean = sensitiveTermuxInstalled(context)
    override val allowed: Boolean = sensitiveTermuxAllowed(context)

    override fun ask() = askPermission()

    override fun run(command: SensitiveTermuxCommand): SensitiveTermuxFailure? {
        if (!sensitiveTermuxInstalled(context)) return SensitiveTermuxFailure.Missing
        if (!sensitiveTermuxAllowed(context)) return SensitiveTermuxFailure.NotAllowed
        return try {
            // Termux's RunCommandService goes into the foreground itself; from an app on screen a plain start would do,
            // but Termux's own sample starts it as a foreground service on Android 8 and later.
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(sensitiveTermuxIntent(command)) else context.startService(sensitiveTermuxIntent(command))
            null
        } catch (_: Exception) {
            // A SecurityException (the permission taken back) or Android refusing the start.
            SensitiveTermuxFailure.Refused
        }
    }
}

private class AndroidSensitiveControlPhone(private val context: Context, private val askTermuxPermission: () -> Unit) : SensitiveControlPhone {
    private val imm = context.getSystemService(InputMethodManager::class.java)
    private val keyboardId = ComponentName(context.packageName, SENSITIVE_KEYBOARD_SERVICE)

    override val keyboardListed: Boolean = runCatching {
        imm?.enabledInputMethodList.orEmpty().any { it.component == keyboardId }
    }.getOrDefault(false)

    override val keyboardInUse: Boolean = runCatching {
        val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        ComponentName.unflattenFromString(current.orEmpty()) == keyboardId
    }.getOrDefault(false)

    override val talkKeyOn: Boolean = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').any { it.equals("${context.packageName}/$SENSITIVE_TALK_KEY_SERVICE", ignoreCase = true) }
    }.getOrDefault(false)

    override val termuxInstalled: Boolean = sensitiveTermuxInstalled(context)
    override val termuxAllowed: Boolean = sensitiveTermuxAllowed(context)

    override fun openKeyboardSettings() = open(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))

    override fun pickKeyboard() {
        runCatching { imm?.showInputMethodPicker() }
    }

    override fun openAccessibilitySettings() = open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    override fun askTermux() = askTermuxPermission()

    private fun open(intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}
