package dev.hermeskotlin.ui.signin4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.core.signin4.Signin4PairCrypto
import dev.hermeskotlin.core.signin4.Signin4PairOffer
import dev.hermeskotlin.core.signin4.Signin4PairShare
import dev.hermeskotlin.core.signin4.Signin4PairState
import dev.hermeskotlin.designsystem.components.DialogCard
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import dev.hermeskotlin.ui.signin.SignInError
import dev.hermeskotlin.ui.signin.SignInMethods
import dev.hermeskotlin.ui.signin.SignInUiState
import dev.hermeskotlin.ui.signin.SignInView
import kotlin.test.Test
import kotlin.test.assertTrue

/** Pictures of signin4's new fields, buttons and dialogs, in Night and Dawn, at phone width and on the cover screen. */
class Signin4SnapshotsTest {

    private fun both(name: String, height: Int = 700, cover: Boolean = true, content: @Composable () -> Unit) {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            assertTrue(magpieSnapshot("si4-$name-$mode", 412, height, dark) { content() }.exists())
            if (cover) assertTrue(magpieSnapshot("si4-$name-$mode-cover", 340, 350, dark) { content() }.exists())
        }
    }

    @Composable
    private fun Centered(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) { content() }
    }

    @Test
    fun proxyLoginFields() {
        val url = GatewayUrl.parse("https://gw.fixture.example")
        both("proxy-asks", 520) {
            Box(Modifier.padding(16.dp)) {
                Signin4ProxyLoginFields("https://gw.fixture.example", ProbeResult.ProxyLoginRequired(url, "Home lab", loginSent = false), null, { _, _ -> }, {})
            }
        }
        both("proxy-refused", 560) {
            Box(Modifier.padding(16.dp)) {
                Signin4ProxyLoginFields("https://gw.fixture.example", ProbeResult.ProxyLoginRequired(url, "", loginSent = true), "made-up-user", { _, _ -> }, {})
            }
        }
        both("proxy-http", 360, cover = false) {
            Box(Modifier.padding(16.dp)) { Signin4ProxyLoginFields("http://gw.fixture.example", null, null, { _, _ -> }, {}) }
        }
    }

    @Test
    fun tailnetSignIn() {
        val withPassword = SignInUiState(methods = SignInMethods(password = true, browser = false, tailnet = true))
        both("tailnet", 900) {
            SignInView("box.tail0000.ts.net", null, withPassword, TextFieldState(), TextFieldState(), {}, {}, {}, {})
        }
        val alone = SignInUiState(methods = SignInMethods(password = false, browser = false, tailnet = true), error = SignInError.Gateway("This tailnet account isn't allowed."))
        both("tailnet-alone", 700) {
            SignInView("box.tail0000.ts.net", null, alone, TextFieldState(), TextFieldState(), {}, {}, {}, {})
        }
        val missing = SignInUiState(methods = SignInMethods(password = true, browser = false, tailnetMissing = true))
        both("tailnet-missing", 900, cover = false) {
            SignInView("100.100.1.2", null, missing, TextFieldState(), TextFieldState(), {}, {}, {}, {})
        }
    }

    private fun phone(name: String, step: Signin4PhoneStep, height: Int = 560) = both("phone-$name", height) {
        Centered {
            DialogCard(
                title = "Sign in a computer",
                actions = { Signin4PairPhoneActions(step, canScan = true, onScan = {}, onSend = {}, onRestart = {}, onClose = {}) },
            ) { Signin4PairPhoneContent(step, "Home", canScan = true, Modifier.weight(1f, fill = false)) }
        }
    }

    @Test
    fun phonePairing() {
        phone("start", Signin4PhoneStep.Start)
        phone("reaching", Signin4PhoneStep.Reaching, 400)
        phone("compare", Signin4PhoneStep.Compare("482 913", "Desk", Signin4PairShare.Session))
        phone("compare-address", Signin4PhoneStep.Compare("482 913", null, Signin4PairShare.AddressOnly))
        phone("sent", Signin4PhoneStep.Sent(Signin4PairShare.Session), 420)
        phone("unreachable", Signin4PhoneStep.Failed(Signin4PhoneStep.Failed.Problem.Unreachable), 420)
    }

    private fun desktop(name: String, state: Signin4PairState, height: Int = 640) {
        val key = Signin4PairCrypto.publicKey(ByteArray(32) { 7 })
        val uri = Signin4PairOffer(key, ByteArray(16) { 1 }, listOf("192.168.1.20:41234", "100.100.1.2:41234"), "Desk").toUri()
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            assertTrue(
                magpieSnapshot("si4-desk-$name-$mode", 520, height, dark) {
                    Centered {
                        DialogCard(
                            title = "Sign in from your phone",
                            actions = { Signin4PairDesktopActions(state, {}, {}, {}, {}) },
                        ) { Signin4PairDesktopContent(state, uri, Modifier.weight(1f, fill = false)) }
                    }
                }.exists(),
            )
        }
    }

    @Test
    fun desktopPairing() {
        desktop("waiting", Signin4PairState.Waiting, 720)
        desktop("compare", Signin4PairState.Compare("482 913"), 460)
        desktop("compare-confirmed", Signin4PairState.Compare("482 913", confirmed = true), 460)
        desktop("failed", Signin4PairState.Failed, 360)
    }
}
