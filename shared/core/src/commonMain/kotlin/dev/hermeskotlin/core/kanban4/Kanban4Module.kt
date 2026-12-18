package dev.hermeskotlin.core.kanban4

import org.koin.dsl.module

/** The native Kanban board's gateway client and live tail, over the app's signed-in HTTP client. */
val kanban4CoreModule = module {
    single { Kanban4Api(get()) }
    single<Kanban4Events> { GatewayKanban4Events(get(), get()) }
}
