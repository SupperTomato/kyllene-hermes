package dev.hermeskotlin.ui.agents4

import dev.hermeskotlin.core.agents4.agents4CoreModule
import dev.hermeskotlin.core.portal4.portal4CoreModule
import org.koin.dsl.module

/** Round 4's bots-and-memory area and the Nous Portal pages: their core parts; the screens read them through Koin. */
val agents4UiModule = module {
    includes(agents4CoreModule, portal4CoreModule)
}
