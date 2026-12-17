package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.models.HiddenTurnRunner
import dev.hermeskotlin.core.settings.BlobFile
import dev.hermeskotlin.core.settings.InMemoryBlobFile
import org.koin.core.qualifier.named
import org.koin.dsl.module

/** Where the platform keeps the mini-apps' HTML: a file per name, in the app's own storage. */
class ProactiveFiles(val file: (String) -> BlobFile)

/** The proactive assistant's objects (core/proactive); included by the core module. */
val proactiveCoreModule = module {
    single { ProactiveStore(get()) }
    single { SessionsProactiveSource(get()) }
    single<ProactiveWriter> { HiddenTurnProactiveWriter(HiddenTurnRunner(get<GatewayConnection>())) }
    single { ProactiveRecaps(get(), get<SessionsProactiveSource>(), get()) }
    single { ProactiveOverviews(get(), get<SessionsProactiveSource>(), get<SessionsProactiveSource>(), get()) }
    single { ProactiveIdeas(get(), get<SessionsProactiveSource>(), get()) }
    single { ProactiveBriefReader(get(), get<SessionsProactiveSource>()) }
    single { ProactivePanelsReader.forGateway(get(), get(named("outside")), get(), get()) }
    single { ProactiveActivityReader.forGateway(get(), get<SessionsProactiveSource>(), get<SessionsProactiveSource>()) }
    single { ProactiveGoalsApi(get()) }
    single {
        val files = getOrNull<ProactiveFiles>()
        val memory = mutableMapOf<String, BlobFile>()
        ProactiveMiniAppStore(get(), files?.file ?: { name -> memory.getOrPut(name) { InMemoryBlobFile() } })
    }
}
