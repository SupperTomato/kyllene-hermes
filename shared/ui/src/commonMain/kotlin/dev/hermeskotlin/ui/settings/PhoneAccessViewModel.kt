package dev.hermeskotlin.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.phone.access.ConnectorBridge
import dev.hermeskotlin.core.phone.access.ConnectorCalendar
import dev.hermeskotlin.core.phone.access.ConnectorStatus
import dev.hermeskotlin.core.phone.access.DeviceCalendars
import dev.hermeskotlin.core.phone.access.GatewayPhoneFiles
import dev.hermeskotlin.core.phone.access.HealthDailySync
import dev.hermeskotlin.core.phone.access.HealthSyncStatus
import dev.hermeskotlin.core.phone.access.PeopleBook
import dev.hermeskotlin.core.phone.access.PhoneAccessStore
import dev.hermeskotlin.core.phone.access.PhoneActivity
import dev.hermeskotlin.core.phone.access.PhoneActivityLog
import dev.hermeskotlin.core.phone.access.PhoneAgentAccess
import dev.hermeskotlin.core.phone.access.PhoneApprovalGrant
import dev.hermeskotlin.core.phone.access.PhoneApprovalGrants
import dev.hermeskotlin.core.phone.access.PhonePerson
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The pages under Settings → Phone tools that phone access adds. */
sealed interface PhoneAccessPage {
    data object Agents : PhoneAccessPage
    data class Agent(val profile: String) : PhoneAccessPage
    data object People : PhoneAccessPage
    data object Activity : PhoneAccessPage
    data object HealthSync : PhoneAccessPage
}

/**
 * Settings → Phone tools, phone access: the official connector's switch and what each agent may use, approvals given for
 * a while, the people list, daily Health summaries, the phone-data guard and the activity log. The phone-only pieces are
 * null on the desktop, which shows only the guard and the log.
 */
class PhoneAccessViewModel(
    private val store: SettingsStore,
    private val access: PhoneAccessStore,
    private val log: PhoneActivityLog,
    private val grants: PhoneApprovalGrants,
    private val book: PeopleBook,
    connection: GatewayConnection,
    private val bridge: ConnectorBridge? = null,
    private val calendars: DeviceCalendars? = null,
    private val healthSync: HealthDailySync? = null,
    private val files: GatewayPhoneFiles? = null,
) : ViewModel() {

    val settings: StateFlow<AppSettings> =
        store.settings.filterNotNull().stateIn(viewModelScope, SharingStarted.Eagerly, store.settings.value ?: AppSettings())

    /** Whether this build can register with the connector and keep a people list: the phone, not the desktop. */
    val onPhone: Boolean = bridge != null

    val status: StateFlow<ConnectorStatus> = bridge?.status ?: MutableStateFlow(ConnectorStatus())

    private val gateway: StateFlow<String?> = connection.state
        .map { (it as? ConnectionState.Connected)?.gateway?.value }
        .stateIn(viewModelScope, SharingStarted.Eagerly, (connection.state.value as? ConnectionState.Connected)?.gateway?.value)

    /** The agents given something on the connected gateway. */
    val agents: StateFlow<List<PhoneAgentAccess>> = combine(access.value, gateway) { all, g -> g?.let { all[it] }.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Every agent the page lists: the gateway's profiles and any given access, `default` first. */
    val profiles: StateFlow<List<String>> = combine(status, agents) { s, a ->
        (listOf("default") + s.profiles + a.map { it.profile }).distinct()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, listOf("default"))

    val activity: StateFlow<List<PhoneActivity>> = log.value
    val people: StateFlow<List<PhonePerson>> = book.value
    val healthStatus: StateFlow<HealthSyncStatus> = healthSync?.status ?: MutableStateFlow(HealthSyncStatus())

    private val _approvals = MutableStateFlow(grants.active())

    /** Approvals given for a while that still run, soonest to end first. */
    val approvals: StateFlow<List<PhoneApprovalGrant>> = _approvals.asStateFlow()

    private val _calendars = MutableStateFlow<List<ConnectorCalendar>>(emptyList())
    val deviceCalendars: StateFlow<List<ConnectorCalendar>> = _calendars.asStateFlow()

    private val _sending = MutableStateFlow(false)

    /** A Sync now or Delete all is under way. */
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    init {
        viewModelScope.launch { grants.value.collect { _approvals.value = grants.active() } }
    }

    fun update(change: (AppSettings) -> AppSettings) = store.update(change)

    fun setConnector(on: Boolean) {
        store.update { it.copy(phoneConnector = on) }
        bridge?.refresh()
    }

    fun refresh() {
        bridge?.refresh()
        _approvals.value = grants.active()
    }

    fun agent(profile: String): PhoneAgentAccess = agents.value.firstOrNull { it.profile == profile } ?: PhoneAgentAccess(profile)

    /** Saves what [profile] may use; the connector cancels what it no longer may as soon as the phone re-registers. */
    fun setAgent(value: PhoneAgentAccess) {
        val g = gateway.value ?: return
        access.set(g, value)
        bridge?.refresh()
    }

    fun removeAgent(profile: String) {
        val g = gateway.value ?: return
        access.remove(g, profile)
        bridge?.refresh()
    }

    fun loadCalendars() {
        val source = calendars ?: return
        viewModelScope.launch { _calendars.value = runCatching { source.list() }.getOrDefault(emptyList()) }
    }

    fun revoke(tool: String) {
        grants.revoke(tool)
        _approvals.value = grants.active()
    }

    fun revokeAll() {
        grants.revokeAll()
        _approvals.value = emptyList()
    }

    fun clearLog() = log.clear()

    fun logCsv(): String = PhoneActivityLog.csv(log.value.value)

    fun addPeople(picked: List<PhonePerson>) = book.add(picked)

    fun setRelation(id: String, relation: String) = book.setRelation(id, relation)

    fun setBirthday(id: String, birthday: String?) = book.setBirthday(id, birthday)

    fun removePerson(id: String) = book.remove(id)

    /** Empties the list here and takes the file off the gateway. */
    fun clearPeople() {
        book.clear()
        val g = gateway.value ?: return
        val f = files ?: return
        viewModelScope.launch { runCatching { f.delete(dev.hermeskotlin.core.gateway.GatewayUrl.parse(g), GatewayPhoneFiles.PEOPLE_FILE) } }
    }

    fun syncHealthNow() {
        val sync = healthSync ?: return
        viewModelScope.launch {
            _sending.value = true
            try {
                runCatching { sync.syncNow() }
            } finally {
                _sending.value = false
            }
        }
    }

    fun deleteHealthSent() {
        val sync = healthSync ?: return
        viewModelScope.launch {
            _sending.value = true
            try {
                runCatching { sync.deleteAll() }
            } finally {
                _sending.value = false
            }
        }
    }
}
