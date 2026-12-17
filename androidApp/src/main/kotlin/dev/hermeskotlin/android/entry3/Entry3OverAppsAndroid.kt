package dev.hermeskotlin.android.entry3

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Rational
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.android.notify.ChatNotifications
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.entry3.entry3MiniChat
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.entry3.Entry3MiniChatView
import dev.hermeskotlin.ui.entry3.Entry3OverApps
import dev.hermeskotlin.ui.entry3.Entry3Themed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.core.context.GlobalContext
import kotlin.math.abs

/** The chat menu's Picture in picture, and leaving the app mid-reply (R3-10-6). */
internal class Entry3AndroidOverApps(private val context: Context) : Entry3OverApps {
    override fun openPictureInPicture() {
        if (!allowed(onLeave = false)) return
        runCatching { context.startActivity(Intent(context, Entry3PipActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** From HeraldActivity's onUserLeaveHint: a running reply follows the user out, while that's on. */
    fun leaving() {
        val running = GlobalContext.getOrNull()?.getOrNull<ChatHost>()?.session?.value?.state?.value?.running == true
        if (running && allowed(onLeave = true)) openPictureInPicture()
    }

    companion object {
        /** On, and not under App lock: a chat shown small would go round the lock. */
        fun allowed(onLeave: Boolean): Boolean {
            val prefs = GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value ?: return false
            val own = prefs.entryAutomation3
            return own.pipChat && (!onLeave || own.pipOnLeave) && !prefs.appLock && Build.VERSION.SDK_INT >= 26
        }
    }
}

/**
 * The open chat in picture-in-picture (after Talaria's PipChatActivity, Apache-2.0): a bounded snapshot of its title,
 * last messages and the streaming reply. Read only; tapping it out of picture-in-picture opens the chat in Kyllene.
 * Its own task, so the app's stays where it was.
 */
class Entry3PipActivity : ComponentActivity() {
    private val host: ChatHost by inject()
    private val inPip = mutableStateOf(false)

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Entry3AndroidOverApps.allowed(onLeave = false)) return finish()
        setContent {
            val state by remember { host.session.flatMapLatest { it?.state ?: flowOf(ChatState()) } }.collectAsState(ChatState())
            Entry3Themed {
                Entry3MiniChatView(
                    entry3MiniChat(state, maxLines = if (inPip.value) 4 else 12),
                    Modifier.fillMaxSize(),
                    compact = inPip.value,
                    onOpen = ::openInApp.takeIf { !inPip.value },
                    onClose = ::finish.takeIf { !inPip.value },
                )
            }
        }
        enter()
    }

    private fun enter() {
        if (Build.VERSION.SDK_INT < 26) return
        runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(3, 4)).build()) }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        val was = inPip.value
        inPip.value = isInPictureInPictureMode
        // Tapped to full size: the chat, in the app.
        if (was && !isInPictureInPictureMode && !isFinishing) openInApp()
    }

    override fun onStop() {
        super.onStop()
        // Swiped away in picture-in-picture.
        if (inPip.value) finish()
    }

    private fun openInApp() {
        val id = host.session.value?.state?.value?.storedSessionId
        val intent = Intent(this, HeraldActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        id?.let { intent.putExtra(ChatNotifications.EXTRA_OPEN_SESSION, it) }
        startActivity(intent)
        finish()
    }
}

/**
 * The floating chat over other apps (R3-28-3, after agent-overlay's OverlayService, MIT, on the voice bubble's overlay):
 * a small Kyllene head while the app is out of sight, which opens a little panel with the open chat and a field to type
 * in. Only while Settings › Floating chat is on and Android allows drawing over other apps; never with the screen
 * locked or App lock on; apps that ask Android to hide overlays (password and payment screens, Android 12+) hide it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class Entry3FloatingChat(
    private val context: Context,
    private val host: ChatHost,
    private val visibility: AppVisibility,
    private val settings: SettingsStore,
) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val screenOn = MutableStateFlow(true)
    private var head: View? = null
    private var panel: View? = null
    private var panelOwner: OverlayOwner? = null
    private var job: Job? = null
    private var x = 0
    private var y = 0
    private val composer = TextFieldState()

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOn.value = when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> false
                else -> !locked()
            }
        }
    }

    fun start() {
        ContextCompat.registerReceiver(
            context, screen,
            IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        job = scope.launch {
            combine(settings.settings, visibility.visible, screenOn, host.session) { prefs, inSight, on, session ->
                prefs?.entryAutomation3?.floatingChat == true && prefs.appLock.not() && !inSight && on && !locked() && session != null &&
                    runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
            }.distinctUntilChanged().collect { wanted -> if (wanted) showHead() else hideAll() }
        }
    }

    private fun locked(): Boolean = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    private fun overlayType() = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    private fun showHead() {
        if (head != null || Build.VERSION.SDK_INT < 26) return
        val view = ImageView(context).apply {
            setImageResource(R.mipmap.ic_launcher)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xEE1F2430.toInt()) }
            setPadding(dp(4), dp(4), dp(4), dp(4))
            elevation = dp(6).toFloat()
            contentDescription = context.getString(R.string.ea3_floating_head)
        }
        val params = WindowManager.LayoutParams(
            dp(52), dp(52), overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = this@Entry3FloatingChat.x.takeIf { it != 0 } ?: dp(8)
            this.y = this@Entry3FloatingChat.y.takeIf { it != 0 } ?: dp(240)
        }
        if (runCatching { windows.addView(view, params) }.isFailure) return
        draggable(view, params)
        head = view
    }

    private fun togglePanel() {
        if (panel != null) return hidePanel()
        val owner = OverlayOwner()
        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                val state by remember { host.session.flatMapLatest { it?.state ?: emptyFlow() } }.collectAsState(ChatState())
                Entry3Themed {
                    Entry3MiniChatView(
                        entry3MiniChat(state),
                        Modifier.fillMaxSize(),
                        composer = composer,
                        onSend = ::send,
                        onOpen = ::openInApp,
                        onClose = ::hidePanel,
                    )
                }
            }
        }
        val params = WindowManager.LayoutParams(
            dp(300), dp(380), overlayType(),
            // Focusable, so the keyboard can type into it; outside touches still reach the app below.
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = dp(8)
            this.y = dp(80)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        if (runCatching { windows.addView(view, params) }.isFailure) {
            owner.destroy()
            return
        }
        owner.resume()
        panel = view
        panelOwner = owner
    }

    private fun send() {
        val text = composer.text.toString().trim()
        val session = host.session.value ?: return
        if (text.isEmpty()) return
        composer.edit { replace(0, length, "") }
        scope.launch { if (!session.send(text)) composer.edit { replace(0, length, text) } }
    }

    private fun openInApp() {
        val id = host.session.value?.state?.value?.storedSessionId
        val intent = Intent(context, HeraldActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        id?.let { intent.putExtra(ChatNotifications.EXTRA_OPEN_SESSION, it) }
        runCatching { context.startActivity(intent) }
        hidePanel()
    }

    private fun hidePanel() {
        panel?.let { runCatching { windows.removeView(it) } }
        panel = null
        panelOwner?.destroy()
        panelOwner = null
    }

    private fun hideAll() {
        hidePanel()
        head?.let { runCatching { windows.removeView(it) } }
        head = null
    }

    /** Dragged by its body; a tap that doesn't move opens or closes the panel. */
    @SuppressLint("ClickableViewAccessibility")
    private fun draggable(view: View, params: WindowManager.LayoutParams) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        view.setOnClickListener { togglePanel() }
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY; startX = params.x; startY = params.y; moved = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!moved && abs(dx) + abs(dy) < dp(8)) return@setOnTouchListener false
                    moved = true
                    params.x = (startX + dx).toInt().coerceAtLeast(0)
                    params.y = (startY + dy).toInt().coerceAtLeast(0)
                    x = params.x
                    y = params.y
                    runCatching { windows.updateViewLayout(view, params) }
                    true
                }
                MotionEvent.ACTION_UP -> moved
                else -> false
            }
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}

/** What Compose needs of an activity, for a view in an overlay window. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    init {
        saved.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    fun resume() = registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

    fun destroy() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
    }
}
