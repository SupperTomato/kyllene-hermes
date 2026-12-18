package dev.hermeskotlin.android.phone

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.dsl.module

/** The round-3 phone tools' long-lived pieces on Android: one line in NotifyModule includes it. */
val phoneTools3AndroidModule = module {
    single { Tools3AlarmBook(get(), AndroidTools3AlarmRinger(androidContext())) }
    single { Tools3Speaker(getKoin()) }
    includes(dev.hermeskotlin.android.phonetools4.phoneTools4AndroidModule)
}

/** Starts them with the app: one line in HermesApplication. */
fun startPhoneTools3(context: Context, koin: Koin) {
    // Android forgets exact alarms on a restart or an update, which also start the app: Luna's own are set again.
    koin.get<CoroutineScope>().launch { runCatching { koin.get<Tools3AlarmBook>().rescheduleAll() } }
    // Round 4, phonetools4: the board widget and anti-theft (phonetools4/PhoneTools4Android.kt).
    dev.hermeskotlin.android.phonetools4.startPhoneTools4(context, koin)
}
