package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.PhoneToolException
import kotlinx.serialization.json.JsonObject

/** `phone_media`: the media key pressed for whatever plays now. */
enum class PhoneMediaAction(val wire: String) {
    Play("play"), Pause("pause"), Toggle("toggle"), Next("next"), Previous("previous"), Stop("stop"), Status("status");

    companion object {
        fun of(wire: String): PhoneMediaAction? = entries.firstOrNull { it.wire == wire }
    }
}

/** The agent's `action`; toggle when left out (the headset button's own press). */
fun parseMediaArgs(args: JsonObject): PhoneMediaAction {
    val wire = args.tools3String("action")?.trim()?.lowercase() ?: return PhoneMediaAction.Toggle
    return PhoneMediaAction.of(wire)
        ?: throw PhoneToolException("action is play, pause, toggle, next, previous, stop or status.")
}
