package dev.hermeskotlin.ui.signin4

import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.signin4.ProxyBasicLogins
import org.koin.mp.KoinPlatform

/** A proxy login belongs to a gateway's address: it goes once no saved gateway uses that address (AppViewModel's tidy-up). */
internal suspend fun signin4ForgetUnusedLogins(gateways: List<SavedGateway>) {
    val logins = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ProxyBasicLogins>() }.getOrNull() ?: return
    logins.retainOnly(gateways.flatMap { listOfNotNull(it.url, it.localUrl) })
}
