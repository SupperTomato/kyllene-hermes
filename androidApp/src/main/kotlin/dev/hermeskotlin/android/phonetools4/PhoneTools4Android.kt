package dev.hermeskotlin.android.phonetools4

import android.content.Context
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.phonetools4.AgentBoardStore
import dev.hermeskotlin.core.phonetools4.AntiTheftStore
import dev.hermeskotlin.core.phonetools4.THEFT_TOOLS
import kotlinx.coroutines.flow.filterNotNull
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.dsl.module

/** phonetools4's long-lived pieces on Android: one line in PhoneTools3Android.kt's module includes it. */
val phoneTools4AndroidModule = module {
    single { AgentBoardStore(get<KeyValueStore>(), get<CoroutineScope>(), System::currentTimeMillis) }
    single { AntiTheftStore(get<KeyValueStore>(), get<CoroutineScope>(), System::currentTimeMillis) }
}

/** Starts them with the app: one line in PhoneTools3Android.kt's start. */
fun startPhoneTools4(context: Context, koin: Koin) {
    val scope = koin.get<CoroutineScope>()
    val app = context.applicationContext
    // The board widget draws at start (an update may have changed it) and whenever the board, its tool's switch or
    // App lock changes.
    scope.launch {
        val board = koin.get<AgentBoardStore>()
        val settings = koin.get<SettingsStore>().settings.map { s -> s?.let { (PhoneTool.Board in it.enabledPhoneTools()) to it.appLock } }
        combine(board.value, settings) { b, s -> b to s }.distinctUntilChanged().collect {
            runCatching { AgentBoardWidgets.draw(app, koin) }
        }
    }
    // Anti-theft follows its switches: the lock's device admin is given up, the SIM watch and the trail stop, and the
    // boot receiver goes off, as soon as what needs them is off (and so at every start, until the user arms it).
    scope.launch {
        koin.get<SettingsStore>().settings.filterNotNull()
            .map { s -> Triple(s.phoneTools4.theftArmed, s.enabledPhoneTools().intersect(THEFT_TOOLS.toSet()), s.phoneTools4.theftSimWatch) }
            .distinctUntilChanged()
            .collect { (armed, tools, simWatch) -> runCatching { followAntiTheft(app, koin, armed, tools, simWatch) } }
    }
}

private suspend fun followAntiTheft(context: Context, koin: Koin, armed: Boolean, tools: Set<PhoneTool>, simWatch: Boolean) {
    val store = koin.get<AntiTheftStore>()
    store.state()
    // The admin can only lock, and the tool still needs arming and the code: it's given up when the lock tool goes off.
    if (PhoneTool.TheftLock !in tools) TheftAdmin.release(context)
    if (armed && simWatch) TheftSimWatch.start(context, koin) else TheftSimWatch.stop(context)
    val trail = armed && PhoneTool.TheftLocation in tools && store.trailRunning()
    if (trail) {
        TheftTrail.tick(context, koin)
    } else {
        if (!armed || PhoneTool.TheftLocation !in tools) store.stopTrail()
        TheftTrail.cancel(context)
    }
    TheftBoot.setEnabled(context, armed && (simWatch || trail))
}
