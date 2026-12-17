package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.network.createHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.dsl.module

/** Where this platform keeps downloaded typefaces ([Appearance3FontStore]). */
expect val appearance3PlatformModule: Module

/**
 * The appearance port (round 3): the gateway's skin, downloaded typefaces, generated pictures and pets, the agent's
 * pulse for the wallpaper and the floating pet, and the VS Code Marketplace. Each is made only when something asks for
 * it, so none of them runs until its setting is on or its screen is open.
 */
val appearance3Module = module {
    includes(appearance3PlatformModule)
    single { Appearance3SkinStore(get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
    single { Appearance3Generation(get()) }
    single { Appearance3AgentPulse(get(), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
    // Its own client: the Marketplace is no gateway, so no gateway cookie or token may go with it.
    single { Appearance3Marketplace(createHttpClient()) }
}
