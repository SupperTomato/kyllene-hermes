package dev.hermeskotlin.core.botscreen

import org.koin.dsl.module

/** A bot's screen, core side: whether the gateway offers it, and Copy through the `luna-screen` plugin. */
val botScreenCoreModule = module {
    single { BotScreenOffer(get()) }
    single { BotScreenCopyApi(get()) }
}
