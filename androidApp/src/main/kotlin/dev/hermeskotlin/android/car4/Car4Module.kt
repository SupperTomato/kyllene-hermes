package dev.hermeskotlin.android.car4

import android.content.Context
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.notify.ChatNotifications
import dev.hermeskotlin.android.wear.WearRequests
import dev.hermeskotlin.core.wear.WatchRelay
import dev.hermeskotlin.ui.voice.CatalogueWatchCallWords
import dev.hermeskotlin.ui.voice.PhoneReplyVoice
import dev.hermeskotlin.ui.voice.SpokenReplyDevices
import kotlinx.coroutines.CoroutineScope
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.core.qualifier.named
import org.koin.dsl.module

/** The car's own relay, apart from the watch's: a request in the car never takes over a watch's, nor its chat. */
val car4Relay = named("car4Relay")

/** Android Auto's side of Luna (car4): built only once the car opens Luna's screens. */
val car4Module = module {
    single { Car4Outbox() }
    single(car4Relay) {
        WatchRelay(
            gateways = get(), auth = get(), profiles = get(), connection = get(), sessions = get(), audio = get(), host = get(),
            appScope = get(), outbox = get<Car4Outbox>(), bots = get(), botChats = get(), settings = get(), profilesApi = get(),
            words = CatalogueWatchCallWords, phoneVoiceClips = getOrNull(),
        )
    }
    single {
        val context = androidContext()
        Car4Hermes(
            relay = WatchRelayCar4(get(car4Relay)),
            outbox = get(),
            speaker = PhoneCar4Speaker(get(), PhoneReplyVoice(get()), get<CoroutineScope>(), clips = getOrNull()),
            jobSource = CronCar4Jobs(get(), get()),
            scope = get<CoroutineScope>(),
            moreInChat = { context.getString(R.string.car4_more_in_chat) },
        ).also { it.start() }
    }
}

/** Hooks the car in at the app's start: Android Auto's connection is watched (`full` only); nothing else runs yet. */
fun startCar4(context: Context) {
    // In the car the phone reads replies: its sound is the car's (SpokenReplyDevices picks no watch meanwhile).
    SpokenReplyDevices.inCar = { Car4Presence.projecting.value }
    startCar4Platform(context.applicationContext)
}

/**
 * The car's screens opened: its backend, and its approvals and questions posted on the phone as a watch's are (the car
 * can't answer them while driving). Once per process.
 */
@Synchronized
fun car4Backend(koin: Koin): Car4Hermes {
    if (!approvalsStarted) {
        approvalsStarted = true
        WearRequests(koin.get(car4Relay), koin.get<ChatNotifications>()).start()
    }
    return koin.get()
}

private var approvalsStarted = false
