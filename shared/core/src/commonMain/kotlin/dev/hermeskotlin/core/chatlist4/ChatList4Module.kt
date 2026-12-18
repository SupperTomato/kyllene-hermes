package dev.hermeskotlin.core.chatlist4

import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayEndpoints
import dev.hermeskotlin.core.gateway.LocalNetwork
import dev.hermeskotlin.core.rpc.openGatewaySocket
import io.ktor.client.HttpClient
import org.koin.dsl.module

/** The chat list and bots across gateways (chatlist4): the other gateways' bots, and the links to them. */
val chatList4CoreModule = module {
    single { AwayBotsReader(get(), get(), get()) }
    single { CrossRoomStore(get()) { kotlin.time.Clock.System.now().toEpochMilliseconds() } }
    single {
        val repo = get<dev.hermeskotlin.core.gateway.GatewayRepository>()
        val auth = get<dev.hermeskotlin.core.auth.AuthApi>()
        CrossRoomSender(
            links = get<GatewayLinks>(),
            store = get(),
            // Only a gateway still saved and signed in to: a member elsewhere says it can't be reached.
            gatewayFor = { url -> repo.all().find(url)?.takeIf { auth.hasStoredSession(it.gatewayUrl) } },
            now = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
        )
    }
    single {
        val repo = get<dev.hermeskotlin.core.gateway.GatewayRepository>()
        val auth = get<dev.hermeskotlin.core.auth.AuthApi>()
        BotRelay(
            links = get<GatewayLinks>(),
            signedIn = { repo.all().ordered.filter { auth.hasStoredSession(it.gatewayUrl) } },
            scope = get(),
            now = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
        )
    }
    single {
        val client = get<HttpClient>()
        val scope = this
        GatewayLinks(get()) {
            // As the app's own connection is made (CoreModule), for another gateway.
            GatewayConnection(
                auth = scope.get(),
                openSocket = { url, ticket -> client.openGatewaySocket(url, ticket) },
                scope = scope.get(),
                network = scope.get(),
                endpoints = GatewayEndpoints(scope.get<LocalNetwork>()),
                localNetwork = scope.get(),
            )
        }
    }
}
