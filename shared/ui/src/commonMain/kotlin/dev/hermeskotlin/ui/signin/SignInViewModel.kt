package dev.hermeskotlin.ui.signin

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.BrowserSignIn
import dev.hermeskotlin.core.gateway.GatewayProbe
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.ApiResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import dev.hermeskotlin.core.signin4.TailnetSignIn
import dev.hermeskotlin.core.signin4.signin4IsTailnetHost
import dev.hermeskotlin.core.signin4.signin4SupportsTailnet
import org.koin.mp.KoinPlatform

/** The ways in the gateway offers. Until its status answers, the password form shows, as before browser sign-in. */
data class SignInMethods(
    val password: Boolean = true,
    val browser: Boolean = false,
    /** The gateway takes its deployment session token (`session-token` provider), as Hermes Desktop's token connection. */
    val sessionToken: Boolean = false,
    /** The gateway lists the tailnet-identity sign-in (signin4/TailnetSignIn.kt). */
    val tailnet: Boolean = false,
    /** A tailnet address whose gateway doesn't list it: the screen says what the gateway is missing. */
    val tailnetMissing: Boolean = false,
)

/** Why a sign-in didn't work; the screen words it. */
sealed interface SignInError {
    data object MissingFields : SignInError
    data object WrongCredentials : SignInError
    data object Rejected : SignInError
    data object RateLimited : SignInError

    /** [message] is what the network said, shown as it is. */
    data class Unreachable(val message: String) : SignInError

    /** The gateway's own message, shown as it is. */
    data class Gateway(val message: String) : SignInError
}

data class SignInUiState(
    val signingIn: Boolean = false,
    /** The browser is open on the gateway's sign-in page and the app waits for it to come back. */
    val waitingForBrowser: Boolean = false,
    /** Android won't let the browser hand the sign-in back (battery usage Restricted); shown while it's waited for. */
    val batteryRestricted: Boolean = false,
    val error: SignInError? = null,
    /** The gateway just signed in to. The view model outlives one sign-in screen, so the screen checks it's its own. */
    val signedInUrl: String? = null,
    val methods: SignInMethods = SignInMethods(),
)

class SignInViewModel(
    private val auth: AuthApi,
    private val probe: GatewayProbe,
    private val browserSignIn: BrowserSignIn,
) : ViewModel() {

    val username = TextFieldState()
    val password = TextFieldState()

    /** A deployment session token, for a gateway that signs in with one. */
    val sessionToken = TextFieldState()

    private val _state = MutableStateFlow(SignInUiState())
    val state: StateFlow<SignInUiState> = _state.asStateFlow()

    private var loadedUrl: String? = null
    private var methodsKnown = false
    private var browserJob: Job? = null

    init {
        viewModelScope.launch {
            browserSignIn.restricted.collect { restricted -> _state.update { it.copy(batteryRestricted = restricted) } }
        }
    }

    /**
     * Shows [gateway]'s sign-in: another gateway's unfinished one is dropped, and the gateway is asked which ways in
     * it offers. When it can't be asked, both show, and the next visit asks again.
     */
    fun load(gateway: SavedGateway) {
        if (loadedUrl != gateway.url) {
            loadedUrl = gateway.url
            methodsKnown = false
            browserJob?.cancel()
            browserJob = null
            _state.value = SignInUiState(batteryRestricted = _state.value.batteryRestricted)
        }
        // A setup link that carried the gateway's session token: it waits in the token field for a tap.
        dev.hermeskotlin.core.gateway.ConnectLinkInbox.takeToken(gateway.url)?.let { sessionToken.setTextAndPlaceCursorAtEnd(it) }
        if (methodsKnown) return
        viewModelScope.launch {
            val status = (probe.probe(gateway.gatewayUrl) as? ProbeResult.Reachable)?.status
            if (loadedUrl != gateway.url) return@launch
            methodsKnown = status != null && (status.supportsPasswordLogin || status.supportsNativeSignIn || status.supportsSessionToken)
            val methods = if (status == null || !methodsKnown) SignInMethods(password = true, browser = true)
            else SignInMethods(
                password = status.supportsPasswordLogin,
                browser = status.supportsNativeSignIn,
                sessionToken = status.supportsSessionToken,
                tailnet = status.signin4SupportsTailnet,
                tailnetMissing = !status.signin4SupportsTailnet && signin4IsTailnetHost(gateway.gatewayUrl.host),
            )
            _state.update { it.copy(methods = methods) }
        }
    }

    fun signIn(gateway: SavedGateway) {
        val user = username.text.toString().trim()
        val pass = password.text.toString()
        if (user.isEmpty() || pass.isEmpty()) {
            _state.update { it.copy(error = SignInError.MissingFields) }
            return
        }
        if (_state.value.signingIn) return

        _state.update { it.copy(signingIn = true, error = null) }
        viewModelScope.launch {
            val result = auth.signIn(gateway.gatewayUrl, gateway.provider, user, pass)
            if (result is ApiResult.Success) password.clearText()
            finish(gateway, result, wrongCredentials = SignInError.WrongCredentials)
        }
    }

    /** Signs in with the deployment session token typed (or handed over by a setup link) into [sessionToken]. */
    fun signInWithSessionToken(gateway: SavedGateway) {
        val token = sessionToken.text.toString().trim()
        if (token.isEmpty()) {
            _state.update { it.copy(error = SignInError.MissingFields) }
            return
        }
        if (_state.value.signingIn) return
        _state.update { it.copy(signingIn = true, error = null) }
        viewModelScope.launch {
            val result = auth.signInWithSessionToken(gateway.gatewayUrl, token)
            if (result is ApiResult.Success) sessionToken.clearText()
            finish(gateway, result, wrongCredentials = SignInError.Rejected)
        }
    }

    /** Opens the gateway's sign-in page through [openBrowser] and waits for it to send the browser back. */
    fun signInWithBrowser(gateway: SavedGateway, openBrowser: (String) -> Unit) {
        if (_state.value.signingIn) return
        _state.update { it.copy(signingIn = true, waitingForBrowser = true, error = null) }
        browserJob = viewModelScope.launch {
            // The gateway picks the provider, or asks in the page when it has several.
            finish(gateway, browserSignIn.signIn(gateway.gatewayUrl, provider = null, openBrowser), wrongCredentials = SignInError.Rejected)
        }
    }

    /** Signs in by the device's tailnet identity, no password (the gateway's tailnet sign-in plugin). */
    fun signInWithTailnet(gateway: SavedGateway) {
        val tailnet = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<TailnetSignIn>() }.getOrNull() ?: return
        if (_state.value.signingIn) return
        _state.update { it.copy(signingIn = true, error = null) }
        viewModelScope.launch {
            finish(gateway, tailnet.signIn(gateway.gatewayUrl), wrongCredentials = SignInError.Rejected)
        }
    }

    /** The user closed the browser without finishing: stop waiting for it. */
    fun cancelBrowser() {
        browserJob?.cancel()
        browserJob = null
        _state.update { it.copy(signingIn = false, waitingForBrowser = false) }
    }

    /** A sign-in that ends after its gateway's screen went away changes nothing on screen. */
    private fun finish(gateway: SavedGateway, result: ApiResult<Unit>, wrongCredentials: SignInError) {
        if (loadedUrl != gateway.url) return
        _state.update {
            val done = it.copy(signingIn = false, waitingForBrowser = false)
            when (result) {
                is ApiResult.Success -> done.copy(signedInUrl = gateway.url)
                ApiResult.InvalidCredentials -> done.copy(error = wrongCredentials)
                ApiResult.RateLimited -> done.copy(error = SignInError.RateLimited)
                is ApiResult.Unavailable -> done.copy(error = SignInError.Unreachable(result.message))
                is ApiResult.Failed -> done.copy(error = SignInError.Gateway(result.message))
                ApiResult.SessionExpired -> done.copy(error = SignInError.Rejected)
            }
        }
    }

    fun consumeSignedIn() {
        _state.update { it.copy(signedInUrl = null) }
    }
}
