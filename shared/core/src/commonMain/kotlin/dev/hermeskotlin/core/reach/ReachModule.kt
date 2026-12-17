package dev.hermeskotlin.core.reach

import io.ktor.client.HttpClient
import org.koin.core.module.Module
import org.koin.core.qualifier.Qualifier
import org.koin.dsl.module

/**
 * Reaching the gateway: Android 17's local-network permission, each gateway's certificates, headers, proxy and
 * wake-up, and the Tailscale app. [outside] names the client without the gateway's cookies, which a wake helper
 * (another machine) is asked through.
 */
fun reachModule(outside: Qualifier): Module = module {
    single<LocalNetworkAccess> { reachPlatformLocalNetworkAccess() }
    single<ReachTailscale> { reachPlatformTailscale() }
    // Created at start, so the network code finds it (ReachRuntime) before the first request.
    single(createdAtStart = true) { ReachStore(get(), get()) }
    single { ReachCertificates(get()) }
    single { ReachProxySignIn(get()) }
    single {
        val client = lazy { getOrNull<HttpClient>(outside) }
        ReachWake(http = { client.value }, localNetwork = get())
    }
    single(createdAtStart = true) { ReachWatcher(get(), get(), get(), get(), get(), get(), get()).also { it.start() } }
}
