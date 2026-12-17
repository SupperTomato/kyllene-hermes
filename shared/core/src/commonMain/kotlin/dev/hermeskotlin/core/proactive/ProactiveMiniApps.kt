package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.settings.BlobFile
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.time.Clock

/*
 * Mini-apps: a single-file HTML app the agent wrote in a reply, saved on this device, run full screen in a locked-down
 * WebView (no sign-in, cookies, gateway address or files; network only when allowed for that app) and pinned to the
 * launcher. Remix asks the agent for a change and keeps the earlier versions. Nothing leaves the device but what the
 * app's own bridge sends when the user lets it ask.
 */

/** A single-file HTML app found in a reply: its HTML, and the title and description it gives itself. */
data class ProactiveHtmlApp(val html: String, val title: String, val description: String?)

private val HTML_FENCE = Regex("```(?:html|htm)?[ \\t]*\\n([\\s\\S]*?)\\n```", RegexOption.IGNORE_CASE)
private val TITLE = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
private val DESCRIPTION = Regex("<meta\\s+[^>]*name=[\"']description[\"'][^>]*content=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)

/**
 * The HTML app in [reply], if it holds exactly one whole document (a fenced block, or the reply itself, that starts
 * with `<!doctype html>` or `<html` and closes `</html>`); null otherwise. Snippets aren't apps.
 */
fun proactiveHtmlApp(reply: String): ProactiveHtmlApp? {
    val documents = HTML_FENCE.findAll(reply).map { it.groupValues[1].trim() }.filter(::isDocument).toList()
    val html = when {
        documents.size == 1 -> documents.single()
        documents.isEmpty() && isDocument(reply.trim()) -> reply.trim()
        else -> return null
    }
    if (html.length > MINI_APP_MAX_CHARS) return null
    val title = TITLE.find(html)?.groupValues?.get(1)?.let(::plainHtml)?.takeIf { it.isNotBlank() }?.take(60) ?: "Mini-app"
    val description = DESCRIPTION.find(html)?.groupValues?.get(1)?.let(::plainHtml)?.takeIf { it.isNotBlank() }?.take(200)
    return ProactiveHtmlApp(html, title, description)
}

private fun isDocument(text: String): Boolean {
    val start = text.trimStart().take(60).lowercase()
    return (start.startsWith("<!doctype html") || start.startsWith("<html")) && text.trimEnd().lowercase().endsWith("</html>")
}

private fun plainHtml(text: String): String = text.replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&lt;", "<")
    .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").squeezed()

/** The largest app kept: a WebView loads it from a string. */
const val MINI_APP_MAX_CHARS = 1_000_000

/** A saved mini-app: its versions (newest last), whether it may use the network, and whether it may ask the agent yet. */
@Serializable
data class ProactiveMiniApp(
    val id: String,
    val title: String,
    val description: String? = null,
    /** Epoch ms of each version, oldest first; the HTML of version `i` is in file `<id>.<i>.html`. */
    val versions: List<Long> = emptyList(),
    /** The version that runs; the newest unless the user went back to an earlier one. */
    val current: Int = 0,
    /** The app may reach the network; off unless the user allows it for this app. */
    val network: Boolean = false,
    /** The user said yes, once, to this app asking the agent things. */
    val askAllowed: Boolean = false,
    /** Where it came from: the gateway, profile and chat, for Remix to go back to. */
    val gateway: String? = null,
    val profile: String? = null,
    val sessionId: String? = null,
    val pinned: Boolean = false,
)

/** The saved mini-apps: an index in the device's store, each version's HTML in a file of its own. */
class ProactiveMiniAppStore(
    private val kv: KeyValueStore,
    private val file: (String) -> BlobFile,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(ProactiveMiniApp.serializer())
    private val _apps = MutableStateFlow<List<ProactiveMiniApp>?>(null)

    /** The apps, newest first; null until read. */
    val apps: StateFlow<List<ProactiveMiniApp>?> = _apps.asStateFlow()

    private suspend fun index(): List<ProactiveMiniApp> =
        _apps.value ?: kv.get(KEY)?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty().also { _apps.value = it }

    private suspend fun save(apps: List<ProactiveMiniApp>) {
        kv.put(KEY, json.encodeToString(serializer, apps))
        _apps.value = apps
    }

    suspend fun load(): List<ProactiveMiniApp> = lock.withLock { index() }

    suspend fun get(id: String): ProactiveMiniApp? = lock.withLock { index().firstOrNull { it.id == id } }

    /** The HTML [app] runs (its current version, or [version]). */
    suspend fun html(app: ProactiveMiniApp, version: Int = app.current): String? =
        file(fileName(app.id, version)).read()?.decodeToString()

    /** Saves [found] as a new app; one already saved with the same HTML is given back as it is. */
    suspend fun add(found: ProactiveHtmlApp, gateway: String?, profile: String?, sessionId: String?): ProactiveMiniApp = lock.withLock {
        val apps = index()
        for (app in apps) if (file(fileName(app.id, app.versions.lastIndex)).read()?.decodeToString() == found.html) return app
        val at = now()
        val id = "app" + at.toString(36) + (apps.size % 36).toString(36)
        file(fileName(id, 0)).write(found.html.encodeToByteArray())
        val app = ProactiveMiniApp(id, found.title, found.description, listOf(at), 0, gateway = gateway, profile = profile, sessionId = sessionId)
        save(listOf(app) + apps)
        app
    }

    /** Keeps [html] as [id]'s newest version (a remix), which then runs. */
    suspend fun addVersion(id: String, html: String): ProactiveMiniApp? = lock.withLock {
        val apps = index()
        val app = apps.firstOrNull { it.id == id } ?: return null
        // The same HTML again is no new version.
        if (file(fileName(id, app.versions.lastIndex)).read()?.decodeToString() == html) return app
        val version = app.versions.size
        file(fileName(id, version)).write(html.encodeToByteArray())
        val next = app.copy(versions = app.versions + now(), current = version)
        save(apps.map { if (it.id == id) next else it })
        next
    }

    suspend fun update(id: String, change: (ProactiveMiniApp) -> ProactiveMiniApp): ProactiveMiniApp? = lock.withLock {
        val apps = index()
        val app = apps.firstOrNull { it.id == id } ?: return null
        val next = change(app)
        save(apps.map { if (it.id == id) next else it })
        next
    }

    suspend fun delete(id: String): Unit = lock.withLock {
        val apps = index()
        val app = apps.firstOrNull { it.id == id } ?: return
        app.versions.indices.forEach { file(fileName(id, it)).delete() }
        save(apps.filterNot { it.id == id })
    }

    private companion object {
        const val KEY = "proactive.miniApps"
        fun fileName(id: String, version: Int) = "$id.$version.html"
    }
}

/** The words Remix sends to the agent: the change asked for, and the app as it is. */
fun proactiveRemixPrompt(title: String, change: String, html: String): String = buildString {
    append("Please change my mini-app \"").append(title).append("\": ").append(change.trim()).append("\n\n")
    append("Answer with the whole new single-file HTML app (inline CSS and JS, no outside files) in one ```html block.\n\n")
    append("```html\n").append(html).append("\n```")
}

/** What the app's script may ask of the phone; everything else is refused. */
enum class ProactiveBridgeCall { Ask, Speak, Toast, Vibrate }

/** The longest buzz an app may ask for, in ms, and the longest text it may speak or show. */
const val MINI_APP_MAX_VIBRATE_MS = 2_000L
const val MINI_APP_MAX_TEXT = 2_000
