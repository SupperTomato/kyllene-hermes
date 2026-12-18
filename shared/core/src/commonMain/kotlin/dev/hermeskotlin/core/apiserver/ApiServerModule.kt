package dev.hermeskotlin.core.apiserver

import org.koin.dsl.module

/** endpoints4: the API servers added (their keys in the encrypted store) and the client that speaks to them. */
val apiServerCoreModule = module {
    single { ApiServerStore(get()) }
    // The gateway client: certificates, Cloudflare Access and Pangolin tokens reach this address too.
    single { ApiServerClient(get()) }
}
