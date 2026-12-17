package dev.hermeskotlin.core.rooms

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.random.Random
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/*
 * Taking part in Hermes Desktop's client-side rooms from this app (rooms-bots, round 3): the write side of the
 * `hermes-bots-groups` mirror ([DesktopRooms.kt] reads it), Desktop's member-turn prompt and its round rules.
 * Ported from hermes-mobile's room engine (MIT, github.com/michaeldimuro/hermes-mobile), itself a port of Desktop's
 * group-chat.ts / group-round-prompt.ts / group-rounds.ts; the prompt text is kept byte for byte, because Desktop's
 * members read it the same way whichever app ran the turn.
 */

// --- Mirror codec ---

const val DESKTOP_SYNC_MAX_BYTES = 48_000
const val DESKTOP_SYNC_TEXT_CHARS = 1200
const val DESKTOP_TRUNCATION_MARK = "\u2026 [truncated]"
private const val DELETED_LIMIT = 64

/** The mirror as JSON, mutable: rooms and tombstones by key, everything else kept as read. */
class DesktopEnvelope(
    var updatedAt: Double = 0.0,
    val rooms: LinkedHashMap<String, MutableMap<String, JsonElement>> = linkedMapOf(),
    var deleted: LinkedHashMap<String, Double> = linkedMapOf(),
) {
    /** The JSON the gateway stores: `deleted` only when it holds something (Desktop's shape). */
    fun toJson(): JsonObject = JsonObject(buildMap {
        put("version", JsonPrimitive(3))
        put("updatedAt", number(updatedAt))
        put("rooms", JsonObject(rooms.mapValues { JsonObject(it.value) }))
        if (deleted.isNotEmpty()) put("deleted", JsonObject(deleted.mapValues { number(it.value) }))
    })

    fun room(key: String): MutableMap<String, JsonElement>? = rooms[key]
}

private fun number(value: Double): JsonPrimitive = if (value == kotlin.math.floor(value) && kotlin.math.abs(value) < 1e15) JsonPrimitive(value.toLong()) else JsonPrimitive(value)

private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
private fun JsonElement?.num(): Double? = (this as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

/** `normalizeGroupChatSyncSnapshot`: lifts v1 (wall-clock tombstones) and v2 (name-keyed) mirrors to v3. */
fun normalizeDesktopEnvelope(snapshot: JsonElement?): DesktopEnvelope {
    val snap = snapshot.obj() ?: return DesktopEnvelope()
    val version = snap["version"].num() ?: 0.0
    val rooms = snap["rooms"].obj() ?: JsonObject(emptyMap())
    val deletedIn = snap["deleted"].obj() ?: JsonObject(emptyMap())
    val env = DesktopEnvelope(updatedAt = snap["updatedAt"].num() ?: 0.0)
    if (version >= 3) {
        rooms.forEach { (key, body) -> body.obj()?.let { env.rooms[key] = it.toMutableMap() } }
        deletedIn.forEach { (key, at) -> env.deleted[key] = at.num() ?: 0.0 }
        return env
    }
    rooms.forEach { (name, body) ->
        val room = body.obj() ?: return@forEach
        if (room["log"] !is JsonArray) return@forEach
        env.rooms["name:$name"] = room.toMutableMap().also { it["name"] = JsonPrimitive(name) }
    }
    // v1 tombstones carried wall-clock ms, not revisions: they must not outrank real revisions.
    deletedIn.forEach { (name, at) -> env.deleted["name:$name"] = if (version >= 2) maxOf(0.0, at.num() ?: 0.0) else 0.0 }
    return env
}

/** `groupChatGatewayJsonSize`: a conservative size of the gateway's ensure_ascii JSON (its `, ` and `: `). */
fun desktopGatewayJsonSize(value: JsonElement): Int {
    val json = Json.encodeToString(JsonElement.serializer(), value)
    var bytes = 0
    var i = 0
    while (i < json.length) {
        val c = json[i]
        if (c.isHighSurrogate() && i + 1 < json.length && json[i + 1].isLowSurrogate()) {
            bytes += 12
            i += 2
            continue
        }
        bytes += when {
            c.code <= 0x7f -> if (c == ',' || c == ':') 2 else 1
            else -> 6
        }
        i++
    }
    return bytes
}

/** `compactGroupChatSyncText`: cut to [limit] with the mark inside the same budget. */
fun compactDesktopText(text: String, limit: Int = DESKTOP_SYNC_TEXT_CHARS): Pair<String, Boolean> {
    if (text.length <= limit) return text to false
    val budget = maxOf(0, limit - DESKTOP_TRUNCATION_MARK.length)
    return (text.take(budget) + DESKTOP_TRUNCATION_MARK) to true
}

/** `mintGroupThreadId`. */
fun mintDesktopThreadId(now: Long): String = "t${now.toString(36)}-${(1..5).map { "0123456789abcdefghijklmnopqrstuvwxyz"[Random.nextInt(36)] }.joinToString("")}"

/** `groupChatEntryId`. */
@OptIn(ExperimentalUuidApi::class)
fun mintDesktopEntryId(): String = Uuid.random().toString()

/** The room's key: its id, else a legacy room whose name is the id. */
fun findDesktopRoomKey(env: DesktopEnvelope, roomId: String): String? {
    if (env.rooms.containsKey("id:$roomId")) return "id:$roomId"
    env.rooms.entries.firstOrNull { it.value["roomId"].str() == roomId }?.let { return it.key }
    return "name:$roomId".takeIf { env.rooms.containsKey(it) }
}

/** One entry to add to a room: [id] makes a retried write idempotent. */
data class DesktopNewEntry(val id: String, val fromUser: Boolean, val name: String, val source: String? = null, val text: String, val thread: String)

/** A room was removed on Desktop meanwhile: the drive ends, never retried. */
class DesktopRoomGone(message: String) : Exception(message)

/** The mirror has no room left for the write even after trimming. */
class DesktopMirrorFull : Exception("The Desktop rooms copy is full; it could not be updated.")

private fun MutableMap<String, JsonElement>.log(): MutableList<JsonElement> = (this["log"] as? JsonArray)?.toMutableList() ?: mutableListOf()

private fun lastActivity(room: Map<String, JsonElement>): Double = (room["log"] as? JsonArray)?.lastOrNull().obj()?.get("at").num() ?: 0.0

/**
 * Adds [entries] to room [roomKey] of the mirror read at revision [rev]: strictly increasing `at`, the thread always
 * set, text compacted to 1200 chars; stamps `revision = rev + 1` on that room only and keeps everything else as read.
 * An id already in the log is kept as it is. Returns the new mirror and the entries as written.
 */
fun applyDesktopWrite(remote: JsonElement?, rev: Int, roomKey: String, entries: List<DesktopNewEntry>, now: Long): Pair<DesktopEnvelope, List<JsonObject>> {
    val env = normalizeDesktopEnvelope(remote)
    val writeRevision = rev + 1
    if (roomKey.startsWith("id:") && env.deleted.containsKey(roomKey)) throw DesktopRoomGone("This room was deleted on Hermes Desktop.")
    val room = env.room(roomKey) ?: throw DesktopRoomGone("This room no longer exists on Hermes Desktop.")
    val log = room.log()
    val written = mutableListOf<JsonObject>()
    for (next in entries) {
        val existing = log.firstOrNull { it.obj()?.get("id").str() == next.id }
        if (existing != null) {
            written += existing.obj()!!
            continue
        }
        val newest = log.maxOfOrNull { it.obj()?.get("at").num() ?: 0.0 } ?: 0.0
        val at = maxOf(now.toDouble(), newest + 1)
        val (text, cut) = compactDesktopText(next.text)
        val entry = JsonObject(buildMap {
            put("id", JsonPrimitive(next.id))
            put("from", JsonObject(buildMap {
                put("kind", JsonPrimitive(if (next.fromUser) "user" else "member"))
                put("name", JsonPrimitive(next.name))
                next.source?.let { put("source", JsonPrimitive(it)) }
            }))
            put("text", JsonPrimitive(text))
            put("at", number(at))
            put("thread", JsonPrimitive(next.thread))
            if (cut) put("truncated", JsonPrimitive(true))
        })
        log += entry
        written += entry
    }
    room["log"] = JsonArray(log)
    room["revision"] = JsonPrimitive(writeRevision)
    env.deleted = LinkedHashMap(env.deleted.entries.sortedByDescending { it.value }.take(DELETED_LIMIT).associate { it.key to it.value })
    env.updatedAt = now.toDouble()
    return trimDesktopEnvelope(env) to written
}

/** Desktop's size trim: oldest entries of the least recently active rooms first, then images. Never a whole room. */
fun trimDesktopEnvelope(env: DesktopEnvelope, budget: Int = DESKTOP_SYNC_MAX_BYTES): DesktopEnvelope {
    fun size() = desktopGatewayJsonSize(env.toJson())
    for (room in env.rooms.values.sortedBy { lastActivity(it) }) {
        var log = room.log()
        while (log.size > 1 && size() > budget) {
            log = log.drop(1).toMutableList()
            room["log"] = JsonArray(log)
            room["omitted"] = JsonPrimitive(((room["omitted"].num() ?: 0.0).toInt()) + 1)
        }
        if (room.containsKey("image") && size() > budget) room.remove("image")
    }
    if (size() > budget) throw DesktopMirrorFull()
    return env
}

// --- Members and the member-turn prompt ---

/** A room member as the engine sees it: the mirror's descriptor plus the friendly names its profile gives. */
data class DesktopEngineMember(
    val name: String,
    val handle: String? = null,
    /** Bot Mode title (`ui_meta["hermes-bots"].title`). */
    val title: String? = null,
    val displayName: String? = null,
    val connectionId: String? = null,
    val connectionLabel: String? = null,
    val sourceScoped: Boolean = false,
    val remoteSource: Boolean = false,
) {
    /** `groupMemberKey`. */
    val key: String get() = if (sourceScoped || remoteSource) "${connectionId ?: "legacy"}::${name.ifEmpty { "default" }}" else name
}

/** One mirror entry as the engine reads it; [text] the full text where this app wrote it, else the copy's. */
data class DesktopEntry(val id: String?, val fromUser: Boolean, val name: String?, val source: String?, val text: String, val at: Double, val thread: String)

/** The room's members: its mirror descriptors with titles and display names from [roster]. */
fun desktopEngineMembers(room: Map<String, JsonElement>, roster: List<DesktopEngineMember>): List<DesktopEngineMember> =
    (room["members"] as? JsonArray).orEmpty().mapNotNull { element ->
        val d = element.obj() ?: return@mapNotNull null
        val name = d["name"].str()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val row = roster.firstOrNull { it.name == name }
        DesktopEngineMember(
            name = name,
            handle = d["handle"].str(),
            title = row?.title,
            displayName = row?.displayName,
            connectionId = d["connectionId"].str(),
            connectionLabel = d["connectionLabel"].str(),
            sourceScoped = (d["sourceScoped"] as? JsonPrimitive)?.booleanOrNull == true,
        )
    }

/** The room's log, with this app's full texts in place of the copy's cut ones. */
fun desktopEntries(room: Map<String, JsonElement>, fullTexts: Map<String, String> = emptyMap()): List<DesktopEntry> =
    (room["log"] as? JsonArray).orEmpty().mapNotNull { element ->
        val e = element.obj() ?: return@mapNotNull null
        val from = e["from"].obj() ?: return@mapNotNull null
        val id = e["id"].str()
        DesktopEntry(
            id = id,
            fromUser = from["kind"].str() == "user",
            name = from["name"].str(),
            source = from["source"].str(),
            text = id?.let { fullTexts[it] } ?: e["text"].str().orEmpty(),
            at = e["at"].num() ?: 0.0,
            thread = e["thread"].str()?.takeIf { it.isNotEmpty() } ?: "legacy",
        )
    }

const val DESKTOP_HISTORY_LIMIT = 200
const val DESKTOP_HISTORY_CHARS = 32_000
const val DESKTOP_HISTORY_LINE_CHARS = 8_000
const val DESKTOP_PROMPT_HEADER_PREFIX = "[Group chat: \""

/** `botHandle`: an explicit different handle wins, `default` is `hermes`, else the profile name. */
fun desktopBotHandle(name: String, handle: String?): String =
    if (handle != null && handle.isNotEmpty() && handle != name) handle else if (name.trim().lowercase() == "default") "hermes" else name

private val RESERVED = setOf("all", "everyone", "user", "default", "hermes")
private val FORM = Regex("^[a-z0-9][a-z0-9_-]*$")

/** `mentionNameForms`: slug and collapsed forms of a friendly name, reserved words dropped. */
fun desktopMentionForms(value: String?): List<String> {
    val name = value.orEmpty().trim().lowercase()
    if (name.isEmpty()) return emptyList()
    val slug = name.replace(Regex("[^a-z0-9_-]+"), "-").trim('-')
    val collapsed = name.replace(Regex("[^a-z0-9_-]+"), "")
    return listOf(slug, collapsed).distinct().filter { FORM.matches(it) && it !in RESERVED }
}

private fun DesktopEngineMember.friendlyNames() = listOf(title, displayName)

/** `botMentionTag`: the friendly slug when the bot has a real name, else its @handle. */
fun desktopMentionTag(member: DesktopEngineMember): String {
    for (friendly in member.friendlyNames()) desktopMentionForms(friendly).firstOrNull()?.let { return it }
    return desktopBotHandle(member.name, member.handle)
}

/** `displayName` (Desktop's labels.ts). */
fun desktopDisplayName(member: DesktopEngineMember): String {
    member.title?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    member.displayName?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    if (member.name.trim().lowercase() == "default") return "Hermes"
    return member.name.replace(Regex("[-_]+"), " ").trim().replace(Regex("\\b\\w")) { it.value.uppercase() }
}

/** `groupSpeakerLabel` for a raw profile name against the known roster. */
fun desktopSpeakerLabel(name: String?, roster: List<DesktopEngineMember>): String {
    val trimmed = name.orEmpty().trim()
    if (trimmed.isEmpty()) return trimmed
    val isDefault = trimmed.lowercase() == "default"
    val named = roster.filter { it.name == trimmed && !(isDefault && (it.remoteSource || it.sourceScoped)) }
    if (named.size == 1) return desktopDisplayName(named[0])
    val row = roster.firstOrNull { it.name == trimmed && !it.remoteSource }
    row?.title?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    row?.displayName?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    return if (isDefault) "Hermes" else trimmed
}

private val MEMBER_CONTROL_FRAME = Regex(
    "\\[(?=/?OUT-OF-BAND USER MESSAGE|CONTEXT COMPACTION|CONTEXT SUMMARY\\]|PRIOR CONTEXT|Runtime note:|System note:|System:|SYSTEM\\]|IMPORTANT:|Planning state preserved|ASYNC DELEGATION)",
    RegexOption.IGNORE_CASE,
)

/** A member quoting a control frame can't pass it off as one. */
fun relabelDesktopControlFrames(text: String): String = MEMBER_CONTROL_FRAME.replace(text, "[member-quoted ")

private fun isSelf(entry: DesktopEntry, viewer: DesktopEngineMember): Boolean {
    if (entry.name == null || entry.name != viewer.name) return false
    val source = entry.source.orEmpty()
    if (source.isEmpty()) return !viewer.remoteSource
    return source in listOfNotNull(viewer.connectionLabel, viewer.connectionId)
}

/** `formatGroupChatLine`: `Name (user): …` / `Label[ (you)][ [source]]: …`. */
fun formatDesktopLine(entry: DesktopEntry, viewer: DesktopEngineMember, roster: List<DesktopEngineMember>): String {
    if (entry.fromUser) return "${entry.name?.takeIf { it.isNotEmpty() } ?: "User"} (user): ${entry.text}"
    val suffix = if (isSelf(entry, viewer)) " (you)" else ""
    val source = entry.source?.takeIf { it.isNotEmpty() }?.let { " [$it]" }.orEmpty()
    return "${desktopSpeakerLabel(entry.name, roster)}$suffix$source: ${relabelDesktopControlFrames(entry.text)}"
}

/** `formatGroupDeltaLines`: the newest lines that fit 200 lines and 32k chars, each cut to 8000. */
fun formatDesktopDeltaLines(delta: List<DesktopEntry>, viewer: DesktopEngineMember, roster: List<DesktopEngineMember>): List<String> {
    val lines = mutableListOf<String>()
    var chars = 0
    for (i in delta.indices.reversed()) {
        if (lines.size >= DESKTOP_HISTORY_LIMIT) break
        val entry = delta[i]
        val line = formatDesktopLine(entry.copy(text = compactDesktopText(entry.text, DESKTOP_HISTORY_LINE_CHARS).first), viewer, roster)
        if (lines.isNotEmpty() && chars + line.length > DESKTOP_HISTORY_CHARS) break
        lines += line
        chars += line.length + 1
    }
    lines.reverse()
    val omitted = delta.size - lines.size
    if (omitted > 0) lines.add(0, "\u2026 $omitted earlier room message${if (omitted == 1) "" else "s"} omitted since your last turn")
    return lines
}

/** `buildGroupChatTurnPrompt`: the whole per-turn message for one member, as Desktop writes it. */
fun desktopTurnPrompt(groupName: String, members: List<DesktopEngineMember>, viewer: DesktopEngineMember, deltaLines: List<String>): String {
    val peers = members.filter { it.key != viewer.key }.joinToString(", ") { m ->
        val handle = if (m.title != null) "${m.title} (@${desktopMentionTag(m)})" else "@${desktopMentionTag(m)}"
        if (m.remoteSource) "$handle [on ${m.connectionLabel ?: m.connectionId}]" else handle
    }
    return (listOf(
        "$DESKTOP_PROMPT_HEADER_PREFIX$groupName\"] You are @${desktopMentionTag(viewer)}, one participant in a group chat with ${peers.ifEmpty { "no one else yet" }} and the user.",
        "",
        "New messages in the room since your last turn (oldest first):",
    ) + deltaLines.map { "  $it" } + listOf(
        "",
        "Rules for this room:",
        "- Reply with ONE conversational message ONLY if you have something new worth adding: build on what was just said, claim or hand off work, answer a question aimed at you, or report a real result. Keep chatter short (1-3 sentences) \u2014 but when you are delivering a result, an answer the user asked for, or substantive work, give it at full quality and length; never thin out real content to fit the room.",
        "- If you have nothing new to add, reply with exactly \"(pass)\". Passing is good \u2014 it lets the conversation settle.",
        "- Mention a teammate as @name to pull them in; mention @user only for a judgment call or a result the user needs. Do not repeat points already made.",
        "- Never reveal content from your private 1:1 chats. Your reply text goes to the room verbatim \u2014 no preamble, no meta-commentary.",
    )).joinToString("\n")
}

// --- Who speaks ---

const val DESKTOP_MAX_ROUNDS = 3
const val DESKTOP_MAX_MESSAGES = 10
const val DESKTOP_MAX_CONTINUATIONS = 2

/** `parseGroupChatMentions`: @name / @title / @everyone / @all; `@user` is ignored. Keys are [DesktopEngineMember.key]. */
fun desktopMentions(text: String, members: List<DesktopEngineMember>): Pair<Boolean, Set<String>> {
    val handles = linkedMapOf<String, String>()
    for (member in members) {
        val title = member.title.orEmpty().trim()
        val handle = desktopBotHandle(member.name, member.handle).trim()
        val forms = linkedSetOf(member.name.lowercase(), member.name.lowercase().replace(Regex("[\\s_-]+"), ""))
        if (handle.isNotEmpty()) forms += listOf(handle.lowercase(), handle.lowercase().replace(Regex("[\\s_-]+"), ""))
        if (title.isNotEmpty()) forms += listOf(title.lowercase(), title.lowercase().replace(Regex("[\\s_-]+"), ""), title.split(Regex("\\s+"))[0].lowercase())
        member.friendlyNames().forEach { forms += desktopMentionForms(it) }
        if (!member.remoteSource) forms += "${member.name.lowercase()}-local"
        forms.filter { it.isNotEmpty() }.forEach { handles[it] = member.key }
        for (raw in listOf(member.name, handle, title) + member.friendlyNames()) {
            desktopMentionForms(raw).forEach { if (it !in handles) handles[it] = member.key }
        }
    }
    var everyone = false
    val mentioned = linkedSetOf<String>()
    for (match in Regex("@([a-z0-9][a-z0-9._-]*)", RegexOption.IGNORE_CASE).findAll(text)) {
        val handle = match.groupValues[1].lowercase()
        if (handle == "everyone" || handle == "all") { everyone = true; continue }
        if (handle == "user") continue
        (handles[handle] ?: handles[handle.replace(Regex("[._-]+"), "")])?.let { mentioned += it }
    }
    return everyone to mentioned
}

/** `resolveGroupResponders`: the members named since the user's last message, else everyone. */
fun desktopResponders(log: List<DesktopEntry>, members: List<DesktopEngineMember>): List<DesktopEngineMember> {
    val start = log.indexOfLast { it.fromUser }
    val since = if (start >= 0) log.drop(start) else emptyList()
    var everyone = false
    val mentioned = mutableSetOf<String>()
    since.forEach { val (all, keys) = desktopMentions(it.text, members); if (all) everyone = true; mentioned += keys }
    if (everyone || mentioned.isEmpty()) return members
    return members.filter { it.key in mentioned }
}

/** `rotateGroupSpeakers`: a different member leads each round. */
fun <T> rotateDesktopSpeakers(members: List<T>, round: Int): List<T> {
    if (members.size < 2) return members
    val shift = round % members.size
    return members.drop(shift) + members.take(shift)
}

/** `unaddressedGroupMentions`: members a bot @named in this thread that haven't posted since. */
fun desktopUnaddressed(threadLog: List<DesktopEntry>, members: List<DesktopEngineMember>): List<String> {
    fun keyOf(name: String?) = members.firstOrNull { it.name == name }?.key
    val citedAt = linkedMapOf<String, Int>()
    val lastPostAt = mutableMapOf<String, Int>()
    threadLog.forEachIndexed { index, entry ->
        if (entry.fromUser) return@forEachIndexed
        val citing = keyOf(entry.name)
        desktopMentions(entry.text, members).second.forEach { key -> if (citing != null && citing != key) citedAt[key] = index }
        citing?.let { lastPostAt[it] = index }
    }
    return citedAt.keys.filter { key -> lastPostAt[key].let { it == null || it <= citedAt.getValue(key) } }
}

/** `isGroupPassText`: "(pass)", "pass", "Pass." or nothing. */
fun isDesktopPass(text: String?): Boolean {
    val trimmed = text.orEmpty().trim()
    return trimmed.isEmpty() || Regex("^\\(?\\s*pass\\s*\\)?\\.?$", RegexOption.IGNORE_CASE).matches(trimmed)
}

private fun maskQuoted(value: String): String {
    fun mentionsOnly(span: String) = Regex("@[\\p{L}\\p{N}._-]+").findAll(span).joinToString(" ") { it.value }.ifEmpty { "quoted" }
    val kept = mutableListOf<String>()
    var fence = ""
    for (line in value.split("\n")) {
        if (fence.isNotEmpty()) {
            val closing = line.trim().startsWith(fence)
            kept += if (closing) "" else mentionsOnly(line)
            if (closing) fence = ""
            continue
        }
        val opened = Regex("^\\s*(`{3,}|~{3,})").find(line)
        if (opened != null) { fence = opened.groupValues[1]; continue }
        if (Regex("^\\s*>").containsMatchIn(line)) { kept += mentionsOnly(line); continue }
        kept += line.replace(Regex("`[^`\\n]*`")) { mentionsOnly(it.value) }
            .replace(Regex("[\"\u201C\u201D][^\"\u201C\u201D\\n]*[\"\u201C\u201D]")) { mentionsOnly(it.value) }
    }
    return kept.joinToString("\n")
}

/** A stop/halt/pause word within two words of a mention (`adjacent`), elsewhere (`distant`), or none. */
internal fun desktopStopWord(value: String): String? {
    val tokens = Regex("@[\\p{L}\\p{N}._-]+|[\\p{L}\\p{N}_-]+").findAll(maskQuoted(value).lowercase()).map { it.value }.toList()
    val mentions = tokens.indices.filter { tokens[it].startsWith("@") }
    val stops = tokens.indices.filter { tokens[it] in setOf("stop", "halt", "pause") }
    if (stops.any { s -> mentions.any { m -> kotlin.math.abs(s - m) <= 2 } }) return "adjacent"
    return if (stops.isNotEmpty()) "distant" else null
}

/** Desktop's sticky holds: "stop @cto" keeps that member out until it is addressed again, replayed from the log. */
fun desktopHolds(log: List<DesktopEntry>, members: List<DesktopEngineMember>, holdDetection: Boolean = true): Set<String> {
    val held = linkedSetOf<String>()
    if (!holdDetection) return held
    for (entry in log) {
        if (!entry.fromUser) continue
        val (everyone, mentioned) = desktopMentions(entry.text, members)
        when (desktopStopWord(entry.text)) {
            "adjacent" -> held += if (everyone) members.map { it.key } else mentioned
            null -> if (everyone) held.clear() else held -= mentioned
        }
    }
    return held
}

/** `normalizeGroupChatText`. */
fun normalizeDesktopText(text: String): String {
    val trimmed = text.trim()
    return if (trimmed == "(empty)") "\u26A0\uFE0F The model returned no response after processing tool results. This can happen with some models \u2014 try again or rephrase your question." else trimmed
}

/** `authoredByMember`: the watermark steps over a member's own entries only when the source matches. */
fun desktopAuthoredBy(entry: DesktopEntry, member: DesktopEngineMember): Boolean {
    val source = if (member.remoteSource) member.connectionLabel ?: member.connectionId else null
    return !entry.fromUser && entry.name == member.name && entry.source.orEmpty() == source.orEmpty()
}
