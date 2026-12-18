package dev.hermeskotlin.core.voice

/**
 * Where the voice's audio goes with earphones, a headset or a car connected, and what happens when they go away. The
 * platform says what's connected ([Ports]); these rules decide, so they're tested without Android.
 *
 * - The chained voice chat talks through a headset with a microphone (Bluetooth SCO or LE audio, a wired or USB
 *   headset, a car's hands-free) as a call: call routing to it, so the recorder hears its microphone and the voice plays
 *   in it, echo-cancelled, with the car's call controls. Earphones that only play music (A2DP-only Bluetooth, plain
 *   headphones) keep the usual media route and the phone's microphone listens. Nothing connected, the phone's speaker
 *   takes call routing only for talk-over's echo cancelling.
 * - A live call plays in any headphones before the speaker: a call headset, else other earphones (as media), else the
 *   speaker.
 * - Whatever the voice was playing through going away (unplugged, Bluetooth dropped) stops it there: it's never moved
 *   on to the phone's loudspeaker, as Android would otherwise do.
 */
object VoiceHeadsetRouting {
    /** What's connected to the phone, as the voice's routing reads it. */
    data class Ports(
        /** A headset with a microphone the phone can talk through: Bluetooth (SCO or LE), a wired or USB headset, a car. */
        val headsetWithMic: Boolean,
        /** Something other than the phone itself plays: headphones, earbuds, a car, another speaker. */
        val privateOutput: Boolean,
        /** Of those, earphones whose microphone can't be talked through here (music-only Bluetooth, plain headphones). */
        val earphonesWithoutUsableMic: Boolean,
    )

    enum class Route {
        /** Call routing to the headset: its microphone in, its speaker out. */
        Headset,
        /** Call routing on the phone's own speaker, for talk-over's echo cancelling. */
        Speaker,
        /** The usual route, left alone. */
        Usual,
    }

    /**
     * The route for the chained chats open now. A headset with a usable microphone takes them as a call when
     * [callAudio] allows it (Settings › Voice), talk-over on or not. Otherwise other private outputs keep the usual route,
     * and the phone's speaker takes call routing only for [talkOver].
     */
    fun route(ports: Ports, talkOver: Boolean, callAudio: Boolean = true): Route = when {
        callAudio && ports.headsetWithMic -> Route.Headset
        ports.privateOutput -> Route.Usual
        talkOver -> Route.Speaker
        else -> Route.Usual
    }

    /** Earphones are in, but the chat has to listen through the phone's own microphone: said, so it isn't a surprise. */
    fun micUnavailable(ports: Ports): Boolean = !ports.headsetWithMic && ports.earphonesWithoutUsableMic

    /** What the player does next for the chained chats open. */
    sealed interface Step {
        /** Route the chats this way. */
        data class Use(val route: Route) : Step

        /** What the chats were playing through went away: stop what plays, let the routing go, end the chats. */
        data object Silence : Step
    }

    /**
     * The chained chats' audio as their outputs come and go. A chat that has been playing through earphones (or any
     * output other than the phone's own), as a call or on the usual route, is silenced the moment that output is gone,
     * before a route is chosen; Android's warning that audio is about to move to the speaker ([becomingNoisy]) silences
     * it too. Once silenced, nothing is routed for the chats again until they've all closed. A headset whose call
     * channel didn't open in time ([refused]) isn't routed to again while they're open.
     */
    class Tracker {
        private var held = Route.Usual
        private var privateInUse = false
        private var silenced = false
        private var headsetRefused = false

        /** The route the player holds now, after applying a [Step.Use] (which can fail back to [Route.Usual]). */
        fun held(route: Route) {
            held = route
        }

        /** The headset took no call (its channel didn't open in time): the chats keep the usual route from here. */
        fun refused() {
            headsetRefused = true
        }

        /** The outputs changed, or a chat opened or closed: [open] chats, any with [talkOver], on [ports]. */
        fun change(open: Boolean, talkOver: Boolean, ports: Ports, callAudio: Boolean = true): Step {
            if (!open) {
                privateInUse = false
                silenced = false
                headsetRefused = false
                return Step.Use(Route.Usual)
            }
            if (silenced) return Step.Use(Route.Usual)
            if (held == Route.Headset && !ports.headsetWithMic || privateInUse && !ports.privateOutput) return silence()
            if (ports.privateOutput) privateInUse = true
            return Step.Use(route(ports, talkOver, callAudio && !headsetRefused))
        }

        /** Android says audio is about to move to the phone's speaker (`ACTION_AUDIO_BECOMING_NOISY`). */
        fun becomingNoisy(open: Boolean): Step? = if (open && !silenced) silence() else null

        private fun silence(): Step {
            silenced = true
            privateInUse = false
            return Step.Silence
        }
    }

    /** Where a live call's audio goes. */
    enum class LiveOutput {
        /** Call routing to a headset with a microphone. */
        Headset,
        /** Earphones that take no call: the voice plays as media there, and the phone's microphone listens. */
        Earphones,
        /** The phone's speaker, as a call. */
        Speaker,
    }

    /** Headphones first: a call headset, else any other private output, else the speaker. */
    fun liveOutput(callHeadset: Boolean, ports: Ports): LiveOutput = when {
        callHeadset -> LiveOutput.Headset
        ports.privateOutput -> LiveOutput.Earphones
        else -> LiveOutput.Speaker
    }

    /** What a live call was routed to ([was]) has gone: it hangs up rather than going on from the speaker. */
    fun liveLost(was: LiveOutput, callHeadset: Boolean, ports: Ports): Boolean = when (was) {
        LiveOutput.Headset -> !callHeadset
        LiveOutput.Earphones -> !ports.privateOutput
        LiveOutput.Speaker -> false
    }
}

/**
 * A [SpeechPlayer] that routes the chained chat through a headset and stops when what it plays through goes away.
 * [chainedChatAudio] stands in for [SpeechPlayer.chainedChatAudio] for every chained chat, talk-over on or not.
 */
interface VoiceHeadsetAudio {
    /**
     * Sets up a chained chat's audio ([VoiceHeadsetRouting.route]); the returned action restores it, safe to call again.
     * [onOutputLost] is told when what it plays through goes away mid-chat: what was playing has stopped by then, and
     * nothing moves to the phone's speaker.
     */
    fun chainedChatAudio(talkOver: Boolean, callAudio: Boolean, onOutputLost: () -> Unit): () -> Unit

    /** Waits, up to a couple of seconds, for a headset's call channel to open, so the first words aren't lost. */
    suspend fun awaitRoute() {}

    /** Earphones are in whose microphone a chat can't use, so it listens through the phone's own. */
    fun headsetMicUnavailable(): Boolean = false

    /**
     * Tells [onLost] when what the voice plays through outside a chat (Read aloud) is about to go to the phone's speaker;
     * the returned action stops telling it.
     */
    fun watchOutput(onLost: () -> Unit): () -> Unit = {}

    /** Earphones or a headset are connected now (talkwatch4: which device reads a reply); false where it can't tell. */
    fun earphonesConnected(): Boolean = false
}
