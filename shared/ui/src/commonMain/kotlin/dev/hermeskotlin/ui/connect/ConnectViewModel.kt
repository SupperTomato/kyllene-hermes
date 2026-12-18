package dev.hermeskotlin.ui.connect

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.gateway.AccessToken
import dev.hermeskotlin.core.gateway.AccessTokens
import dev.hermeskotlin.core.gateway.ClientCertAliases
import dev.hermeskotlin.core.gateway.GatewayProbe
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.InvalidGatewayUrlException
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.core.gateway.accessHostKey
import dev.hermeskotlin.core.gateway.clientCertAliasFor
import dev.hermeskotlin.core.gateway.ConnectLink
import dev.hermeskotlin.core.gateway.ConnectLinkInbox
import dev.hermeskotlin.core.gateway.LanGateway
import dev.hermeskotlin.core.gateway.LanGatewaySearch
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import org.koin.mp.KoinPlatform
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConnectUiState(
    val testing: Boolean = false,
    /** Why the address isn't one; the screen words it. */
    val urlError: InvalidGatewayUrlException? = null,
    val accessError: AccessTokenProblem? = null,
    val result: ProbeResult? = null,
    /** What's wrong with the Pangolin access token typed (ConnectPangolin.kt). */
    val pangolinError: AccessTokenProblem? = null,
)

/** What's wrong with the service token typed. */
enum class AccessTokenProblem {
    /** One of the Client ID and the Client Secret is filled in, the other blank. */
    HalfFilled,
}

class ConnectViewModel(
    private val probe: GatewayProbe,
    private val access: AccessTokens,
    private val certs: ClientCertAliases,
    private val gateways: GatewayRepository,
) : ViewModel() {

    internal fun hasSavedGateways(): Boolean = gateways.list.value.gateways.isNotEmpty()

    val url = TextFieldState()

    /** A Cloudflare Access service token, for a gateway behind Access. Both blank: keep the one saved for the host. */
    val accessClientId = TextFieldState()
    val accessClientSecret = TextFieldState()

    /** A Pangolin resource access token, for a gateway behind Pangolin. Both blank: keep the one saved for the host. */
    val pangolinAccessTokenId = TextFieldState()
    val pangolinAccessTokenSecret = TextFieldState()

    private val _pangolinSaved = MutableStateFlow(false)

    /** Whether a Pangolin access token is saved for the address typed, so blank fields keep using it. */
    val pangolinSaved: StateFlow<Boolean> = _pangolinSaved.asStateFlow()

    private val _state = MutableStateFlow(ConnectUiState())
    val state: StateFlow<ConnectUiState> = _state.asStateFlow()

    private val _accessSaved = MutableStateFlow(false)

    /** Whether a service token is saved for the address typed, so blank fields keep using it. */
    val accessSaved: StateFlow<Boolean> = _accessSaved.asStateFlow()

    private val _certAlias = MutableStateFlow<String?>(null)

    /** The client certificate picked for the address typed, shown by its system-store alias. */
    val certAlias: StateFlow<String?> = _certAlias.asStateFlow()

    private var probeJob: Job? = null
    private var lookupJob: Job? = null

    private val _fromLink = MutableStateFlow<ConnectLink?>(null)

    /** The setup link (a scanned QR code, a link opened from the camera) the address came from, while it's unchanged. */
    val fromLink: StateFlow<ConnectLink?> = _fromLink.asStateFlow()

    private val _lan = MutableStateFlow<LanSearchUi>(LanSearchUi.Idle)

    /** The "Search this network" button's search and what it found. */
    val lan: StateFlow<LanSearchUi> = _lan.asStateFlow()

    /** Searches the local network with the app's client; none in a preview. */
    private val lanSearch: LanGatewaySearch? =
        runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<LanGatewaySearch>() }.getOrNull()

    /** The address the app put in itself (a link, a pick), which [onUrlEdited] doesn't take for typing. */
    private var placed: String? = null

    /** Fills the address from [link] and tests it; its session token waits for the gateway's sign-in, which asks first. */
    fun applyLink(link: ConnectLink) {
        ConnectLinkInbox.holdToken(link)
        _fromLink.value = link
        place(link.url)
    }

    /** What a QR code held: a setup link, or a gateway's address on its own. */
    fun scanned(text: String) {
        ConnectLink.parse(text)?.let(::applyLink)
    }

    fun searchLan() {
        val search = lanSearch ?: return
        if (_lan.value == LanSearchUi.Searching) return
        _lan.value = LanSearchUi.Searching
        viewModelScope.launch {
            // Android 17: the search reaches every address on the network, so the permission is asked first.
            dev.hermeskotlin.ui.reach.ReachLocalNetworkPrompt.ensure(null)
            _lan.value = LanSearchUi.Found(search.search())
        }
    }

    fun pickLan(gateway: LanGateway) {
        _fromLink.value = null
        place(gateway.url)
    }

    private fun place(address: String) {
        placed = address
        url.setTextAndPlaceCursorAtEnd(address)
        testConnection()
    }

    /** The last certificate pick being stored; the probe waits for it so it presents what was just picked. */
    private var certJob: Job? = null

    fun forgetAccessToken() {
        val host = GatewayUrl.parseOrNull(url.text.toString())?.host ?: return
        lookupJob?.cancel()
        lookupJob = viewModelScope.launch {
            access.set(host, null)
            _accessSaved.value = false
        }
    }

    fun forgetPangolinAccessToken() {
        val host = GatewayUrl.parseOrNull(url.text.toString())?.host ?: return
        lookupJob?.cancel()
        lookupJob = viewModelScope.launch {
            access.setPangolin(host, null)
            _pangolinSaved.value = false
        }
    }

    /** Remembers the picked certificate for the address typed, so the probe, the sign-in and the chat present it. */
    fun pickClientCert(alias: String) = setClientCert(alias)

    /** Goes back to presenting no certificate to the address typed. */
    fun clearClientCert() = setClientCert(null)

    /**
     * A saved address takes the pick on its saved gateway, which the sign-in then keeps; only a host not saved
     * yet holds it as a pending pick until the sign-in saves it. Certificates are picked per host, so a new path or
     * port on a saved host goes on the gateway whose certificate that host uses: a pending pick there would shadow
     * every saved gateway on the host, and clearing one would leave the saved certificate in place.
     */
    private fun setClientCert(alias: String?) {
        val gatewayUrl = GatewayUrl.parseOrNull(url.text.toString())
        _certAlias.value = alias.takeIf { gatewayUrl != null }
        if (gatewayUrl == null) return
        val previous = certJob
        certJob = viewModelScope.launch {
            previous?.join()
            val list = gateways.all()
            val host = accessHostKey(gatewayUrl.host)
            val sameHost = list.gateways.filter { GatewayUrl.parseOrNull(it.url)?.host?.let(::accessHostKey) == host }
            val saved = list.find(gatewayUrl.value) ?: sameHost.firstOrNull { it.clientCertAlias != null } ?: sameHost.firstOrNull()
            if (saved != null) {
                gateways.setClientCert(saved.url, alias)
                certs.set(gatewayUrl.host, null)
            } else {
                certs.set(gatewayUrl.host, alias)
            }
        }
    }

    fun testConnection() {
        val gatewayUrl = try {
            GatewayUrl.parse(url.text.toString())
        } catch (e: InvalidGatewayUrlException) {
            _state.value = ConnectUiState(urlError = e)
            return
        }
        val clientId = accessClientId.text.trim().toString()
        val clientSecret = accessClientSecret.text.trim().toString()
        val accessHalfFilled = clientId.isEmpty() != clientSecret.isEmpty()
        val pangolinId = pangolinAccessTokenId.text.trim().toString()
        val pangolinSecret = pangolinAccessTokenSecret.text.trim().toString()
        val pangolinHalfFilled = pangolinId.isEmpty() != pangolinSecret.isEmpty()
        if (accessHalfFilled || pangolinHalfFilled) {
            _state.value = ConnectUiState(
                accessError = AccessTokenProblem.HalfFilled.takeIf { accessHalfFilled },
                pangolinError = AccessTokenProblem.HalfFilled.takeIf { pangolinHalfFilled },
            )
            return
        }

        probeJob?.cancel()
        _state.value = ConnectUiState(testing = true)
        probeJob = viewModelScope.launch {
            // Saved before the probe, so the probe, the sign-in and the chat all go through Access with it.
            if (clientId.isNotEmpty()) {
                lookupJob?.cancel()
                access.set(gatewayUrl.host, AccessToken(clientId, clientSecret))
                _accessSaved.value = true
                accessClientId.clearText()
                accessClientSecret.clearText()
            }
            if (pangolinId.isNotEmpty()) {
                lookupJob?.cancel()
                access.setPangolin(gatewayUrl.host, dev.hermeskotlin.core.gateway.PangolinAccessToken(pangolinId, pangolinSecret))
                _pangolinSaved.value = true
                pangolinAccessTokenId.clearText()
                pangolinAccessTokenSecret.clearText()
            }
            certJob?.join()
            // Android 17: a LAN or Tailscale address needs the local-network permission; asked here, the first time it's
            // needed. Refused, the probe says so at once instead of timing out.
            dev.hermeskotlin.ui.reach.ReachLocalNetworkPrompt.ensure(gatewayUrl.host)
            val result = probe.probe(gatewayUrl)
            _state.update { it.copy(testing = false, result = result) }
        }
    }

    /** Typing invalidates the previous result, and looks up what the new address already has picked or saved. */
    fun onUrlEdited() {
        val typed = url.text.toString()
        // A setup link pasted into the address field fills it as a scanned one does.
        val scheme = typed.trim().substringBefore("://").lowercase()
        if (dev.hermeskotlin.core.gateway.isConnectLinkScheme(scheme)) {
            ConnectLink.parse(typed)?.let { return applyLink(it) }
        }
        if (_fromLink.value != null && _fromLink.value?.url != typed) _fromLink.value = null
        if (placed != null && placed == typed) {
            // The app's own fill, already being tested: only look up what the address has saved.
            placed = null
            lookUp()
            return
        }
        placed = null
        if (_state.value.testing || _state.value.result != null || _state.value.urlError != null || _state.value.accessError != null || _state.value.pangolinError != null) {
            probeJob?.cancel()
            _state.value = ConnectUiState()
        }
        lookUp()
    }

    private fun lookUp() {
        val host = GatewayUrl.parseOrNull(url.text.toString())?.host
        lookupJob?.cancel()
        lookupJob = viewModelScope.launch {
            _accessSaved.value = host != null && access.get(host) != null
            _pangolinSaved.value = host != null && access.getPangolin(host) != null
            // Pending picks first, then the saved gateways: retyping a saved address shows its certificate.
            // A pick made meanwhile is stored first and shows itself, so this never shows the one it replaced.
            val pick = certJob
            pick?.join()
            val alias = host?.let { clientCertAliasFor(it, certs, gateways.all().gateways) }
            if (certJob === pick) _certAlias.value = alias
        }
    }
}
