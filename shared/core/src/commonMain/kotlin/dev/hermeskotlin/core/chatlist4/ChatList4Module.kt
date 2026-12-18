package dev.hermeskotlin.core.chatlist4

import org.koin.dsl.module

/** The chat list and bots across gateways (chatlist4): the other gateways' bots. */
val chatList4CoreModule = module {
    single { AwayBotsReader(get(), get(), get()) }
}
