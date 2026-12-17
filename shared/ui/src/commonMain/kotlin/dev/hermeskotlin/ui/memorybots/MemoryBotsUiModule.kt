package dev.hermeskotlin.ui.memorybots

import dev.hermeskotlin.core.memorybots.memoryBotsCoreModule
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Memory and bot profiles: the waiting-for-you list, the Memory page's learning half, and the core objects behind them. */
val memoryBotsUiModule = module {
    includes(memoryBotsCoreModule)
    viewModel { PendingWritesViewModel(get(), getOrNull()) }
    viewModel { MemoryLearningViewModel(get(), get(), getOrNull()) }
}
