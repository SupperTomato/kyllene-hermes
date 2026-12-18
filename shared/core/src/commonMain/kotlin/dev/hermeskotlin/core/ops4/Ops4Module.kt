package dev.hermeskotlin.core.ops4

import dev.hermeskotlin.core.chat.Ops4TurnBudgets
import dev.hermeskotlin.core.cron.Ops4ChatJobLinks
import dev.hermeskotlin.core.diagnostics.Ops4TimingLog
import dev.hermeskotlin.core.diagnostics.Ops4TimingRecorder
import org.koin.dsl.module

/** Round 4's operations pieces (ui/di/UiModule.kt lists it in `sharedModules`). */
val ops4CoreModule = module {
    // Which scheduled jobs each chat made, by id only (cron/Ops4ChatJobs.kt).
    single { Ops4ChatJobLinks(get()) }
    // The step budget per gateway and profile, for the iteration meter (chat/Ops4Iterations.kt).
    single { Ops4TurnBudgets(get()) }
    // Host health alerts: the open alerts and one round of looks (Ops4HostAlerts.kt); scheduled on Android only.
    single { Ops4HostAlertStore(get()) }
    single { Ops4HostChecker(get(), get(), get(), get()) }
    // The connection timing log, hooked to the connection code only while its setting is on.
    single { Ops4TimingLog(get(), get()) }
    single(createdAtStart = true) { Ops4TimingRecorder(get(), get(), get()) }
    // The last 24 hours' replay and digest, read when its page opens (insights/Ops4DayReplay.kt).
    single { dev.hermeskotlin.core.insights.Ops4DayReplayApi(get(), get(), get(), get()) }
}
