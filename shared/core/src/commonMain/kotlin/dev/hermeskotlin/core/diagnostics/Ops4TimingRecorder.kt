package dev.hermeskotlin.core.diagnostics

import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Hooks the timing log to the connection code while Settings › About › Connection timing log is on (off by default). */
class Ops4TimingRecorder(private val settings: SettingsStore, private val log: Ops4TimingLog, scope: CoroutineScope) {
    init {
        scope.launch {
            settings.settings.filterNotNull().map { it.ops4Device.timingLog }.distinctUntilChanged().collect { on ->
                if (on) {
                    log.load()
                    Ops4Timing.listener = log
                } else if (Ops4Timing.listener === log) {
                    Ops4Timing.listener = null
                }
            }
        }
    }
}
