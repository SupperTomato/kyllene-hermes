package dev.hermeskotlin.android.notify

import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.core.notify3.Notify3CuePlayer
import dev.hermeskotlin.core.notify3.Notify3Digest
import dev.hermeskotlin.core.notify3.Notify3Tester
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * A bot's chat in an Android conversation bubble ([Notify3Gate] adds the bubble to its notification): Kyllene itself,
 * opened on that bot's chat in a small resizable window over the other app. Its own entry in the manifest makes it
 * embeddable; everything else is [HeraldActivity]'s, so it opens, locks and follows the settings the same way.
 */
class Notify3BubbleActivity : HeraldActivity()

/** Round 3's notification parts. */
val notify3Module = module {
    single { Notify3Digest(get()) }
    single { Notify3Gate(androidContext(), get(), get()) }
    single { Notify3AndroidCues(androidContext()) } bind Notify3CuePlayer::class
    single { Notify3AndroidTester(androidContext(), get()) } bind Notify3Tester::class
    single { Notify3TurnActions(androidContext(), get(), get()) }
    single { Notify3Actions(androidContext(), get(), get(), get(), get(), get(), get(), get()) }
    single { Notify3QueuedNotifier(androidContext(), get(), get(), get(), get()) }
    single { Notify3ChatWatch(androidContext(), get(), get(), get(), get(), get(), get(), get()) }
    single { Notify3GatewayStatus(androidContext(), get(), get(), get(), get(), get()) }
    single { Notify3KanbanWatch(androidContext(), get(), get(), get(), get(), get()) }
    single { Notify3HookListener(androidContext(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    // rooms-bots: a bot starting to use its browser or screen while the app is out of sight.
    single { ScreenUseNotifier(androidContext(), get(), get(), get(), get()) }
}

/** Puts round 3's rules and watchers in place; once, at start-up, after the notifiers. */
fun startNotifications3(koin: Koin) {
    val gate = koin.get<Notify3Gate>()
    gate.start()
    val notifications = koin.get<ChatNotifications>()
    notifications.gate = gate
    val turnActions = koin.get<Notify3TurnActions>()
    notifications.turnActions = turnActions::add
    koin.get<ReplyNotices>().desktopRule = notify3DesktopRule(koin.get(), koin.get())
    koin.get<Notify3ChatWatch>().start()
    koin.get<Notify3QueuedNotifier>().start()
    koin.get<Notify3GatewayStatus>().start()
    koin.get<Notify3KanbanWatch>().start()
    koin.get<Notify3HookListener>().start()
    koin.get<ScreenUseNotifier>().start()
}
