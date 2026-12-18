package dev.hermeskotlin.core.signin4

import org.koin.dsl.module

/** Signing in (round 4): a reverse proxy's basic auth, the tailnet identity sign-in, pairing a computer from the phone. */
val signin4CoreModule = module {
    single { ProxyBasicLogins(get()) }
    single { TailnetSignIn(get(), get(), get()) }
}
