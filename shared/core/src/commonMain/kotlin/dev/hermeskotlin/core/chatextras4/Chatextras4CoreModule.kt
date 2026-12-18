package dev.hermeskotlin.core.chatextras4

import io.ktor.util.date.getTimeMillis
import org.koin.dsl.module

/** The chatextras4 port's objects: the For me lists. */
val chatextras4CoreModule = module {
    single { ForMeTasks(get()) { getTimeMillis() } }
    single { ForMeFiledCalls(get()) }
}
