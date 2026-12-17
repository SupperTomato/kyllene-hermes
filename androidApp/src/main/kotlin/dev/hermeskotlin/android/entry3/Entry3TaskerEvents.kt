package dev.hermeskotlin.android.entry3

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.hermeskotlin.android.automation.tasker.TaskerContract
import dev.hermeskotlin.android.automation.tasker.TaskerHosts
import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.entry3.ENTRY3_TASKER_KEEP_MS
import dev.hermeskotlin.core.entry3.ENTRY3_TASKER_RELEVANT
import dev.hermeskotlin.core.entry3.Entry3TaskerEvent
import dev.hermeskotlin.core.entry3.Entry3TaskerHappened
import dev.hermeskotlin.core.entry3.entry3TaskerMatches
import dev.hermeskotlin.core.entry3.entry3TaskerVariables
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.entry3.Entry3TaskerEventForm
import dev.hermeskotlin.ui.entry3.Entry3TaskerEventScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.core.context.GlobalContext
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Tasker events (R3-17-20, after HermesAndroid's event plugin, MIT; the protocol from joaomgcd's TaskerPlugin): when a
 * reply finishes or fails, a chat starts waiting on the user, or a scheduled job reports, Kyllene asks each approved
 * Tasker to query (REQUEST_QUERY, with only a message id); Tasker asks back for each profile using the event
 * (QUERY_CONDITION), and only a profile set up by an approved host gets an answer, with the variables. What happened is
 * kept in memory for a few minutes, never on disk. Off until Settings › Triggers and shortcuts › Tasker events.
 */
object Entry3TaskerEvents {
    const val ACTION_EDIT_EVENT = "net.dinglisch.android.tasker.ACTION_EDIT_EVENT"
    const val ACTION_REQUEST_QUERY = "com.twofortyfouram.locale.intent.action.REQUEST_QUERY"
    const val ACTION_QUERY_CONDITION = "com.twofortyfouram.locale.intent.action.QUERY_CONDITION"
    const val EXTRA_ACTIVITY = "com.twofortyfouram.locale.intent.extra.ACTIVITY"
    const val EXTRA_PASS_THROUGH = "net.dinglisch.android.tasker.extras.PASS_THROUGH_DATA"
    const val MESSAGE_ID = "net.dinglisch.android.tasker.MESSAGE_ID"
    const val RESULT_SATISFIED = 16
    const val RESULT_UNSATISFIED = 17
    const val RESULT_UNKNOWN = 18

    internal const val KEY_EVENT = "dev.hermeskotlin.ea3.EVENT"
    internal const val KEY_CHAT = "dev.hermeskotlin.ea3.CHAT"
    internal const val KEY_TOKEN = "dev.hermeskotlin.ea3.TOKEN"

    private val random = SecureRandom()
    private val kept = ConcurrentHashMap<Int, Entry3TaskerHappened>()

    private fun own() = GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value?.entryAutomation3

    /** Something happened: kept for Tasker's query, and each approved host asked to query. Nothing while off. */
    fun happened(context: Context, event: Entry3TaskerEvent, chat: String, title: String?, text: String?) {
        if (own()?.taskerEvents != true) return
        val now = System.currentTimeMillis()
        kept.entries.removeAll { now - it.value.atMs > ENTRY3_TASKER_KEEP_MS }
        val id = random.nextInt(Int.MAX_VALUE - 1) + 1
        kept[id] = Entry3TaskerHappened(event, chat, title, text, now)
        val pass = Bundle().apply { putInt(MESSAGE_ID, id) }
        for (host in Entry3TaskerHosts(context).approved()) {
            runCatching {
                context.sendBroadcast(
                    Intent(ACTION_REQUEST_QUERY)
                        .setPackage(host)
                        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                        .putExtra(EXTRA_ACTIVITY, Entry3TaskerEventActivity::class.java.name)
                        .putExtra(EXTRA_PASS_THROUGH, pass),
                )
            }
        }
    }

    /** Tasker's question for one profile: [bundle] its saved settings, [intent] the query carrying the message id. */
    internal fun query(context: Context, intent: Intent, bundle: Bundle?): Pair<Int, Bundle> {
        val unknown = RESULT_UNKNOWN to Bundle()
        val own = own() ?: return unknown
        if (!own.taskerEvents || bundle == null) return unknown
        if (Entry3TaskerHosts(context).hostForToken(bundle.getString(KEY_TOKEN)) == null) return unknown
        val wanted = Entry3TaskerEvent.byId(bundle.getString(KEY_EVENT)) ?: return unknown
        val id = intent.getBundleExtra(EXTRA_PASS_THROUGH)?.getInt(MESSAGE_ID, -1) ?: -1
        val happened = kept[id] ?: return RESULT_UNSATISFIED to Bundle()
        if (System.currentTimeMillis() - happened.atMs > ENTRY3_TASKER_KEEP_MS) return RESULT_UNSATISFIED to Bundle()
        if (!entry3TaskerMatches(wanted, bundle.getString(KEY_CHAT).orEmpty(), happened)) return RESULT_UNSATISFIED to Bundle()
        val vars = Bundle().apply { entry3TaskerVariables(happened, own.taskerEventText).forEach { (k, v) -> putString(k, v) } }
        return RESULT_SATISFIED to vars
    }

    /** Follows the open chat's turns and the chats waiting on the user, while the app's process runs. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun follow(context: Context, host: ChatHost, attention: AttentionTracker, scope: CoroutineScope) {
        val app = context.applicationContext
        scope.launch(Dispatchers.Default) {
            var before: ChatState? = null
            host.session.flatMapLatest { it?.state ?: flowOf(null) }.collect { state ->
                val was = before
                before = state
                if (state == null || was == null || !was.running || state.running) return@collect
                if (was.storedSessionId != state.storedSessionId) return@collect
                val reply = state.messages.lastOrNull { it is ChatMessage.Assistant } as? ChatMessage.Assistant
                val failed = reply?.error != null
                happened(
                    app, if (failed) Entry3TaskerEvent.ReplyFailed else Entry3TaskerEvent.ReplyFinished,
                    state.storedSessionId.orEmpty(), state.title, reply?.text?.ifBlank { reply.error } ?: reply?.error,
                )
            }
        }
        scope.launch(Dispatchers.Default) {
            var seen = emptySet<String>()
            attention.waiting.collect { waiting ->
                val now = waiting.keys
                (now - seen).forEach { chat -> happened(app, Entry3TaskerEvent.NeedsYou, chat, null, waiting[chat]?.label) }
                seen = now
            }
        }
    }
}

/**
 * The hosts approved for Tasker events: approved when they open the event's settings (started for a result, so the
 * caller is known), as the Tasker action's are, but kept apart from them so turning the action off doesn't drop these.
 */
internal class Entry3TaskerHosts(private val context: Context) {
    private val prefs = context.getSharedPreferences("ea3_tasker_event_hosts", Context.MODE_PRIVATE)

    fun approve(pkg: String): String? {
        val cert = TaskerHosts.signingCertificate(context, pkg) ?: return null
        val token = ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        prefs.edit().putString("cert:$pkg", cert).putString("token:$pkg", token).apply()
        return token
    }

    fun isApproved(pkg: String): Boolean = prefs.getString("cert:$pkg", null)?.let { it == TaskerHosts.signingCertificate(context, pkg) } == true

    fun tokenFor(pkg: String): String? = if (isApproved(pkg)) prefs.getString("token:$pkg", null) else null

    fun approved(): List<String> = prefs.all.keys.filter { it.startsWith("cert:") }.map { it.removePrefix("cert:") }.filter(::isApproved)

    fun hostForToken(token: String?): String? {
        if (token.isNullOrBlank()) return null
        val owner = prefs.all.entries.firstOrNull { (k, v) -> k.startsWith("token:") && v == token }?.key?.removePrefix("token:") ?: return null
        return owner.takeIf(::isApproved)
    }

    fun forgetAll() {
        if (prefs.all.isNotEmpty()) prefs.edit().clear().apply()
    }
}

/** The event's settings in Tasker (ACTION_EDIT_EVENT): which event, which chat. Saving approves the host that opened it. */
class Entry3TaskerEventActivity : ComponentActivity() {
    private val settings: SettingsStore by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        val host = callingActivity?.packageName ?: callingPackage
        val saved = intent.getBundleExtra(TaskerContract.EXTRA_BUNDLE)
        val initial = Entry3TaskerEventForm(
            Entry3TaskerEvent.byId(saved?.getString(Entry3TaskerEvents.KEY_EVENT)) ?: Entry3TaskerEvent.ReplyFinished,
            saved?.getString(Entry3TaskerEvents.KEY_CHAT).orEmpty(),
        )
        val on = settings.settings.value?.entryAutomation3?.taskerEvents == true && host != null
        setContent {
            Entry3TaskerEventScreen(on, initial, onSave = { form -> if (host != null) save(host, form) else finish() }, onCancel = ::finish)
        }
    }

    private fun save(host: String, form: Entry3TaskerEventForm) {
        val hosts = Entry3TaskerHosts(this)
        val token = hosts.tokenFor(host) ?: hosts.approve(host) ?: return finish()
        val bundle = Bundle().apply {
            putString(Entry3TaskerEvents.KEY_EVENT, form.event.id)
            putString(Entry3TaskerEvents.KEY_CHAT, form.chat)
            putString(Entry3TaskerEvents.KEY_TOKEN, token)
        }
        val blurb = "Kyllene: " + form.event.label + (form.chat.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
        setResult(
            Activity.RESULT_OK,
            Intent()
                .putExtra(TaskerContract.EXTRA_BUNDLE, bundle)
                .putExtra(TaskerContract.EXTRA_BLURB, blurb)
                .putExtra(TaskerContract.EXTRA_RELEVANT_VARIABLES, ENTRY3_TASKER_RELEVANT),
        )
        finish()
    }

    @Suppress("unused")
    private fun label(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        pkg
    }
}

/** Tasker's QUERY_CONDITION for an event profile: satisfied only for an approved host's matching profile. */
class Entry3TaskerQueryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Entry3TaskerEvents.ACTION_QUERY_CONDITION) return
        val (code, vars) = Entry3TaskerEvents.query(context, intent, intent.getBundleExtra(TaskerContract.EXTRA_BUNDLE))
        resultCode = code
        setResultExtras(Bundle().apply { putBundle(TaskerContract.EXTRA_VARIABLES, vars) })
    }
}
