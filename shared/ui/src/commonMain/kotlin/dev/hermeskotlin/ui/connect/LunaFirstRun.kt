package dev.hermeskotlin.ui.connect

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.hermeskotlin.ui.Route

/** Carries Get started through the route host to the sign-in it opened. */
internal class LunaFirstRun(startedState: MutableState<Boolean>, selectedState: MutableState<String?>) {
    var started by startedState
        private set
    private var selectedGateway by selectedState

    fun start() {
        started = true
    }

    fun continueTo(url: String, eligible: Boolean) {
        selectedGateway = url.takeIf { started && eligible }
    }

    fun includes(route: Route.SignIn): Boolean = route.adding && route.gateway.url == selectedGateway

    fun clear() {
        started = false
        selectedGateway = null
    }

    fun onRoute(route: Route) {
        if (route is Route.SignIn && includes(route)) return
        if (route is Route.Connect && !route.canCancel) {
            // Back can return to the Connect step while ending the previous sign-in attempt.
            selectedGateway = null
        } else clear()
    }
}

@Composable
internal fun rememberLunaFirstRun(route: Route): LunaFirstRun {
    val started = rememberSaveable { mutableStateOf(false) }
    val selected = rememberSaveable { mutableStateOf<String?>(null) }
    val flow = remember { LunaFirstRun(started, selected) }
    LaunchedEffect(route) { flow.onRoute(route) }
    return flow
}
