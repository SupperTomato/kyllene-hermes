package dev.hermeskotlin.wearlink

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Wear3PendantTest {

    private fun packet(index: Int, sub: Int, vararg data: Int) =
        byteArrayOf((index and 0xFF).toByte(), (index shr 8).toByte(), sub.toByte(), *data.map { it.toByte() }.toByteArray())

    @Test
    fun aPacketIsItsNumberItsPartAndItsData() {
        val parsed = Wear3PendantPacket.parse(packet(0x1234, 2, 9, 8, 7))!!
        assertEquals(0x1234, parsed.index)
        assertEquals(2, parsed.sub)
        assertContentEquals(byteArrayOf(9, 8, 7), parsed.data)
        assertNull(Wear3PendantPacket.parse(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun framesComeOutInTheOrderTheyWereSent() {
        val out = mutableListOf<Int>()
        val order = Wear3PendantOrder { out += it.first().toInt() }
        for (i in listOf(0, 2, 1, 3)) order.add(Wear3PendantPacket.parse(packet(i, 0, 10 + i))!!)
        // Each waits until the next shows it's whole; the end lets the last go.
        assertEquals(listOf(10, 11, 12), out)
        order.finish()
        assertEquals(listOf(10, 11, 12, 13), out)
    }

    @Test
    fun aPacketsPartsAreJoinedAndALateDuplicateIsDropped() {
        val out = mutableListOf<List<Byte>>()
        val order = Wear3PendantOrder { out += it.toList() }
        order.add(Wear3PendantPacket.parse(packet(5, 1, 3, 4))!!)
        order.add(Wear3PendantPacket.parse(packet(5, 0, 1, 2))!!)
        order.add(Wear3PendantPacket.parse(packet(6, 0, 5))!!)
        order.add(Wear3PendantPacket.parse(packet(5, 0, 1, 2))!!)
        order.finish()
        assertEquals(listOf(listOf<Byte>(1, 2, 3, 4), listOf<Byte>(5)), out)
    }

    @Test
    fun aMissingPacketIsGivenUpOnAndNumbersWrap() {
        val out = mutableListOf<Int>()
        val order = Wear3PendantOrder(maxWaiting = 3) { out += it.first().toInt() }
        order.add(Wear3PendantPacket.parse(packet(0xFFFE, 0, 1))!!)
        order.add(Wear3PendantPacket.parse(packet(0xFFFF, 0, 2))!!)
        // 0 never comes; 1, 2, 3 and 4 do.
        for (i in 1..4) order.add(Wear3PendantPacket.parse(packet(i, 0, 10 + i))!!)
        order.finish()
        assertEquals(listOf(1, 2, 11, 12, 13, 14), out)
    }

    @Test
    fun theButtonIsPushToTalk() {
        assertEquals(Wear3PendantCapture.Start, wear3PendantCapture(Wear3PendantButton.Pressed, recording = false))
        assertEquals(Wear3PendantCapture.Send, wear3PendantCapture(Wear3PendantButton.Released, recording = true))
        assertEquals(Wear3PendantCapture.Nothing, wear3PendantCapture(Wear3PendantButton.Released, recording = false))
        assertEquals(Wear3PendantCapture.Start, wear3PendantCapture(Wear3PendantButton.SingleTap, recording = false))
        assertEquals(Wear3PendantCapture.Send, wear3PendantCapture(Wear3PendantButton.SingleTap, recording = true))
        assertEquals(Wear3PendantCapture.Cancel, wear3PendantCapture(Wear3PendantButton.DoubleTap, recording = true))
        assertEquals(Wear3PendantButton.Released, Wear3PendantButton.of(byteArrayOf(5, 0, 0, 0)))
        assertNull(Wear3PendantButton.of(byteArrayOf(42)))
    }

    @Test
    fun codecsStatusAndBattery() {
        assertEquals(Wear3PendantCodec.OpusFs320, Wear3PendantCodec.of(21))
        assertEquals(Wear3PendantCodec.Opus, Wear3PendantCodec.of(11))
        assertEquals(8_000, Wear3PendantCodec.of(1)?.sampleRate)
        assertNull(Wear3PendantCodec.of(99))
        assertEquals("STATUS:thinking", Wear3PendantStatus.of(ReplyPhase.Working).message().decodeToString())
        assertEquals(Wear3PendantStatus.Ready, Wear3PendantStatus.of(ReplyPhase.Done))
        assertEquals(87, wear3PendantBattery(byteArrayOf(87)))
        assertNull(wear3PendantBattery(byteArrayOf()))
        assertTrue(Wear3PendantNodes.isPendant(Wear3PendantNodes.of("AA:BB")))
    }

    @Test
    fun textGoesInWritesThatNeverCutACharacter() {
        val text = "Héllo 🙂 wörld"
        val writes = wear3PendantTextWrites(text, maxBytes = 5)
        assertTrue(writes.all { it.size <= 5 })
        assertEquals(text, writes.joinToString("") { it.decodeToString() })
        val long = wear3PendantTextWrites("a".repeat(5_000), maxBytes = 200, maxTotal = 1_000)
        assertTrue(long.sumOf { it.size } <= 1_000)
    }
}
