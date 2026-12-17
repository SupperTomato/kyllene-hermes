package dev.hermeskotlin.ui.skilltools

import dev.hermeskotlin.core.skilltools.skillToolsCoreModule
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Skills, toolsets and MCP extras: the curator, taught skills, bundles, hub updates and imports, toolset setup, MCP reload. */
val skillToolsUiModule = module {
    includes(skillToolsCoreModule)
    viewModel { CuratorViewModel(get(), getOrNull()) }
    viewModel { SkillAuthoringViewModel(get(), getOrNull()) }
    viewModel { HubUpdatesViewModel(get(), get(), getOrNull()) }
    viewModel { SkillImportViewModel(get(), getOrNull()) }
    viewModel { ToolsetSetupViewModel(get(), getOrNull()) }
    viewModel { McpReloadViewModel(get(), get(), getOrNull()) }
    viewModel { SkillBundlesViewModel(get(), get(), getOrNull()) }
    viewModel { ToolsQuickViewModel(get(), getOrNull()) }
    viewModel { McpImportViewModel(get(), getOrNull()) }
}
