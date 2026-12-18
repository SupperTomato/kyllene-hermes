package dev.hermeskotlin.ui.botscreen

import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** A bot's screen, UI side: one pane at a time, so one view model, told which bot's screen to show. */
val botScreenUiModule = module {
    viewModel { BotScreenViewModel(get(), get()) }
}
