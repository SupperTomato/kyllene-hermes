package dev.hermeskotlin.core.replycards

/**
 * Video links in a reply (YouTube, Vimeo, or a video file), for showing as cards that play on a tap: at most [MAX],
 * outside fenced code, each with its start time (`t=1m30s`, `t=90`, `start=90`, `#t=90`). Scanned once with a single
 * character-class pattern for addresses: linear, no nested repetition.
 */
object ReplyVideoLinks {
    const val MAX = 3

    enum class Site { YouTube, Vimeo, File }

    data class Video(val url: String, val site: Site, val id: String, val startSeconds: Int) {
        /** The page that plays it: YouTube's no-cookie player, Vimeo's player, or the file itself. */
        val embedUrl: String
            get() = when (site) {
                Site.YouTube -> "https://www.youtube-nocookie.com/embed/$id?autoplay=1&playsinline=1&rel=0" + if (startSeconds > 0) "&start=$startSeconds" else ""
                Site.Vimeo -> "https://player.vimeo.com/video/$id?autoplay=1" + if (startSeconds > 0) "#t=${startSeconds}s" else ""
                Site.File -> url
            }
    }

    private val URL = Regex("""https?://[^\s<>()\[\]"'`]+""")
    private val FILE_EXTENSIONS = setOf("mp4", "webm", "mov", "m4v", "ogv")

    /** The reply's video links, first [MAX], each address once. */
    fun find(reply: String): List<Video> {
        if ("http" !in reply) return emptyList()
        val out = ArrayList<Video>()
        val seen = HashSet<String>()
        var inFence = false
        for (line in reply.lineSequence()) {
            val t = line.trimStart()
            if (t.startsWith("```") || t.startsWith("~~~")) { inFence = !inFence; continue }
            if (inFence || "http" !in line) continue
            for (m in URL.findAll(line)) {
                val url = m.value.trimEnd('.', ',', ';', ':', '!', '?', '*', '_')
                val video = parse(url) ?: continue
                if (seen.add(video.site.name + video.id)) out += video
                if (out.size >= MAX) return out
            }
        }
        return out
    }

    /** [url] as a video, or null. */
    fun parse(url: String): Video? {
        if (url.length > 2048) return null
        val schemeless = url.substringAfter("://")
        val host = schemeless.substringBefore('/').substringBefore('?').substringBefore('#').lowercase().removePrefix("www.").removePrefix("m.")
        val path = schemeless.substringAfter('/', "").substringBefore('?').substringBefore('#')
        val query = url.substringAfter('?', "").substringBefore('#')
        val fragment = url.substringAfter('#', "")
        fun param(name: String) = query.split('&').firstOrNull { it.startsWith("$name=") }?.substringAfter('=')
        val start = startSeconds(param("t") ?: param("start") ?: fragment.removePrefix("t=").takeIf { fragment.startsWith("t=") })
        return when {
            host == "youtube.com" || host == "music.youtube.com" || host == "youtube-nocookie.com" -> {
                val id = when {
                    path == "watch" -> param("v")
                    path.startsWith("shorts/") || path.startsWith("embed/") || path.startsWith("live/") || path.startsWith("v/") -> path.substringAfter('/').substringBefore('/')
                    else -> null
                }
                id?.takeIf(::youTubeId)?.let { Video(url, Site.YouTube, it, start) }
            }
            host == "youtu.be" -> path.substringBefore('/').takeIf(::youTubeId)?.let { Video(url, Site.YouTube, it, start) }
            host == "vimeo.com" || host == "player.vimeo.com" -> path.split('/').lastOrNull { it.isNotEmpty() && it.all(Char::isDigit) && it.length <= 12 }?.let { Video(url, Site.Vimeo, it, start) }
            path.substringAfterLast('.', "").lowercase() in FILE_EXTENSIONS -> Video(url, Site.File, url, start)
            else -> null
        }
    }

    private fun youTubeId(id: String): Boolean = id.length == 11 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    /** `90`, `90s`, `1m30s`, `1h2m3s`, `01:30`; 0 when absent or unreadable. */
    fun startSeconds(value: String?): Int {
        val v = value?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it.length <= 16 } ?: return 0
        v.toIntOrNull()?.let { return it.coerceAtLeast(0) }
        if (':' in v) {
            val parts = v.split(':').map { it.toIntOrNull() ?: return 0 }
            return parts.fold(0) { acc, p -> acc * 60 + p }
        }
        var total = 0
        var number = 0
        var any = false
        for (c in v) {
            when {
                c.isDigit() -> { number = number * 10 + (c - '0'); any = true }
                c == 'h' -> { total += number * 3600; number = 0 }
                c == 'm' -> { total += number * 60; number = 0 }
                c == 's' -> { total += number; number = 0 }
                else -> return 0
            }
        }
        return if (any) total + number else 0
    }

    /** `1:30`, `1:02:03`. */
    fun clock(seconds: Int): String {
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        val s = seconds % 60
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}" else "$m:${s.toString().padStart(2, '0')}"
    }

    /** The page the player shows: the site's player in a frame, or a `<video>` for a file; nothing else. */
    fun playerPage(video: Video): String {
        val src = video.embedUrl.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
        val body = if (video.site == Site.File) "<video src=\"$src\" controls autoplay playsinline></video>"
        else "<iframe src=\"$src\" allow=\"autoplay; encrypted-media; picture-in-picture; fullscreen\" allowfullscreen referrerpolicy=\"strict-origin-when-cross-origin\"></iframe>"
        return "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<style>html,body{margin:0;height:100%;background:#000}iframe,video{display:block;width:100%;height:100%;border:0}</style></head>" +
            "<body>$body</body></html>"
    }
}
