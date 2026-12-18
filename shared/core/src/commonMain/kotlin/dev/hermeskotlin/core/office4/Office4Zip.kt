package dev.hermeskotlin.core.office4

/**
 * A zip archive written in memory, every entry stored as it is (no compression), which every Office reader and
 * LibreOffice accept: Word, Excel and PowerPoint files are zips of XML parts. Plain Kotlin, so it runs on the phone and
 * the desktop alike; entries keep the order they were added in, and `[Content_Types].xml` goes first as OOXML asks.
 */
class Office4Zip {
    private class Entry(val name: ByteArray, val data: ByteArray, val crc: Int, val offset: Int)

    private val out = Office4Bytes()
    private val entries = mutableListOf<Entry>()

    /** Adds [name] (a forward-slash path inside the archive) holding [text] as UTF-8. */
    fun add(name: String, text: String) = add(name, text.encodeToByteArray())

    fun add(name: String, data: ByteArray) {
        require(entries.none { it.name.decodeToString() == name }) { "duplicate zip entry $name" }
        val nameBytes = name.encodeToByteArray()
        val crc = office4Crc32(data)
        val entry = Entry(nameBytes, data, crc, out.size)
        out.int(0x04034b50)
        out.short(20) // version needed: 2.0
        out.short(0x0800) // UTF-8 names
        out.short(0) // stored
        out.short(DOS_TIME)
        out.short(DOS_DATE)
        out.int(crc)
        out.int(data.size)
        out.int(data.size)
        out.short(nameBytes.size)
        out.short(0)
        out.bytes(nameBytes)
        out.bytes(data)
        entries += entry
    }

    /** The finished archive: the entries, then the central directory and its end record. */
    fun bytes(): ByteArray {
        val directoryAt = out.size
        for (e in entries) {
            out.int(0x02014b50)
            out.short(20) // made by
            out.short(20) // needed
            out.short(0x0800)
            out.short(0)
            out.short(DOS_TIME)
            out.short(DOS_DATE)
            out.int(e.crc)
            out.int(e.data.size)
            out.int(e.data.size)
            out.short(e.name.size)
            out.short(0) // extra
            out.short(0) // comment
            out.short(0) // disk
            out.short(0) // internal attributes
            out.int(0) // external attributes
            out.int(e.offset)
            out.bytes(e.name)
        }
        val directorySize = out.size - directoryAt
        out.int(0x06054b50)
        out.short(0)
        out.short(0)
        out.short(entries.size)
        out.short(entries.size)
        out.int(directorySize)
        out.int(directoryAt)
        out.short(0)
        return out.toByteArray()
    }

    private companion object {
        // 1 January 2026, noon: a fixed stamp, so the same reply always makes the same bytes.
        const val DOS_TIME = (12 shl 11)
        const val DOS_DATE = ((2026 - 1980) shl 9) or (1 shl 5) or 1
    }
}

/** A growing little-endian byte buffer. */
internal class Office4Bytes {
    private var buf = ByteArray(4096)
    var size = 0
        private set

    private fun room(n: Int) {
        if (size + n <= buf.size) return
        var cap = buf.size * 2
        while (cap < size + n) cap *= 2
        buf = buf.copyOf(cap)
    }

    fun byte(v: Int) {
        room(1)
        buf[size++] = v.toByte()
    }

    fun short(v: Int) {
        byte(v and 0xFF)
        byte((v ushr 8) and 0xFF)
    }

    fun int(v: Int) {
        short(v and 0xFFFF)
        short((v ushr 16) and 0xFFFF)
    }

    fun bytes(b: ByteArray) {
        room(b.size)
        b.copyInto(buf, size)
        size += b.size
    }

    fun toByteArray(): ByteArray = buf.copyOf(size)
}

private val CRC_TABLE = IntArray(256) { n ->
    var c = n
    repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
    c
}

/** The zip format's CRC-32 of [data]. */
fun office4Crc32(data: ByteArray): Int {
    var c = -1
    for (b in data) c = CRC_TABLE[(c xor b.toInt()) and 0xFF] xor (c ushr 8)
    return c.inv()
}

/** [text] safe inside XML text or an attribute: the five special characters escaped, characters XML forbids dropped. */
fun office4Xml(text: String): String {
    val sb = StringBuilder(text.length + 16)
    for (ch in text) {
        when (ch) {
            '&' -> sb.append("&amp;")
            '<' -> sb.append("&lt;")
            '>' -> sb.append("&gt;")
            '"' -> sb.append("&quot;")
            '\'' -> sb.append("&apos;")
            '\t', '\n', '\r' -> sb.append(ch)
            else -> if (ch.code >= 0x20 && ch.code != 0xFFFE && ch.code != 0xFFFF) sb.append(ch)
        }
    }
    return sb.toString()
}
