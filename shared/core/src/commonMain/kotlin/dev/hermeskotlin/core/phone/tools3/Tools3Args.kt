package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.PhoneToolException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/* The agent's arguments for the round-3 phone tools: null when left out, a PhoneToolException when of the wrong kind. */

/** [name] as text; null when left out. */
fun JsonObject.tools3String(name: String): String? {
    val value = get(name)
    if (value == null || value == JsonNull) return null
    if (value !is JsonPrimitive || !value.isString) throw PhoneToolException("$name must be a string.")
    return value.content
}

/** [name] as a whole number; null when left out. */
fun JsonObject.tools3Int(name: String): Int? {
    val value = get(name)
    if (value == null || value == JsonNull) return null
    if (value !is JsonPrimitive || value.isString) throw PhoneToolException("$name must be a whole number.")
    return value.content.toIntOrNull() ?: value.content.toDoubleOrNull()?.takeIf { it % 1.0 == 0.0 && it in -1e9..1e9 }?.toInt()
        ?: throw PhoneToolException("$name must be a whole number.")
}

/** [name] as true or false; null when left out. */
fun JsonObject.tools3Boolean(name: String): Boolean? {
    val value = get(name)
    if (value == null || value == JsonNull) return null
    if (value !is JsonPrimitive || value.isString) throw PhoneToolException("$name must be true or false.")
    return value.content.toBooleanStrictOrNull() ?: throw PhoneToolException("$name must be true or false.")
}

/** [name] as a whole number in [range], or [default] when left out. */
fun JsonObject.tools3IntIn(name: String, range: IntRange, default: Int): Int {
    val value = tools3Int(name) ?: return default
    if (value !in range) throw PhoneToolException("$name is ${range.first} to ${range.last}.")
    return value
}
