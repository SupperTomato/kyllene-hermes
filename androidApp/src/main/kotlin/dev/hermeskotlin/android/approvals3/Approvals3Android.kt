package dev.hermeskotlin.android.approvals3

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import androidx.biometric.BiometricManager.Authenticators
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import dev.hermeskotlin.android.HermesApplication
import dev.hermeskotlin.android.notify.ChatNotifications
import dev.hermeskotlin.core.approvals3.AgentCallLogEntry
import dev.hermeskotlin.core.approvals3.AgentCallsLog
import dev.hermeskotlin.core.approvals3.EmergencyStop
import dev.hermeskotlin.core.approvals3.EmergencyStopLocal
import dev.hermeskotlin.core.phone.PhoneToolsBridge
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.approvals3.Approvals3CallBack
import dev.hermeskotlin.ui.approvals3.Approvals3CallBacks
import dev.hermeskotlin.ui.approvals3.Approvals3Confirmer
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.koin.android.ext.koin.androidApplication
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.dsl.bind
import org.koin.dsl.module

/** Approvals and calls, round 3, on Android: the fingerprint check, the emergency stop's phone part, notices, calls. */
val approvals3AndroidModule = module {
    single { Approvals3AndroidConfirmer(androidApplication()) } bind Approvals3Confirmer::class
    single { Approvals3PhoneStop(get()) } bind EmergencyStopLocal::class
    single { Approvals3Notices(androidContext(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { Approvals3Actions(androidContext(), get(), get(), get(), get(), get(), get()) }
    single { Approvals3AndroidCallBack(androidContext()) } bind Approvals3CallBack::class
}

/** Puts this area's Android parts in place; once, at start-up, after the notifiers ([startNotifications3]). */
fun startApprovals3(koin: Koin) {
    val stop = koin.get<EmergencyStop>()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    scope.launch {
        stop.load()
        koin.get<AgentCallsLog>().load()
    }
    koin.get<Approvals3AndroidConfirmer>().start()
    val notices = koin.get<Approvals3Notices>()
    notices.start()
    koin.get<ChatNotifications>().approvals3 = notices
    lockOnScreenOff(koin.get<Application>(), koin.get())
}

/** Settings › Approvals and calls › Lock on screen off: the app lock covers the app as soon as the screen goes off. */
private fun lockOnScreenOff(app: Application, settings: SettingsStore) {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val prefs = settings.settings.value ?: return
            if (prefs.appLock && prefs.approvals3Phone.lockOnScreenOff) (app as? HermesApplication)?.appLock?.lockNow()
        }
    }
    // A system broadcast: no permission and nothing other apps can send.
    ContextCompat.registerReceiver(app, receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
}

/**
 * The fingerprint, face or screen lock before an Allow in the app: BiometricPrompt over the activity in front. With no
 * screen lock on the phone there's nothing to check with, so it goes through, as the app lock does; with no activity in
 * front (nothing to show the prompt over) it doesn't.
 */
class Approvals3AndroidConfirmer(private val app: Application) : Approvals3Confirmer {
    private var front: WeakReference<FragmentActivity>? = null

    fun start() {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity is FragmentActivity) front = WeakReference(activity)
            }
            override fun onActivityPaused(activity: Activity) {
                if (front?.get() === activity) front = null
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    override suspend fun confirm(title: String, detail: String): Boolean = withContext(Dispatchers.Main) {
        val activity = front?.get() ?: return@withContext false
        approvals3Authenticate(activity, title, detail)
    }
}

/** Asks [activity]'s user for a strong biometric or the screen lock; true once they pass. */
internal suspend fun approvals3Authenticate(activity: FragmentActivity, title: String, detail: String): Boolean {
    val keyguard = activity.getSystemService(KeyguardManager::class.java)
    if (keyguard?.isDeviceSecure != true) return true
    return suspendCancellableCoroutine { done ->
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (done.isActive) done.resume(true)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (done.isActive) done.resume(false)
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(detail)
            .setAllowedAuthenticators(APPROVALS3_AUTHENTICATORS)
            .build()
        runCatching { prompt.authenticate(info) }.onFailure { if (done.isActive) done.resume(false) }
        done.invokeOnCancellation { runCatching { prompt.cancelAuthentication() } }
    }
}

/** A strong biometric or the screen lock; Android 9 and 10 only pair the screen lock with weak ones (as AppLockGate). */
internal val APPROVALS3_AUTHENTICATORS = if (Build.VERSION.SDK_INT >= 30) {
    Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL
} else {
    Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL
}

/** The emergency stop's part on Android besides the phone tools (Approvals3CoreModule): the agent's call ringing. */
class Approvals3PhoneStop(private val notifications: ChatNotifications) : EmergencyStopLocal {
    override suspend fun stopAll(): Int {
        var stopped = 0
        withContext(Dispatchers.Main) {
            for ((id, call) in notifications.ringing.value) {
                if (call.agent != null) {
                    notifications.decline(id)
                    stopped++
                }
            }
        }
        return stopped
    }
}

/** A missed call's Call back: Kyllene in front, where the chat opens on a voice call (App.kt's Approvals3CallBacks). */
class Approvals3AndroidCallBack(private val context: Context) : Approvals3CallBack {
    override fun callBack(entry: AgentCallLogEntry) {
        val chat = entry.chatId ?: return
        Approvals3CallBacks.ask(chat, entry.caller, entry.profile, entry.gateway)
        // The chat opens as a notification's tap opens it; the chat screen then starts the call (ChatScreen).
        context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            ?.putExtra(ChatNotifications.EXTRA_OPEN_SESSION, chat)
            ?.putExtra(ChatNotifications.EXTRA_OPEN_TITLE, entry.caller)
            ?.apply { entry.profile?.let { putExtra(ChatNotifications.EXTRA_OPEN_PROFILE, it) } }
            ?.let { runCatching { context.startActivity(it) } }
    }
}
