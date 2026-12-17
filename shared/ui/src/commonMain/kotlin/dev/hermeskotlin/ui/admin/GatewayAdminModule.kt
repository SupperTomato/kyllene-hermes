package dev.hermeskotlin.ui.admin

import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Gateway admin and agent tools: the core clients ([adminCoreModule]) and the pages' view models. */
val gatewayAdminModule = module {
    includes(dev.hermeskotlin.core.admin.adminCoreModule)
    viewModel { MaintenanceViewModel(get(), getOrNull(), getOrNull()) }
    viewModel { LogsViewModel(get(), getOrNull()) }
    viewModel { KeysViewModel(get(), getOrNull()) }
    viewModel { ProvidersViewModel(get(), getOrNull()) }
    viewModel { McpViewModel(get(), getOrNull()) }
    viewModel { MemoryViewModel(get(), getOrNull()) }
    viewModel { MessagingViewModel(get(), getOrNull()) }
    viewModel { PluginMarketViewModel(get(), getOrNull()) }
    viewModel { PluginSettingsViewModel(get(), get(), getOrNull()) }
    viewModel { HousekeepingViewModel(get(), get(), getOrNull()) }
    viewModel { ConsoleViewModel(get(), getOrNull()) }
    viewModel { CronBlueprintsViewModel(get(), getOrNull()) }
    viewModel { CliViewModel(get(), getOrNull()) }
    viewModel { BrowserCdpViewModel(get(), getOrNull()) }
    viewModel { ForeignImportViewModel(get(), getOrNull()) }
    viewModel { WebhooksViewModel(get(), get(), getOrNull()) }
    viewModel { ShellHooksViewModel(get(), get(), getOrNull()) }
    viewModel { HostExtrasViewModel(get(), getOrNull()) }
    viewModel { DelegationPresetsViewModel(get(), getOrNull()) }
    viewModel { KanbanFleetViewModel(get(), getOrNull()) }
    viewModel { OpsViewModel(get(), getOrNull()) }
}
