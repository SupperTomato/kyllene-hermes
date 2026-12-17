package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.network.HermesJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Raw deflate [data] inflated, failing once the output would pass [maxBytes] (a zip bomb stops there instead of
 * filling memory).
 */
internal expect fun appearance3InflateRaw(data: ByteArray, maxBytes: Int): ByteArray

/** A VSIX that can't be read: not a zip, no manifest, or a part over the limits. */
class Appearance3VsixException(message: String) : Exception(message)

/** One colour theme an extension contributes: its [label], its `uiTheme`, and the theme file's text. */
data class Appearance3VsixTheme(val label: String, val uiTheme: String?, val contents: String)

/**
 * The colour themes inside a `.vsix` (a zip), read in memory, as Hermes Desktop's bridge reads them
 * (electron/vscode-marketplace.ts, MIT, Nous Research): the central directory, then `extension/package.json`, then each
 * file its `contributes.themes` names. Nothing is written to disk and nothing but those JSON files is read: no script of
 * the extension is ever kept or run. A theme path that climbs out of the extension (`..`) is skipped; each file is
 * capped at [MAX_ENTRY] inflated and all of them together at [MAX_TOTAL], and at most [MAX_THEMES] are tried.
 */
object Appearance3Vsix {
    const val MAX_VSIX = 20 * 1024 * 1024
    const val MAX_ENTRY = 4 * 1024 * 1024
    const val MAX_TOTAL = 16 * 1024 * 1024
    const val MAX_THEMES = 64

    private class Entry(val method: Int, val compressedSize: Int, val localOffset: Int)

    fun themes(vsix: ByteArray): List<Appearance3VsixTheme> {
        if (vsix.size > MAX_VSIX) throw Appearance3VsixException("The extension is larger than ${MAX_VSIX / 1024 / 1024} MB.")
        val entries = centralDirectory(vsix)
        val manifest = entries["extension/package.json"] ?: throw Appearance3VsixException("The extension has no manifest.")
        val manifestBytes = extract(vsix, manifest, MAX_ENTRY)
        var remaining = MAX_TOTAL - manifestBytes.size
        val pkg = runCatching { HermesJson.parseToJsonElement(appearance3StripJsonc(manifestBytes.decodeToString())) as? JsonObject }
            .getOrNull() ?: throw Appearance3VsixException("The extension's manifest can't be read.")
        val contributed = ((pkg["contributes"] as? JsonObject)?.get("themes") as? JsonArray).orEmpty()
        val fallback = pkg.str("displayName") ?: pkg.str("name") ?: "VS Code theme"
        val out = mutableListOf<Appearance3VsixTheme>()
        var attempts = 0
        for (item in contributed) {
            if (attempts >= MAX_THEMES || remaining <= 0) break
            val obj = item as? JsonObject ?: continue
            val name = themeEntryName(obj.str("path") ?: continue) ?: continue
            val entry = entries[name] ?: continue
            // Attempts, not successes, and a failure costs its whole cap: one bomb listed many times stops early.
            attempts++
            val cap = minOf(MAX_ENTRY, remaining)
            val bytes = runCatching { extract(vsix, entry, cap) }.getOrNull()
            if (bytes == null) {
                remaining -= cap
                continue
            }
            remaining -= bytes.size
            out += Appearance3VsixTheme(obj.str("label") ?: obj.str("id") ?: fallback, obj.str("uiTheme"), bytes.decodeToString())
        }
        return out
    }

    /**
     * The zip entry for a manifest's theme path (`./themes/x.json` → `extension/themes/x.json`); null for a path that
     * leaves the extension's folder or isn't a JSON file.
     */
    fun themeEntryName(path: String): String? {
        val clean = path.trim().replace('\\', '/').removePrefix("./").trimStart('/')
        val parts = clean.split('/')
        if (clean.isEmpty() || parts.any { it == ".." || it == "." || it.isEmpty() }) return null
        if (!clean.endsWith(".json", ignoreCase = true)) return null
        return "extension/$clean"
    }

    private fun centralDirectory(buf: ByteArray): Map<String, Entry> {
        var eocd = -1
        var i = buf.size - 22
        // The comment that may follow is at most 64 KB.
        val lowest = maxOf(0, buf.size - 22 - 65_535)
        while (i >= lowest) {
            if (u32(buf, i) == 0x06054b50L) { eocd = i; break }
            i--
        }
        if (eocd < 0) throw Appearance3VsixException("The download isn't a VSIX package.")
        val count = u16(buf, eocd + 10)
        var offset = u32(buf, eocd + 16).toInt()
        val entries = mutableMapOf<String, Entry>()
        repeat(count) {
            if (offset < 0 || offset + 46 > buf.size || u32(buf, offset) != 0x02014b50L) return entries
            val method = u16(buf, offset + 10)
            val compressed = u32(buf, offset + 20)
            val nameLen = u16(buf, offset + 28)
            val extraLen = u16(buf, offset + 30)
            val commentLen = u16(buf, offset + 32)
            val local = u32(buf, offset + 42)
            if (offset + 46 + nameLen > buf.size) return entries
            val name = buf.decodeToString(offset + 46, offset + 46 + nameLen)
            if (compressed <= Int.MAX_VALUE && local <= Int.MAX_VALUE) entries[name] = Entry(method, compressed.toInt(), local.toInt())
            offset += 46 + nameLen + extraLen + commentLen
        }
        return entries
    }

    private fun extract(buf: ByteArray, entry: Entry, maxBytes: Int): ByteArray {
        val at = entry.localOffset
        if (at < 0 || at + 30 > buf.size || u32(buf, at) != 0x04034b50L) throw Appearance3VsixException("The package is damaged.")
        val start = at + 30 + u16(buf, at + 26) + u16(buf, at + 28)
        val end = start + entry.compressedSize
        if (start > buf.size || end > buf.size || end < start) throw Appearance3VsixException("The package is damaged.")
        val data = buf.copyOfRange(start, end)
        return when (entry.method) {
            0 -> if (data.size > maxBytes) throw Appearance3VsixException("A file in the package is too large.") else data
            8 -> appearance3InflateRaw(data, maxBytes)
            else -> throw Appearance3VsixException("The package uses a compression this app can't read.")
        }
    }

    private fun u16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)
    private fun u32(b: ByteArray, at: Int): Long = (u16(b, at).toLong()) or (u16(b, at + 2).toLong() shl 16)

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}
