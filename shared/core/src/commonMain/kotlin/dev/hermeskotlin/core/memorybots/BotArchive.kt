package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.network.HermesJson
import kotlinx.serialization.Serializable

/** Unpacks gzip, refusing more than [limit] bytes out (null then, and for bytes that aren't gzip). */
internal expect fun memoryBotsGunzip(bytes: ByteArray, limit: Int): ByteArray?

internal expect fun memoryBotsGzip(bytes: ByteArray): ByteArray

/** One file or folder in a tar archive: its path, size, kind, and where its data starts. */
data class TarEntry(val path: String, val size: Long, val type: Char, internal val headerAt: Int, internal val dataAt: Int, internal val blocks: Int) {
    val isFile: Boolean get() = type == '0' || type == '\u0000'
    val isDirectory: Boolean get() = type == '5'
}

/** Just enough of ustar/GNU tar to list a profile archive and drop files from it. */
object MemoryBotsTar {
    private const val BLOCK = 512

    fun entries(tar: ByteArray): List<TarEntry> {
        val out = mutableListOf<TarEntry>()
        var at = 0
        var longName: String? = null
        var paxPath: String? = null
        while (at + BLOCK <= tar.size) {
            if ((at until at + BLOCK).all { tar[it] == 0.toByte() }) break
            val name = cString(tar, at, 100)
            val size = octal(tar, at + 124, 12)
            val type = tar[at + 156].toInt().toChar()
            val prefix = if (cString(tar, at + 257, 6).startsWith("ustar")) cString(tar, at + 345, 155) else ""
            val dataAt = at + BLOCK
            val blocks = ((size + BLOCK - 1) / BLOCK).toInt()
            if (dataAt + size > tar.size) break
            when (type) {
                'L' -> longName = tar.copyOfRange(dataAt, dataAt + size.toInt()).decodeToString().trimEnd('\u0000')
                'x' -> paxPath = paxField(tar.copyOfRange(dataAt, dataAt + size.toInt()).decodeToString(), "path")
                'g' -> Unit
                else -> {
                    val path = paxPath ?: longName ?: if (prefix.isNotEmpty()) "$prefix/$name" else name
                    out += TarEntry(path.removePrefix("./"), size, type, at, dataAt, blocks)
                    longName = null
                    paxPath = null
                }
            }
            at = dataAt + blocks * BLOCK
        }
        return out
    }

    /** [tar] without the entries [drop] picks (their long-name and pax headers go with them). */
    fun without(tar: ByteArray, drop: (TarEntry) -> Boolean): ByteArray {
        val kept = mutableListOf<IntRange>()
        var at = 0
        var pending = mutableListOf<IntRange>()
        val entries = entries(tar).associateBy { it.headerAt }
        while (at + BLOCK <= tar.size) {
            if ((at until at + BLOCK).all { tar[it] == 0.toByte() }) break
            val size = octal(tar, at + 124, 12)
            val type = tar[at + 156].toInt().toChar()
            val end = (at + BLOCK + ((size + BLOCK - 1) / BLOCK).toInt() * BLOCK).coerceAtMost(tar.size)
            val range = at until end
            if (type == 'L' || type == 'x') {
                pending += range
            } else {
                val entry = entries[at]
                if (type == 'g' || entry == null || !drop(entry)) {
                    kept += pending
                    kept += range
                }
                pending = mutableListOf()
            }
            at = end
        }
        val out = ByteArray(kept.sumOf { it.last - it.first + 1 } + 2 * BLOCK)
        var to = 0
        for (range in kept) {
            tar.copyInto(out, to, range.first, range.last + 1)
            to += range.last - range.first + 1
        }
        return out
    }

    fun data(tar: ByteArray, entry: TarEntry): ByteArray = tar.copyOfRange(entry.dataAt, (entry.dataAt + entry.size).toInt())

    private fun cString(b: ByteArray, from: Int, len: Int): String {
        var end = from
        while (end < from + len && b[end] != 0.toByte()) end++
        return b.copyOfRange(from, end).decodeToString()
    }

    private fun octal(b: ByteArray, from: Int, len: Int): Long {
        // GNU base-256 for sizes over 8 GB: never in a profile archive, refused as empty.
        if (b[from].toInt() and 0x80 != 0) return 0
        return cString(b, from, len).trim().trim('\u0000').ifEmpty { "0" }.toLongOrNull(8) ?: 0
    }

    private fun paxField(records: String, key: String): String? =
        records.lineSequence().mapNotNull { line -> line.substringAfter(' ', "").takeIf { it.startsWith("$key=") }?.substringAfter('=') }.firstOrNull()
}

/** How a bot looks, carried beside the profile in an exported archive (`kyllene-bot.json`). */
@Serializable
data class BotLookFile(
    val name: String = "",
    val title: String? = null,
    val description: String? = null,
    val color: String? = null,
    val shape: String? = null,
    val app: String = "kyllene",
)

/** What an archive would bring in, shown before anything is created on the gateway. */
data class BotArchiveSummary(
    /** The profile folder at the archive's root: the name the bot gets unless another is given. */
    val root: String?,
    val files: Int,
    val bytes: Long,
    val hasSoul: Boolean,
    val soulPreview: String?,
    val hasConfig: Boolean,
    val skills: List<String>,
    val memoryFiles: List<String>,
    val look: BotLookFile?,
    /** Key and sign-in files found in it (an archive from elsewhere may carry them); the app takes them out. */
    val secretFiles: List<String>,
    /** More than one folder at the root, or none: Hermes refuses such an archive. */
    val malformed: Boolean,
)

/** Reading and cleaning a bot archive (a Hermes profile `.tar.gz`). */
object BotArchives {
    /** The most an archive may unpack to on the phone. */
    const val MAX_UNPACKED = 96 * 1024 * 1024
    const val LOOK_FILE = "kyllene-bot.json"

    /**
     * Files that hold keys, tokens or sign-ins, by name, as Hermes leaves them out of an export (profiles.py's
     * credential list): `.env` and its backups, `auth.json`, OAuth token files, the gateway connections' tokens.
     */
    fun isSecret(path: String): Boolean {
        val name = path.substringAfterLast('/').lowercase()
        val parts = path.lowercase().split('/')
        // `auth/` at the profile's root holds OAuth files (auth/google_oauth.json); a skill may well be named so.
        val rootAuth = parts.size >= 3 && parts[1] == "auth"
        return name == ".env" || name.startsWith(".env.") || name == ".envrc" || name == "auth.json" || name.startsWith("auth.json.") ||
            (name.endsWith(".json") && (name.contains("oauth") || name.contains("_token") || name.contains("tokens") || name.startsWith("token.") || name.startsWith("credential"))) ||
            name.startsWith(".proxy_token") || name.startsWith("gateway-connection") || rootAuth ||
            name.endsWith(".pem") || name == "id_rsa" || name == "id_ed25519"
    }

    fun summary(gz: ByteArray): BotArchiveSummary? {
        val tar = memoryBotsGunzip(gz, MAX_UNPACKED) ?: return null
        val entries = MemoryBotsTar.entries(tar)
        if (entries.isEmpty()) return null
        val roots = entries.map { it.path.substringBefore('/') }.filter { it.isNotEmpty() }.toSet()
        val root = roots.singleOrNull()
        fun inside(e: TarEntry) = if (root != null) e.path.removePrefix("$root/") else e.path
        val files = entries.filter { it.isFile }
        val soul = files.firstOrNull { inside(it) == "SOUL.md" }
        val look = files.firstOrNull { inside(it) == LOOK_FILE }?.let { e ->
            runCatching { HermesJson.decodeFromString(BotLookFile.serializer(), MemoryBotsTar.data(tar, e).decodeToString()) }.getOrNull()
        }
        return BotArchiveSummary(
            root = root,
            files = files.size,
            bytes = files.sumOf { it.size },
            hasSoul = soul != null,
            soulPreview = soul?.let { MemoryBotsTar.data(tar, it).decodeToString().trim().take(400) }?.takeIf { it.isNotEmpty() },
            hasConfig = files.any { inside(it) == "config.yaml" },
            skills = files.map { inside(it) }.filter { it.startsWith("skills/") && it.endsWith("/SKILL.md") }
                .map { it.removeSuffix("/SKILL.md").substringAfterLast('/') }.distinct().sorted(),
            memoryFiles = files.map { inside(it) }.filter { it.startsWith("memories/") && it.endsWith(".md") }.map { it.substringAfterLast('/') }.sorted(),
            look = look,
            secretFiles = files.map { it.path }.filter(::isSecret),
            malformed = roots.size != 1,
        )
    }

    /** [gz] with every key and sign-in file taken out, packed again; the same bytes when there were none. */
    fun withoutSecrets(gz: ByteArray): ByteArray? {
        val tar = memoryBotsGunzip(gz, MAX_UNPACKED) ?: return null
        if (MemoryBotsTar.entries(tar).none { it.isFile && isSecret(it.path) }) return gz
        return memoryBotsGzip(MemoryBotsTar.without(tar) { it.isFile && isSecret(it.path) })
    }

    /** A file name for [profile]'s archive: `<profile>-bot-<yyyymmdd>.tar.gz`. */
    fun fileName(profile: String, date: String): String = "${profile.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "bot" }}-bot-$date.tar.gz"
}
