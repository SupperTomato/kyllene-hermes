package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Whether a gateway agent may use a herald-push phone tool, by what the user gave it on the phone. */
fun interface PhoneToolGate {
    /** False to refuse [tool] for [profile] (null: the gateway didn't say) on [gateway]. */
    fun allows(tool: PhoneTool, profile: String?, gateway: String?): Boolean
}

/**
 * The per-agent access applied to herald-push's `phone_*` tools: an agent the user set up on the Agents' access page
 * gets only the capability tools it was given; one never set up keeps every tool switched on, as before.
 */
class PhoneAccessGate(private val access: PhoneAccessStore) : PhoneToolGate {
    override fun allows(tool: PhoneTool, profile: String?, gateway: String?): Boolean {
        if (gateway == null) return true
        val agent = access.agent(gateway, profile?.takeIf { it.isNotBlank() } ?: DEFAULT_PROFILE) ?: return true
        return agent.allowsHeraldPushTool(tool)
    }

    companion object {
        const val DEFAULT_PROFILE = "default"
        const val NOT_FOR_AGENT = "The user hasn't given this agent that on the phone."
    }
}

/**
 * Sends the people list to the gateway whole whenever it changes (or on connecting, when it changed since), as
 * `people.md` in the phone's folder there, and deletes it there when the list is emptied. Only while the Contacts tool
 * is on: the user decides what reaches the agent with that switch.
 */
@OptIn(FlowPreview::class)
class PeopleSync(
    private val book: PeopleBook,
    private val files: GatewayPhoneFiles,
    private val connection: GatewayConnection,
    private val settings: SettingsStore,
    private val store: KeyValueStore,
    private val scope: CoroutineScope,
) {
    private val _sent = MutableStateFlow<Boolean?>(null)

    /** True once the list as it is now reached the gateway; false when it couldn't; null before trying. */
    val sent: StateFlow<Boolean?> = _sent.asStateFlow()

    fun start() {
        scope.launch {
            val gateway = connection.state.map { (it as? ConnectionState.Connected)?.gateway }.distinctUntilChanged()
            val on = settings.settings.filterNotNull().map { it.phoneTools && PhoneTool.Contacts.id in it.phoneToolsOn }.distinctUntilChanged()
            combine(gateway, book.value.debounce(DEBOUNCE_MS), book.loaded, on) { g, people, loaded, o -> Triple(g, people.takeIf { loaded }, o) }
                .collectLatest { (g, people, o) -> if (g != null && people != null && o) send(g, people) }
        }
    }

    private suspend fun send(gateway: GatewayUrl, people: List<PhonePerson>) {
        val text = if (people.isEmpty()) "" else PeopleBook.markdown(people)
        val key = KEY_SENT + gateway.value
        val digest = text.hashCode().toString()
        if (store.get(key) == digest) {
            _sent.value = true
            return
        }
        val ok = if (people.isEmpty()) files.delete(gateway, GatewayPhoneFiles.PEOPLE_FILE) else files.put(gateway, GatewayPhoneFiles.PEOPLE_FILE, text)
        if (ok) store.put(key, digest)
        _sent.value = ok
    }

    private companion object {
        const val DEBOUNCE_MS = 1_500L
        const val KEY_SENT = "phone.people.sent."
    }
}
