package dev.hermeskotlin.core.phonecontrol4

import dev.hermeskotlin.core.phone.PhoneToolException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One way to the screen: Luna's accessibility service, or Shizuku. Each throws [PhoneToolException] for what fails. */
interface ControlBackend {
    val way: ControlWay

    /** The screen now: the app in front, its things (password fields left out), whether its window is secure. */
    suspend fun screen(): ControlScreenState

    /** The app whose window is under [x],[y], when it can tell (the shade or a dialog over the app in front). */
    suspend fun appAt(screen: ControlScreenState, x: Float, y: Float): String? = PhoneControl4Screen.nodeAt(screen.nodes, x, y)?.app ?: screen.app

    suspend fun tap(x: Float, y: Float, long: Boolean): Boolean

    suspend fun swipe(x: Float, y: Float, x2: Float, y2: Float, ms: Int): Boolean

    suspend fun scroll(direction: ControlDirection, x: Float?, y: Float?, screen: ControlScreenState): Boolean

    /** [text] into the focused field; [replaces] says whether it replaced the field's text or went in at the cursor. */
    suspend fun type(text: String): Boolean

    val replaces: Boolean

    suspend fun key(key: ControlKey): Boolean

    suspend fun wake()

    /** A screenshot put on the gateway: its path there, and the screenshot's size over the screen's. */
    suspend fun screenshot(): Pair<String, Float>
}

/** What the runner needs of the phone around the backend: asking the user, the lock, Settings. */
interface ControlHost {
    /** The way to the screen to use now, or a [PhoneToolException] saying what to turn on. */
    fun backend(): ControlBackend

    fun settings(): PhoneControl4Settings

    /** Luna's own package: its windows are never touched. */
    val lunaApp: String

    /** Whether the phone is locked (or its screen off). */
    fun locked(): Boolean

    /** Asks the user to let the agent control the screen for [minutes] through [way]; throws when they don't. */
    suspend fun askSession(minutes: Int, way: ControlWay)

    /** Asks again before a [risk]y step ([what] it does, in [app]); throws when the user doesn't allow it. */
    suspend fun askRisk(risk: ControlRisk, what: String, app: String?)
}

/**
 * `phone_control`: runs the agent's steps in a session the user allowed. Before any step runs: the phone must be
 * unlocked, the chat must have a session (asked for when it hasn't), and each step checks the app it would touch
 * ([PhoneControl4Guard.refusal]) and asks again when it would send, pay, delete or install. A session ended while the
 * steps run (Stop, a lock, its time) stops the rest.
 */
class PhoneControl4Runner(private val host: ControlHost, private val sessions: PhoneControl4Sessions) {

    suspend fun run(args: JsonObject, chat: String): JsonObject {
        val request = parsePhoneControlArgs(args)
        if (request.end) {
            val had = sessions.current(chat) != null
            if (had) sessions.end(ControlEnd.Agent)
            return buildJsonObject {
                put("ended", had)
                put("note", if (had) "Screen control ended; the next step asks the user again." else "No control session was running for this chat.")
            }
        }
        if (host.locked()) {
            sessions.end(ControlEnd.Locked)
            throw PhoneToolException(LOCKED)
        }
        val backend = host.backend()
        var session = sessions.current(chat)?.takeIf { it.way == backend.way }
        if (session == null) {
            val minutes = host.settings().minutes
            host.askSession(minutes, backend.way)
            // The user may have locked the phone or turned control off while the question waited.
            if (host.locked()) throw PhoneToolException(LOCKED)
            session = sessions.start(chat, backend.way, minutes)
        }
        val results = ArrayList<JsonObject>()
        var stopped: String? = null
        for (step in request.steps) {
            if (sessions.current(chat)?.id != session.id) {
                stopped = when (sessions.ended.value) {
                    ControlEnd.Locked -> LOCKED
                    ControlEnd.TimeUp -> "The control session's time ran out; the next call asks the user again."
                    ControlEnd.Stopped -> "The user pressed Stop: screen control ended. Don't start it again unless they ask."
                    else -> "Screen control ended."
                }
                break
            }
            if (host.locked()) {
                sessions.end(ControlEnd.Locked, session.id)
                stopped = LOCKED
                break
            }
            try {
                results += runStep(step, backend)
            } catch (e: PhoneToolException) {
                // Steps done stay done: say which one failed and why, and stop there.
                if (results.isEmpty() && request.steps.size == 1) throw e
                results += buildJsonObject {
                    put("step", step.name)
                    put("error", e.message.orEmpty())
                }
                stopped = "Stopped at step ${results.size}: ${e.message}"
                break
            }
            sessions.stepped(session)
        }
        val left = sessions.remainingMs()
        return buildJsonObject {
            put("way", if (backend.way == ControlWay.Accessibility) "accessibility" else "shizuku")
            if (results.size == 1 && request.steps.size == 1) {
                for ((k, v) in results.single()) put(k, v)
            } else {
                put("steps", JsonArray(results))
            }
            stopped?.let { put("stopped", it) }
            if (left > 0) put("session_seconds_left", left / 1000)
        }
    }

    private suspend fun runStep(step: ControlStep, backend: ControlBackend): JsonObject = when (step) {
        is ControlStep.Read -> read(step, backend)
        is ControlStep.Wait -> {
            delay(step.ms.toLong())
            buildJsonObject { put("step", "wait"); put("ms", step.ms) }
        }
        ControlStep.Wake -> {
            backend.wake()
            buildJsonObject { put("step", "wake"); put("note", "The screen is on. A locked phone ends control: only its owner unlocks it.") }
        }
        ControlStep.Screenshot -> screenshot(backend)
        is ControlStep.Key -> if (step.key == ControlKey.Enter) act(step, backend) else {
            // Home, Back, Recents and the shade move between apps: they're allowed wherever the agent is, so it can always leave.
            val ok = backend.key(step.key)
            buildJsonObject { put("step", step.name); put("did", ok) }
        }
        else -> act(step, backend)
    }

    private suspend fun read(step: ControlStep.Read, backend: ControlBackend): JsonObject {
        val screen = backend.screen()
        val refusal = PhoneControl4Guard.refusal(screen.app, host.lunaApp, host.settings().blockedApps, screen.secure)
        return buildJsonObject {
            put("step", "read")
            put("app", screen.app ?: "unknown")
            if (refusal != null) {
                put("refused", PhoneControl4Guard.explain(refusal, screen.app))
                put("note", "Nothing of this window is read. Use home or back to leave it.")
            } else {
                val (lines, cut) = PhoneControl4Screen.lines(screen.nodes, step.limit)
                put("lines", JsonArray(lines.map(::JsonPrimitive)))
                put("truncated", cut)
                if (lines.isEmpty()) put("note", "Nothing on this screen says anything; a screenshot, if allowed, may show more.")
            }
        }
    }

    private suspend fun screenshot(backend: ControlBackend): JsonObject {
        if (!host.settings().screenshots) {
            throw PhoneToolException("The user hasn't allowed screenshots (Settings › Phone › Screen control); read the screen instead.")
        }
        val screen = backend.screen()
        PhoneControl4Guard.refusal(screen.app, host.lunaApp, host.settings().blockedApps, screen.secure)?.let {
            throw PhoneToolException(PhoneControl4Guard.explain(it, screen.app))
        }
        val (path, scale) = backend.screenshot()
        return buildJsonObject {
            put("step", "screenshot")
            put("path", path)
            put("scale", scale)
            put("note", "The screenshot is on the gateway at path. A point in it is (x / scale, y / scale) on the screen.")
        }
    }

    private suspend fun act(step: ControlStep, backend: ControlBackend): JsonObject {
        val screen = backend.screen()
        val settings = host.settings()
        // Where the step lands, and on what.
        var x: Float? = null
        var y: Float? = null
        var target: String? = null
        when (step) {
            is ControlStep.Tap -> if (step.text != null && (step.x == null || step.y == null)) {
                val node = PhoneControl4Screen.findByText(screen.nodes, step.text)
                    ?: throw PhoneToolException("Nothing on the screen reads \"${step.text}\". Read the screen first.")
                x = node.bounds.centerX.toFloat()
                y = node.bounds.centerY.toFloat()
            } else {
                x = step.x
                y = step.y
            }
            is ControlStep.Swipe -> {
                x = step.x
                y = step.y
            }
            is ControlStep.Scroll -> {
                x = step.x
                y = step.y
            }
            else -> Unit
        }
        val px = x
        val py = y
        val app = if (px != null && py != null) backend.appAt(screen, px, py) else screen.app
        val secure = screen.secure.takeIf { app == screen.app }
        PhoneControl4Guard.refusal(app, host.lunaApp, settings.blockedApps, secure)?.let {
            throw PhoneToolException(PhoneControl4Guard.explain(it, app))
        }
        if (px != null && py != null && step !is ControlStep.Scroll) target = PhoneControl4Screen.labelAt(screen.nodes, px, py)
        val field = PhoneControl4Screen.focusedField(screen.nodes)
        if (step is ControlStep.Type || (step is ControlStep.Key && step.key == ControlKey.Enter)) {
            if (screen.passwordFocused) throw PhoneToolException("The field with the cursor is a password field: Luna never types into password fields.")
            if (step is ControlStep.Type && field == null) throw PhoneToolException("No field has the cursor. Tap one first, then type.")
        }
        val fieldLabel = field?.let { listOfNotNull(it.label, it.hint, it.viewId?.substringAfterLast('/')).joinToString(" ") }
        PhoneControl4Guard.risk(step, app, target, fieldLabel)?.let { risk ->
            host.askRisk(risk, describe(step, target, fieldLabel), app)
            if (host.locked()) throw PhoneToolException(LOCKED)
        }
        val ok = when (step) {
            is ControlStep.Tap -> backend.tap(px!!, py!!, step.long)
            is ControlStep.Swipe -> backend.swipe(step.x, step.y, step.x2, step.y2, step.durationMs)
            is ControlStep.Scroll -> backend.scroll(step.direction, step.x, step.y, screen)
            is ControlStep.Type -> backend.type(step.text)
            is ControlStep.Key -> backend.key(step.key)
            else -> false
        }
        return buildJsonObject {
            put("step", step.name)
            put("did", ok)
            if (px != null && py != null) put("at", "${px.toInt()},${py.toInt()}")
            target?.let { put("target", it.take(120)) }
            if (step is ControlStep.Type) {
                put("typed", step.text.length)
                put("note", if (backend.replaces) "It replaced the field's text and isn't sent: tap Send when it should go." else "It went in at the cursor and isn't sent: tap Send when it should go.")
            } else if (!ok) {
                put("note", "The phone didn't take that step: read the screen again.")
            }
        }
    }

    /** The step in the user's words, for the question that asks again. */
    private fun describe(step: ControlStep, target: String?, field: String?): String = when (step) {
        is ControlStep.Key -> "press Enter in \"${(field ?: "").take(60)}\""
        is ControlStep.Tap -> (if (step.long) "long-press" else "tap") + (target?.let { " \"${it.take(80)}\"" } ?: " at ${step.x?.toInt()},${step.y?.toInt()}")
        is ControlStep.Swipe -> "swipe from \"${(target ?: "").take(80)}\""
        else -> step.name
    }

    companion object {
        const val LOCKED = "The phone is locked, so screen control ended. Only its owner can unlock it; the next step asks them again."
    }
}
