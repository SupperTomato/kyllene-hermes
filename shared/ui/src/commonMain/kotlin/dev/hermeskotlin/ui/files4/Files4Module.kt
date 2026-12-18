package dev.hermeskotlin.ui.files4

import dev.hermeskotlin.ui.admin.Kanban4BoardViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Round 4's files4 area: the native Kanban board's gateway client and live tail (core), and its view model. */
val files4UiModule = module {
    includes(dev.hermeskotlin.core.kanban4.kanban4CoreModule)
    viewModel { Kanban4BoardViewModel(get(), getOrNull(), getOrNull()) }
}
