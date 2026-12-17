package dev.hermeskotlin.core.roomsbots

import org.koin.dsl.module

/** The rooms-bots port's objects (several bots at once): the browser handoff, the Bot Arena's runs. */
val roomsBotsCoreModule = module {
    single { BrowserHandoffApi(get()) }
}
