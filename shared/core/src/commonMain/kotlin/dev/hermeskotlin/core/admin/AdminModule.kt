package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.cron.CronBlueprintsApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.diagnostics.DiagnosticsRecorder
import io.ktor.client.HttpClient
import org.koin.dsl.module

/** Gateway admin's clients: the dashboard routes and RPCs the admin pages use, and the in-memory diagnostics log. */
val adminCoreModule = module {
    single { DiagnosticsLog() }
    single(createdAtStart = true) { DiagnosticsRecorder(get(), get(), get()) }
    single { MaintenanceApi(get()) }
    single { ProvidersApi(get()) }
    single { McpAdminApi(get()) }
    single { MemoryAdminApi(get()) }
    single { MessagingAdminApi(get()) }
    single { PluginMarketApi(get()) }
    single { PluginSettingsApi(get()) }
    single { HousekeepingApi(get()) }
    single { CronBlueprintsApi(get()) }
    single { ForeignSessionsApi(get()) }
    single { PromptHistoryApi(get()) }
    single { CliExecApi(get()) }
    single { BrowserCdpApi(get()) }
    single { WebhooksApi(get()) }
    single { ShellHooksApi(get()) }
    single { HostExtrasApi(get()) }
    single { DelegationPresetsApi(get()) }
    single { KanbanFleetApi(get()) }
    single { OpsRunner(get(), get()) }
    // Host pressure, live host numbers and config issues for the chat and Maintenance (GatewayEvents3Host.kt).
    single { GevHostApi(get()) }
    // One console per page that opens it.
    factory {
        val client = get<HttpClient>()
        GatewayConsole(get()) { url, profile, ticket -> client.openConsoleSocket(url, profile, ticket) }
    }
}
