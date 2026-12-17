package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.connection.GatewayConnection
import org.koin.dsl.module

/** Memory and bot profiles: the waiting-for-you list, document versions, personas, bot transfer, the memory guard. */
val memoryBotsCoreModule = module {
    single<MemoryBotsCommandRunner> { MemoryBotsGatewayCommands(get<GatewayConnection>()) }
    single { PendingWritesApi(get()) }
    single { DocumentVersions(get()) }
    single { PersonaStore(get()) }
    single { BotTransferApi(get(), get()) }
    single { MemoryGuardApi(get()) }
    single { IncognitoChats(get()) }
}
