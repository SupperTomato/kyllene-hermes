package dev.hermeskotlin.core.ops4

import dev.hermeskotlin.core.cron.Ops4ChatJobLinks
import org.koin.dsl.module

/** Round 4's operations pieces (ui/di/UiModule.kt lists it in `sharedModules`). */
val ops4CoreModule = module {
    // Which scheduled jobs each chat made, by id only (cron/Ops4ChatJobs.kt).
    single { Ops4ChatJobLinks(get()) }
    // Host health alerts: the open alerts and one round of looks (Ops4HostAlerts.kt); scheduled on Android only.
    single { Ops4HostAlertStore(get()) }
    single { Ops4HostChecker(get(), get(), get(), get()) }
}
