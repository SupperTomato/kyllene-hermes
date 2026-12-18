package dev.hermeskotlin.core.portal4

import dev.hermeskotlin.core.network.createHttpClient
import org.koin.dsl.module

/**
 * Nous Portal, core side: the app's own Portal sign-in on a client of its own (no gateway cookies or tokens ride on
 * it), and the gateway's billing and connectors calls. Nothing is made to reach the Portal until a page asks.
 */
val portal4CoreModule = module {
    single { PortalSignIn(createHttpClient(), get()) }
    single { PortalGatewayApi(get()) }
}
