package dev.hermeskotlin.core.phone

import dev.hermeskotlin.core.phone.InstantCommand.MediaAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InstantCommandsTest {

    @Test
    fun timersInDigitsWordsAndTwoUnits() {
        assertEquals(InstantCommand.Timer(300), parseInstantCommand("Set a timer for 5 minutes"))
        assertEquals(InstantCommand.Timer(300), parseInstantCommand("set a timer for five minutes."))
        assertEquals(InstantCommand.Timer(90), parseInstantCommand("timer for 1 minute and 30 seconds"))
        assertEquals(InstantCommand.Timer(1800), parseInstantCommand("a half an hour timer"))
        assertEquals(InstantCommand.Timer(600, "Pasta"), parseInstantCommand("10 minute timer for Pasta"))
        assertEquals(InstantCommand.Timer(3600), parseInstantCommand("Hey Hermes, please set a timer for an hour"))
        // A day or more isn't a timer the clock app takes.
        assertNull(parseInstantCommand("set a timer for 25 hours"))
    }

    @Test
    fun alarmsWithAndWithoutAmPm() {
        assertEquals(InstantCommand.Alarm(7, 0), parseInstantCommand("alarm at 7"))
        assertEquals(InstantCommand.Alarm(19, 30), parseInstantCommand("Set an alarm for 7:30 pm"))
        assertEquals(InstantCommand.Alarm(0, 15), parseInstantCommand("wake me up at 12.15 am"))
        assertEquals(InstantCommand.Alarm(6, 45), parseInstantCommand("set alarm for 6:45 tomorrow"))
        assertNull(parseInstantCommand("alarm at 25"))
        assertNull(parseInstantCommand("alarm at 14 pm"))
    }

    @Test
    fun remindersBecomeALabelledTimerOrAlarm() {
        assertEquals(InstantCommand.Timer(1200, "take the bread out"), parseInstantCommand("remind me to take the bread out in 20 minutes"))
        assertEquals(InstantCommand.Timer(7200, "call the plumber"), parseInstantCommand("remind me in 2 hours to call the plumber"))
        assertEquals(InstantCommand.Alarm(17, 0, "Leave for the station"), parseInstantCommand("Remind me at 5 pm to Leave for the station"))
        // Nothing to be reminded of: Hermes asks.
        assertNull(parseInstantCommand("remind me in 10 minutes"))
    }

    @Test
    fun stoppingWhatRings() {
        assertEquals(InstantCommand.Dismiss(timer = true), parseInstantCommand("stop the timer"))
        assertEquals(InstantCommand.Dismiss(timer = false), parseInstantCommand("Dismiss my alarm"))
    }

    @Test
    fun flashlightVolumeAndMediaKeys() {
        assertEquals(InstantCommand.Torch(true), parseInstantCommand("Flashlight on"))
        assertEquals(InstantCommand.Torch(false), parseInstantCommand("turn off the torch"))
        assertEquals(InstantCommand.Volume(up = true), parseInstantCommand("volume up"))
        assertEquals(InstantCommand.Volume(up = false), parseInstantCommand("turn the volume down"))
        assertEquals(InstantCommand.Volume(percent = 40), parseInstantCommand("set the volume to 40 percent"))
        assertEquals(InstantCommand.Volume(percent = 100), parseInstantCommand("set volume to 150%"))
        assertEquals(InstantCommand.Volume(mute = true), parseInstantCommand("mute"))
        assertEquals(InstantCommand.Media(MediaAction.Pause), parseInstantCommand("pause the music"))
        assertEquals(InstantCommand.Media(MediaAction.Pause), parseInstantCommand("stop the music"))
        assertEquals(InstantCommand.Media(MediaAction.Play), parseInstantCommand("play"))
        assertEquals(InstantCommand.Media(MediaAction.Next), parseInstantCommand("skip song"))
        assertEquals(InstantCommand.Media(MediaAction.Previous), parseInstantCommand("previous track"))
    }

    @Test
    fun callsKeepTheNameAsSaidAndSkipFiguresOfSpeech() {
        assertEquals(InstantCommand.Call("Mom", number = false), parseInstantCommand("Call Mom"))
        assertEquals(InstantCommand.Call("Sam Rivera", number = false), parseInstantCommand("please call my Sam Rivera"))
        assertEquals(InstantCommand.Call("555 0100", number = true), parseInstantCommand("dial 555 0100"))
        for (phrase in listOf("call it a day", "call me back later", "call me", "ring a bell", "call them tomorrow", "call it off")) {
            assertNull(parseInstantCommand(phrase), phrase)
        }
        // More than a name: Hermes decides.
        assertNull(parseInstantCommand("call the person who fixed the boiler last year"))
    }

    @Test
    fun directionsMusicAndApps() {
        assertEquals(InstantCommand.Navigate("Central Station", walking = false), parseInstantCommand("Navigate to Central Station"))
        assertEquals(InstantCommand.Navigate("the Park", walking = true), parseInstantCommand("walk to the Park"))
        assertEquals(InstantCommand.Navigate("Lyon", walking = false), parseInstantCommand("directions to Lyon by car"))
        assertEquals(InstantCommand.Play("Miles Davis"), parseInstantCommand("play Miles Davis on Spotify"))
        assertEquals(InstantCommand.OpenApp("Spotify"), parseInstantCommand("open Spotify"))
        assertEquals(InstantCommand.OpenApp("Settings"), parseInstantCommand("open the Settings app"))
        for (phrase in listOf("play something", "play it again", "open a new chat", "open the file I sent", "open it", "open the door and the window")) {
            assertNull(parseInstantCommand(phrase), phrase)
        }
    }

    @Test
    fun anythingElseGoesToHermes() {
        for (phrase in listOf(
            "", "   ", "What's the weather tomorrow?", "set a reminder", "Can you summarise my inbox",
            "how long should I set a timer for eggs", "timer", "play", "x".repeat(200),
            "set a timer for 5 minutes\nand tell me a joke",
        )) {
            if (phrase == "play") continue
            assertNull(parseInstantCommand(phrase), phrase)
        }
    }
}
