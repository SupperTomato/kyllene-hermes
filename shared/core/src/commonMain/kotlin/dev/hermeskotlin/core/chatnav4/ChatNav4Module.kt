package dev.hermeskotlin.core.chatnav4

import org.koin.dsl.module

/** Getting around chats (chatnav4): the chats' emoji, kept on this device. */
val chatNav4CoreModule = module {
    single { ChatEmojiStore(get()) }
}
