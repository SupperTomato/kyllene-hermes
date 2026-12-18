package dev.hermeskotlin.core.desktop4

import org.koin.core.module.Module
import org.koin.dsl.module

/** On the desktop also this computer's shells, for the chats linked to it. */
actual val desktop4CoreModule: Module = module {
    includes(desktop4CoreDefinitions())
    single<LocalComputer4Shells> { LocalComputer4ShellsJvm() }
}
