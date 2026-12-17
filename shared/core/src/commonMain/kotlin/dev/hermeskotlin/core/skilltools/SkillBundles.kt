package dev.hermeskotlin.core.skilltools

import dev.hermeskotlin.core.admin.AdminRest
import dev.hermeskotlin.core.admin.CliExecApi
import dev.hermeskotlin.core.admin.CliExecResult
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * A skill bundle: one `/command` that loads several skills at once (`<profile>/skill-bundles/<slug>.yaml`,
 * agent/skill_bundles.py). [slug] is the command, without its slash.
 */
@Serializable
data class SkillBundle(
    val name: String = "",
    val slug: String = "",
    val skills: List<String> = emptyList(),
    val description: String = "",
    val instruction: String = "",
)

/** Why a new bundle can't be made as typed. */
enum class BundleProblem { NoName, BadName, ReservedName, Taken, NoSkills }

/** One `hermes <args>` run on the gateway, apart from the live link so tests can fake it. */
fun interface BundleCli {
    suspend fun run(gateway: GatewayUrl, argv: List<String>): CliExecResult

    companion object {
        fun over(cli: CliExecApi): BundleCli = BundleCli { gateway, argv -> cli.run(gateway, null, argv) }
    }
}

/**
 * Skill bundles from the app. A gateway with the bundles patch (server-patches/port3-skills-tools/) serves them as
 * JSON at `/api/skills/bundles`; a stock one is driven through its own `hermes bundles list|show|create|delete`
 * (`cli.exec`), whose words go to Hermes's command line as they are, never a shell.
 */
class SkillBundlesApi(client: HttpClient, private val cli: BundleCli) : AdminRest(client) {

    /** The profile's bundles with their skills. */
    suspend fun list(gateway: GatewayUrl, profile: String?): ApiResult<List<SkillBundle>> {
        val rest = getJson<BundlesResponse>(gateway, "api/skills/bundles", profile).map { it.bundles }
        if (!routeMissing(rest)) return rest
        return viaCli {
            val listed = cli.run(gateway, withProfile(profile, listOf("bundles", "list"))).orThrow()
            parseList(listed.output).map { row ->
                val shown = cli.run(gateway, withProfile(profile, listOf("bundles", "show", row.name))).takeIf { it.code == 0 }
                shown?.let { parseShow(it.output) }?.copy(description = row.description) ?: row
            }
        }
    }

    suspend fun create(gateway: GatewayUrl, profile: String?, name: String, skills: List<String>, description: String, instruction: String): ApiResult<Unit> {
        val body = buildJsonObject {
            put("name", JsonPrimitive(name.trim()))
            put("skills", JsonArray(skills.map(::JsonPrimitive)))
            if (description.isNotBlank()) put("description", JsonPrimitive(description.trim()))
            if (instruction.isNotBlank()) put("instruction", JsonPrimitive(instruction.trim()))
            profile?.let { put("profile", JsonPrimitive(it)) }
        }
        val rest = sendJson<JsonObject, JsonElement>(gateway, Verb.Post, "api/skills/bundles", profile, body).map { }
        if (!routeMissing(rest)) return rest
        return viaCli { cli.run(gateway, withProfile(profile, createArgv(name, skills, description, instruction))).orThrow(); Unit }
    }

    suspend fun delete(gateway: GatewayUrl, profile: String?, name: String): ApiResult<Unit> {
        val rest = sendJson<JsonObject, JsonElement>(gateway, Verb.Delete, "api/skills/bundles/${name.encodeURLPathPart()}", profile, null).map { }
        if (!routeMissing(rest)) return rest
        return viaCli { cli.run(gateway, withProfile(profile, listOf("bundles", "delete", name))).orThrow(); Unit }
    }

    @Serializable
    private data class BundlesResponse(val bundles: List<SkillBundle> = emptyList())

    companion object {
        /** Hermes's own slash commands (hermes_cli/commands.py): a bundle named like one would never run. */
        val RESERVED: Set<String> = (
            "start new topic clear redraw history save retry prompt undo rewind title handoff branch worktree compress rollback " +
                "backup stop discard pause approve deny bg btw agents journey queue steer goal refine review loop plan moa status " +
                "context whoami profile sethome resume config model personality statusbar timestamps diff verbose footer mute yolo " +
                "approvals reasoning fast skin voice wake busy autoprune tools mcp toolsets skills memory bundles pet learn init cron " +
                "suggestions blueprint curator kanban reload browser plugins help palette restart usage login billing insights platforms " +
                "copy paste image update version debug quit reset exit"
            ).split(' ').filter { it.isNotEmpty() }.toSet()

        /** The command a bundle named [name] answers to, as Hermes makes it (`Weekly Report` → `weekly-report`). */
        fun slugOf(name: String): String =
            name.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

        fun problems(name: String, skills: List<String>, existing: List<SkillBundle>, skillNames: Set<String> = emptySet()): List<BundleProblem> = buildList {
            val slug = slugOf(name)
            when {
                name.isBlank() -> add(BundleProblem.NoName)
                slug.isEmpty() || slug.length > 64 -> add(BundleProblem.BadName)
                slug in RESERVED || slug.replace('-', '_') in RESERVED -> add(BundleProblem.ReservedName)
                existing.any { it.slug == slug } || slug in skillNames -> add(BundleProblem.Taken)
            }
            if (skills.none { it.isNotBlank() }) add(BundleProblem.NoSkills)
        }

        internal fun createArgv(name: String, skills: List<String>, description: String, instruction: String): List<String> = buildList {
            add("bundles"); add("create"); add(name.trim())
            skills.filter { it.isNotBlank() }.forEach { add("--skill"); add(it.trim()) }
            if (description.isNotBlank()) { add("--description"); add(description.trim()) }
            if (instruction.isNotBlank()) { add("--instruction"); add(instruction.trim()) }
        }

        internal fun withProfile(profile: String?, argv: List<String>): List<String> =
            if (profile.isNullOrBlank()) argv else listOf("-p", profile) + argv

        /**
         * The rows of `hermes bundles list`'s table: Rich draws it in box characters, wrapping a long cell onto the
         * next lines and cutting a long command short with `…`, so each row's name is put back together from its
         * lines. Only the name, description and count are kept; [parseShow] has the rest.
         */
        internal fun parseList(output: String): List<SkillBundle> {
            val rows = mutableListOf<MutableList<String>>()
            val names = mutableListOf<StringBuilder>()
            val descriptions = mutableListOf<StringBuilder>()
            for (line in output.lines()) {
                val t = line.trim()
                if (!t.startsWith("│") && !t.startsWith("|")) continue
                val cells = t.trim('│', '|').split('│', '|').map { it.trim() }
                if (cells.size < 4) continue
                if (cells[0].isNotEmpty()) {
                    if (cells[0] == "Command") continue
                    rows += mutableListOf(cells[0], cells[2])
                    names += StringBuilder(cells[1])
                    descriptions += StringBuilder(cells[3])
                } else if (rows.isNotEmpty()) {
                    if (cells[1].isNotEmpty()) names.last().append(' ').append(cells[1])
                    if (cells[3].isNotEmpty()) descriptions.last().append(' ').append(cells[3])
                }
            }
            return rows.indices.map { i ->
                val command = rows[i][0].removePrefix("/")
                SkillBundle(
                    name = names[i].toString().trim(),
                    slug = if (command.endsWith("…")) slugOf(names[i].toString()) else command,
                    description = descriptions[i].toString().trim(),
                )
            }
        }

        /** `hermes bundles show <name>`: `/slug  Name`, its description, `Skills (n):` and a `- skill` line each, then the instruction. */
        internal fun parseShow(output: String): SkillBundle? {
            val lines = output.lines()
            val head = lines.firstOrNull { it.trimStart().startsWith("/") } ?: return null
            val headParts = head.trim().split(Regex("\\s{2,}"), limit = 2)
            val slug = headParts[0].removePrefix("/")
            val name = headParts.getOrNull(1)?.trim().orEmpty().ifEmpty { slug }
            val skills = mutableListOf<String>()
            val instruction = StringBuilder()
            var section = ""
            for (line in lines.drop(lines.indexOf(head) + 1)) {
                val t = line.trim()
                when {
                    t.startsWith("Skills (") -> section = "skills"
                    t.startsWith("Instruction:") -> section = "instruction"
                    t.startsWith("File:") -> Unit
                    section == "skills" && t.startsWith("- ") -> skills += t.removePrefix("- ").trim()
                    section == "instruction" && t.isNotEmpty() -> instruction.appendLine(t)
                }
            }
            return SkillBundle(name = name, slug = slug, skills = skills, instruction = instruction.toString().trim())
        }

        private fun CliExecResult.orThrow(): CliExecResult {
            if (blocked) throw BundleCliFailure(hint ?: "The gateway wouldn't run it.")
            if (code != 0) throw BundleCliFailure(output.lines().lastOrNull { it.isNotBlank() }?.trim() ?: "hermes bundles failed ($code)")
            return this
        }

        private suspend fun <T> viaCli(block: suspend () -> T): ApiResult<T> = try {
            ApiResult.Success(block())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: BundleCliFailure) {
            ApiResult.Failed(400, e.message ?: "")
        } catch (e: dev.hermeskotlin.core.rpc.RpcException) {
            ApiResult.Unavailable(e.message ?: "Not connected to the gateway.")
        } catch (e: Exception) {
            ApiResult.Unavailable(e.message ?: e::class.simpleName ?: "Failed")
        }

        /** The gateway has no such route (a stock one, without the bundles patch), not "no such bundle". */
        internal fun routeMissing(result: ApiResult<*>): Boolean {
            if (result !is ApiResult.Failed || (result.status != 404 && result.status != 405)) return false
            val m = result.message
            return m == "Not Found" || m == "HTTP 404" || m == "HTTP 405" || m == "Method Not Allowed" || m.startsWith("No such API endpoint")
        }
    }
}

private class BundleCliFailure(message: String) : Exception(message)
