// Ported from 0-CYBERDYNE-SYSTEMS-0/hermes-bots @f29cfd08dd7c332d2337c88df591f237a2fe89d9 (MIT,
// Copyright (c) 2026 0-CYBERDYNE-SYSTEMS-0), app/src/main/java/ai/hermes/bots/ui/avatar/blobatar/BlobatarHash.kt, itself
// a port of Blobatar generation 2's src/hash.ts. Changes: common Kotlin (UTF-8 encoding, unsigned arithmetic); seeds
// are trimmed and lower-cased but not NFC-normalised (bot names are slugs, so they never differ by it).
package dev.hermeskotlin.ui.bots.blobatar

private const val STREAM_SEPARATOR: Byte = 0xff.toByte()

internal fun normalizeBlobatarSeed(seed: String): String = seed.trim().lowercase()

internal fun blobatarSeedState(seed: String, normalize: Boolean = true): Int {
    val value = if (normalize) normalizeBlobatarSeed(seed) else seed
    return feed(1_779_033_703 xor value.length, value.encodeToByteArray())
}

internal fun blobatarStream(state: Int, key: String): Double {
    val keyed = feed(feed(state, byteArrayOf(STREAM_SEPARATOR)), key.encodeToByteArray())
    return finalize(keyed).toUInt().toLong().toDouble() / 4_294_967_296.0
}

private fun feed(initial: Int, bytes: ByteArray): Int {
    var hash = initial
    for (byte in bytes) {
        hash = (hash xor (byte.toInt() and 0xff)) * -862_048_943
        hash = hash.rotl(13)
    }
    return hash
}

private fun finalize(initial: Int): Int {
    var hash = (initial xor (initial ushr 16)) * -2_048_144_789
    hash = (hash xor (hash ushr 13)) * -1_028_477_387
    return hash xor (hash ushr 16)
}

private fun Int.rotl(distance: Int): Int = (this shl distance) or (this ushr (32 - distance))
