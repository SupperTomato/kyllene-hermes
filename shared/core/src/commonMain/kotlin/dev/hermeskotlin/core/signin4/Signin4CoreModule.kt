package dev.hermeskotlin.core.signin4

import dev.hermeskotlin.core.network.createHttpClient
import org.koin.dsl.module

/** Signing in (round 4): a reverse proxy's basic auth, the tailnet identity sign-in, pairing a computer from the phone. */
val signin4CoreModule = module {
    single { ProxyBasicLogins(get()) }
    single { TailnetSignIn(get(), get(), get()) }
    single { Signin4PairCredentials(get(), get(), get(), get(), get(), get()) }
    // A plain client: the pairing talks to the computer, never with a gateway's cookies or tokens.
    single { Signin4PairSender(createHttpClient()) }
}
