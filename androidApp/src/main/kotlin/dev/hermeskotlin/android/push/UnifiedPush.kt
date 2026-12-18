package dev.hermeskotlin.android.push

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.UUID

/**
 * Notifications anywhere through a UnifiedPush distributor (the ntfy app, say) instead of Luna's own ntfy stream:
 * the distributor holds the one push connection for every app on the phone, and hands Luna what the gateway's
 * herald-push plugin posted to the endpoint it gave out.
 *
 * Speaks the UnifiedPush Android broadcast protocol itself (unifiedpush.org/developers/spec/android), so no library
 * is needed. What arrives is the same signed, encrypted envelope the ntfy stream carries, opened and checked the
 * same way ([PushListener.receiveDistributed]): a broadcast anyone could send carries nothing that isn't verified.
 */
class UnifiedPushStore(private val context: Context) {

    private val prefs = context.getSharedPreferences("luna_unifiedpush", Context.MODE_PRIVATE)

    /** Ticks when the endpoint or whether the gateway takes it changes. */
    val changes = MutableStateFlow(0)

    private val _endpoint = MutableStateFlow(prefs.getString(KEY_ENDPOINT, null))

    /** The endpoint the distributor gave, while registered with one. */
    val endpoint: StateFlow<String?> = _endpoint.asStateFlow()

    /** The distributor registered with (its package), or null. */
    val distributor: String? get() = prefs.getString(KEY_DISTRIBUTOR, null)

    /** The gateway's plugin said it posts to [endpoint]; until then Luna's own stream keeps listening. */
    val accepted: Boolean get() = prefs.getBoolean(KEY_ACCEPTED, false) && _endpoint.value != null

    /** This app's instance token with the distributor; a new one each time a distributor is picked. */
    internal val token: String? get() = prefs.getString(KEY_TOKEN, null)

    /** The distributor apps installed, by package, with their names. */
    fun installed(): List<Pair<String, String>> = distributors(context)

    /** Registers with [distributor] (a package); the endpoint arrives later through [UnifiedPushReceiver]. */
    fun register(distributor: String) {
        val token = token?.takeIf { this.distributor == distributor } ?: UUID.randomUUID().toString()
        if (this.distributor != null && this.distributor != distributor) unregister()
        prefs.edit {
            putString(KEY_DISTRIBUTOR, distributor)
            putString(KEY_TOKEN, token)
        }
        val intent = Intent(ACTION_REGISTER).setPackage(distributor)
            .putExtra(EXTRA_TOKEN, token)
            .putExtra(EXTRA_APPLICATION, context.packageName)
            .putExtra(EXTRA_MESSAGE, "Notifications anywhere")
            .putExtra(EXTRA_FEATURES, arrayOf(FEATURE_BYTES_MESSAGE))
            // Lets the distributor check which app registers (the AND_3 form of the spec).
            .putExtra(EXTRA_PI, PendingIntent.getBroadcast(context, 0, Intent("io.github.suppertomato.luna.unifiedpush.AUTH").setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE))
        runCatching { context.sendBroadcast(intent) }.onFailure { Log.w(TAG, "couldn't reach the distributor") }
    }

    /** Leaves the distributor: its endpoint stops, and Luna's own stream takes over again. */
    fun unregister() {
        val distributor = distributor
        val token = token
        if (distributor != null && token != null) {
            runCatching { context.sendBroadcast(Intent(ACTION_UNREGISTER).setPackage(distributor).putExtra(EXTRA_TOKEN, token)) }
        }
        prefs.edit {
            remove(KEY_DISTRIBUTOR)
            remove(KEY_TOKEN)
            remove(KEY_ENDPOINT)
            remove(KEY_ACCEPTED)
        }
        _endpoint.value = null
        changes.update { it + 1 }
    }

    internal fun newEndpoint(token: String?, endpoint: String?) {
        if (token == null || token != this.token || endpoint.isNullOrBlank() || !endpoint.startsWith("https://")) return
        if (endpoint == _endpoint.value) return
        prefs.edit {
            putString(KEY_ENDPOINT, endpoint)
            // A new endpoint isn't one the gateway has been told of yet.
            putBoolean(KEY_ACCEPTED, false)
        }
        _endpoint.value = endpoint
        changes.update { it + 1 }
    }

    internal fun lost(token: String?) {
        if (token == null || token != this.token) return
        prefs.edit {
            remove(KEY_ENDPOINT)
            remove(KEY_ACCEPTED)
        }
        _endpoint.value = null
        changes.update { it + 1 }
    }

    /** What the gateway's plugin said about [endpoint] at the last registration. */
    fun setAccepted(accepted: Boolean) {
        if (prefs.getBoolean(KEY_ACCEPTED, false) == accepted) return
        prefs.edit { putBoolean(KEY_ACCEPTED, accepted) }
        changes.update { it + 1 }
    }

    companion object {
        private const val TAG = "UnifiedPush"
        const val ACTION_REGISTER = "org.unifiedpush.android.distributor.REGISTER"
        const val ACTION_UNREGISTER = "org.unifiedpush.android.distributor.UNREGISTER"
        const val ACTION_NEW_ENDPOINT = "org.unifiedpush.android.connector.NEW_ENDPOINT"
        const val ACTION_MESSAGE = "org.unifiedpush.android.connector.MESSAGE"
        const val ACTION_REGISTRATION_FAILED = "org.unifiedpush.android.connector.REGISTRATION_FAILED"
        const val ACTION_UNREGISTERED = "org.unifiedpush.android.connector.UNREGISTERED"
        const val EXTRA_TOKEN = "token"
        const val EXTRA_APPLICATION = "application"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_BYTES = "bytesMessage"
        const val EXTRA_ENDPOINT = "endpoint"
        const val EXTRA_FEATURES = "features"
        const val EXTRA_PI = "pi"
        const val FEATURE_BYTES_MESSAGE = "org.unifiedpush.android.distributor.feature.BYTES_MESSAGE"
        private const val KEY_DISTRIBUTOR = "distributor"
        private const val KEY_TOKEN = "token"
        private const val KEY_ENDPOINT = "endpoint"
        private const val KEY_ACCEPTED = "accepted"

        /** The UnifiedPush distributors installed (package to app name), Luna itself left out. */
        fun distributors(context: Context): List<Pair<String, String>> = runCatching {
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            pm.queryBroadcastReceivers(Intent(ACTION_REGISTER), 0)
                .mapNotNull { it.activityInfo?.applicationInfo }
                .filter { it.packageName != context.packageName }
                .distinctBy { it.packageName }
                .map { it.packageName to pm.getApplicationLabel(it).toString() }
        }.getOrDefault(emptyList())
    }
}

/** Where the distributor hands over the endpoint and each message (exported: a distributor is another app). */
class UnifiedPushReceiver : BroadcastReceiver(), KoinComponent {
    private val store: UnifiedPushStore by inject()
    private val listener: PushListener by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val token = intent.getStringExtra(UnifiedPushStore.EXTRA_TOKEN)
        when (intent.action) {
            UnifiedPushStore.ACTION_NEW_ENDPOINT -> store.newEndpoint(token, intent.getStringExtra(UnifiedPushStore.EXTRA_ENDPOINT))
            UnifiedPushStore.ACTION_REGISTRATION_FAILED, UnifiedPushStore.ACTION_UNREGISTERED -> store.lost(token)
            UnifiedPushStore.ACTION_MESSAGE -> {
                if (token == null || token != store.token) return
                val bytes = intent.getByteArrayExtra(UnifiedPushStore.EXTRA_BYTES)
                    ?: intent.getStringExtra(UnifiedPushStore.EXTRA_MESSAGE)?.encodeToByteArray()
                    ?: return
                val pending = goAsync()
                listener.receiveDistributed(bytes) { pending.finish() }
            }
        }
    }
}
