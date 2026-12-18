package dev.hermeskotlin.android.phonetools4

import android.content.Context
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.phonetools4.AgentBoardStore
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
}
