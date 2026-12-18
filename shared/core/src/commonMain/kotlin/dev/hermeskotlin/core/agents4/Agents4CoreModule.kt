package dev.hermeskotlin.core.agents4

import org.koin.dsl.module

/**
 * Round 4's bots-and-memory area, core side: pausing one bot, forgetting a topic, the Luna skill, the week's learning.
 * (A session's changes are ChatSession extensions and need nothing here.)
 */
val agents4CoreModule = module {
    single { BotPauseGatewayOps(get(), get(), get(), get()) }
    single {
        val koin = getKoin()
        BotPause(get(), ops = { koin.getOrNull<BotPauseGatewayOps>() })
    }
    single { ForgetTopic(get(), get()) }
    single { LearnedSkillsApi(get()) }
    single { LunaSkill(get(), get()) }
}
