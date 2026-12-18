package dev.hermeskotlin.core.reach

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import dev.hermeskotlin.core.transport.TransportSwitchEngine
import dev.hermeskotlin.core.transport.transportRouting
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * The desktop's gateway engine when no client certificates are set up: OkHttp as before, with each gateway's pinned
 * certificate and proxy ([reachExtras]). The desktop has no user-CA store of its own (the JDK's trust is used).
 */
internal fun reachDesktopEngine(platform: X509TrustManager): HttpClientEngine {
    val trust = ReachTrustManager(platform)
    val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
    val pool = ConnectionPool()
    ReachRuntime.onChanged { pool.evictAll() }
    val configure: OkHttpClient.Builder.() -> Unit = {
        sslSocketFactory(context.socketFactory, trust)
        connectionPool(pool)
        reachExtras()
    }
    // As before for every gateway; a gateway with a way in set up goes to a copy whose sockets ask the router.
    return TransportSwitchEngine(OkHttp.create { config(configure) }, buildRouted = {
        OkHttp.create {
            config {
                configure()
                connectionPool(ConnectionPool())
                transportRouting()
            }
        }
    })
}
