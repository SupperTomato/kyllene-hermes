package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.gateway.GatewayUrl
import kotlin.test.Test
import kotlin.test.assertEquals

class TypedInputsTest {

    @Test
    fun everyListenerHearsOfATypedMessageUntilItStops() {
        val heard = mutableListOf<GatewayUrl?>()
        val gateway = GatewayUrl.parse("https://hermes.example.ts.net")
        val stop = TypedInputs.listen { heard += it }

        TypedInputs.sent(gateway)
        TypedInputs.sent(null)
        stop()
        TypedInputs.sent(gateway)

        assertEquals(listOf(gateway, null), heard)
    }

    /** One listener that throws doesn't keep the rest from hearing. */
    @Test
    fun aListenerThatThrowsDoesntStopTheOthers() {
        var heard = 0
        val a = TypedInputs.listen { error("broken") }
        val b = TypedInputs.listen { heard++ }
        TypedInputs.sent(null)
        a()
        b()
        assertEquals(1, heard)
    }
}
