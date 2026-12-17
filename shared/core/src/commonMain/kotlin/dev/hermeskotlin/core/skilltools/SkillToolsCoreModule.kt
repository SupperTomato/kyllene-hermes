package dev.hermeskotlin.core.skilltools

import dev.hermeskotlin.core.admin.CliExecApi
import dev.hermeskotlin.core.connection.GatewayConnection
import org.koin.dsl.module

/** Skills, toolsets and MCP beyond the Capabilities switches: the clients, each built only when first asked for. */
val skillToolsCoreModule = module {
    single { CuratorApi(get()) }
    single { SkillsExtrasApi(get()) }
    single { SkillImportApi(get()) }
    single { ToolsetSetupApi(get()) }
    single { McpRuntimeApi(SkillToolsRpc.over(get<GatewayConnection>())) }
    single { SkillBundlesApi(get(), BundleCli.over(getOrNull<CliExecApi>() ?: CliExecApi(get()))) }
}
