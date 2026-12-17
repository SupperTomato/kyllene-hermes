package dev.hermeskotlin.core.reach

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.ConnectionPool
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
    return OkHttp.create {
        config {
            sslSocketFactory(context.socketFactory, trust)
            connectionPool(pool)
            reachExtras()
        }
    }
}
