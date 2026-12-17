package dev.hermeskotlin.core.phone.tools3

import kotlinx.serialization.json.JsonObject

/** `phone_screen_record`: [seconds] of the screen, put on the gateway for the agent unless [send] is false. */
data class PhoneScreenRecordRequest(val seconds: Int = 10, val send: Boolean = true)

fun parseScreenRecordArgs(args: JsonObject): PhoneScreenRecordRequest =
    PhoneScreenRecordRequest(args.tools3IntIn("seconds", 1..MAX_SCREEN_SECONDS, 10), args.tools3Boolean("send") ?: true)

const val MAX_SCREEN_SECONDS = 30
