package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.voice.VoiceHeadsetRouting.LiveOutput
import dev.hermeskotlin.core.voice.VoiceHeadsetRouting.Ports
import dev.hermeskotlin.core.voice.VoiceHeadsetRouting.Route
import dev.hermeskotlin.core.voice.VoiceHeadsetRouting.Step
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceHeadsetRoutingTest {

    private val phoneOnly = Ports(headsetWithMic = false, privateOutput = false, earphonesWithoutUsableMic = false)
    /** Bluetooth audio glasses or earbuds that only play music (A2DP), no call profile. */
    private val a2dpOnly = Ports(headsetWithMic = false, privateOutput = true, earphonesWithoutUsableMic = true)
    /** Earbuds, a headset or a car with hands-free (SCO or LE audio): A2DP too, and a microphone to talk through. */
    private val callHeadset = Ports(headsetWithMic = true, privateOutput = true, earphonesWithoutUsableMic = true)

    @Test
    fun aHeadsetWithAMicrophoneTakesTheChatAsACallTalkOverOrNot() {
        assertEquals(Route.Headset, VoiceHeadsetRouting.route(callHeadset, talkOver = true))
        assertEquals(Route.Headset, VoiceHeadsetRouting.route(callHeadset, talkOver = false))
        // Settings › Voice › Headset call audio off: it plays like media and the phone listens.
        assertEquals(Route.Usual, VoiceHeadsetRouting.route(callHeadset, talkOver = true, callAudio = false))
    }

    @Test
    fun musicOnlyEarphonesKeepTheUsualRouteAndThePhonesMicrophoneWhichIsSaid() {
        assertEquals(Route.Usual, VoiceHeadsetRouting.route(a2dpOnly, talkOver = true))
        assertEquals(Route.Usual, VoiceHeadsetRouting.route(a2dpOnly, talkOver = false))
        assertTrue(VoiceHeadsetRouting.micUnavailable(a2dpOnly))
        assertFalse(VoiceHeadsetRouting.micUnavailable(callHeadset))
        assertFalse(VoiceHeadsetRouting.micUnavailable(phoneOnly))
    }

    @Test
    fun thePhonesSpeakerHasCallRoutingOnlyForTalkOver() {
        assertEquals(Route.Speaker, VoiceHeadsetRouting.route(phoneOnly, talkOver = true))
        assertEquals(Route.Usual, VoiceHeadsetRouting.route(phoneOnly, talkOver = false))
    }

    @Test
    fun musicOnlyEarphonesThatDropMidChatSilenceItRatherThanPlayOnTheSpeaker() {
        val tracker = VoiceHeadsetRouting.Tracker()
        assertEquals(Step.Use(Route.Usual), tracker.change(open = true, talkOver = true, a2dpOnly))
        tracker.held(Route.Usual)
        assertEquals(Step.Silence, tracker.change(open = true, talkOver = true, phoneOnly))
        // Silenced, nothing is routed for the chats again until they close.
        assertEquals(Step.Use(Route.Usual), tracker.change(open = true, talkOver = true, phoneOnly))
        assertEquals(Step.Use(Route.Usual), tracker.change(open = false, talkOver = true, phoneOnly))
        // A new chat on the speaker routes as usual.
        assertEquals(Step.Use(Route.Speaker), tracker.change(open = true, talkOver = true, phoneOnly))
    }

    @Test
    fun aCallHeadsetThatDropsSilencesTheChatEvenWithMusicEarbudsLeft() {
        val tracker = VoiceHeadsetRouting.Tracker()
        assertEquals(Step.Use(Route.Headset), tracker.change(open = true, talkOver = false, callHeadset))
        tracker.held(Route.Headset)
        assertEquals(Step.Silence, tracker.change(open = true, talkOver = false, a2dpOnly))
    }

    @Test
    fun earphonesPluggedInMidChatTakeItFromTheSpeaker() {
        val tracker = VoiceHeadsetRouting.Tracker()
        assertEquals(Step.Use(Route.Speaker), tracker.change(open = true, talkOver = true, phoneOnly))
        tracker.held(Route.Speaker)
        assertEquals(Step.Use(Route.Headset), tracker.change(open = true, talkOver = true, callHeadset))
    }

    @Test
    fun aHeadsetWhoseCallChannelWontOpenIsLeftOnTheUsualRoute() {
        val tracker = VoiceHeadsetRouting.Tracker()
        assertEquals(Step.Use(Route.Headset), tracker.change(open = true, talkOver = true, callHeadset))
        tracker.refused()
        tracker.held(Route.Usual)
        assertEquals(Step.Use(Route.Usual), tracker.change(open = true, talkOver = true, callHeadset))
        // The next chats try again.
        tracker.change(open = false, talkOver = true, callHeadset)
        assertEquals(Step.Use(Route.Headset), tracker.change(open = true, talkOver = true, callHeadset))
    }

    @Test
    fun becomingNoisySilencesOpenChatsOnce() {
        val tracker = VoiceHeadsetRouting.Tracker()
        assertNull(tracker.becomingNoisy(open = false))
        tracker.change(open = true, talkOver = true, a2dpOnly)
        assertEquals(Step.Silence, tracker.becomingNoisy(open = true))
        assertNull(tracker.becomingNoisy(open = true))
    }

    @Test
    fun aLiveCallPlaysInAnyHeadphonesBeforeTheSpeaker() {
        assertEquals(LiveOutput.Headset, VoiceHeadsetRouting.liveOutput(callHeadset = true, callHeadset))
        assertEquals(LiveOutput.Earphones, VoiceHeadsetRouting.liveOutput(callHeadset = false, a2dpOnly))
        assertEquals(LiveOutput.Speaker, VoiceHeadsetRouting.liveOutput(callHeadset = false, phoneOnly))
    }

    @Test
    fun aLiveCallHangsUpWhenWhatItPlaysThroughGoes() {
        assertTrue(VoiceHeadsetRouting.liveLost(LiveOutput.Earphones, callHeadset = false, phoneOnly))
        assertFalse(VoiceHeadsetRouting.liveLost(LiveOutput.Earphones, callHeadset = false, a2dpOnly))
        assertTrue(VoiceHeadsetRouting.liveLost(LiveOutput.Headset, callHeadset = false, a2dpOnly))
        assertFalse(VoiceHeadsetRouting.liveLost(LiveOutput.Speaker, callHeadset = false, phoneOnly))
    }
}
