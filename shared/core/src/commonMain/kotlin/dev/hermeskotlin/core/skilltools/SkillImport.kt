package dev.hermeskotlin.core.skilltools

import dev.hermeskotlin.core.admin.AdminRest
import dev.hermeskotlin.core.capabilities.HubFinding
import dev.hermeskotlin.core.capabilities.HubSkill
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import io.ktor.http.Url
import io.ktor.http.decodeURLPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * A skill link the user pasted, as the hub names it. The hub's GitHub source takes `owner/repo/path/to/skill`
 * (`owner/repo/` for a skill at the repo's root) and its URL source a direct `https://…/SKILL.md`, so a link to
 * either installs through the hub's own preview, security scan and install (tools/skills_hub_github.py,
 * tools/skills_hub_sources.py).
 */
data class SkillLink(
    /** What the hub's preview, scan and install take. */
    val identifier: String,
    /** `owner/repo` on GitHub; null for a plain URL. */
    val repo: String? = null,
    /** The folder in [repo], empty for its root. */
    val path: String = "",
    /** A branch or tag named in the link; the hub reads the default branch whatever it says. */
    val ref: String? = null,
) {
    /** The link names a whole repo: its root may be one skill, or a folder of several. */
    val wholeRepo: Boolean get() = repo != null && path.isEmpty()

    /** A name to show before the preview names it: the folder's last part, the repo, or the file's. */
    val displayName: String
        get() = path.substringAfterLast('/').ifEmpty { repo?.substringAfterLast('/') }
            ?: identifier.substringAfterLast('/').removeSuffix(".md").removeSuffix(".MD").ifEmpty { identifier }

    fun asHubSkill(): HubSkill = HubSkill(name = displayName, identifier = identifier, source = if (repo != null) "github" else "url", repo = repo)

    companion object {
        private val ownerRe = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$")
        private val repoRe = Regex("^[A-Za-z0-9._-]{1,100}$")

        /**
         * Reads [text] as a skill link: a GitHub repo, folder (`/tree/<ref>/…`), SKILL.md (`/blob/<ref>/…/SKILL.md`,
         * raw.githubusercontent.com), an SSH clone address, `owner/repo/path`, or any https link to a `.md` file. Null for what
         * isn't one (another host's repo page, a search, an empty box).
         */
        fun parse(text: String): SkillLink? {
            val raw = text.trim().removeSurrounding("<", ">")
            if (raw.isEmpty() || raw.any { it.isWhitespace() }) return null
            Regex("^git@github\\.com:([^/]+)/([^/]+?)(?:\\.git)?/?$").matchEntire(raw)?.let { m ->
                return github(m.groupValues[1], m.groupValues[2], emptyList(), null)
            }
            val withScheme = when {
                raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) -> raw
                raw.startsWith("github.com/", ignoreCase = true) || raw.startsWith("www.github.com/", ignoreCase = true) ||
                    raw.startsWith("raw.githubusercontent.com/", ignoreCase = true) -> "https://$raw"
                raw.contains("://") -> return null
                else -> return shorthand(raw)
            }
            val url = runCatching { Url(withScheme) }.getOrNull() ?: return null
            val host = url.host.lowercase().removePrefix("www.")
            val parts = url.encodedPath.split('/').filter { it.isNotEmpty() }.map { it.decodeSegment() }
            return when (host) {
                "github.com" -> {
                    if (parts.size < 2) return null
                    val (owner, repo) = parts
                    val rest = parts.drop(2)
                    when {
                        rest.isEmpty() -> github(owner, repo, emptyList(), null)
                        (rest[0] == "tree" || rest[0] == "blob") && rest.size >= 2 -> {
                            val inside = rest.drop(2)
                            val dir = if (rest[0] == "blob" || inside.lastOrNull()?.endsWith(".md", ignoreCase = true) == true) inside.dropLast(1) else inside
                            github(owner, repo, dir, rest[1])
                        }
                        else -> null
                    }
                }
                "raw.githubusercontent.com" -> {
                    if (parts.size < 4 || !parts.last().endsWith(".md", ignoreCase = true)) return null
                    github(parts[0], parts[1], parts.drop(3).dropLast(1), parts[2])
                }
                else -> if (url.protocol.name == "https" && url.encodedPath.endsWith(".md", ignoreCase = true)) SkillLink(identifier = withScheme) else null
            }
        }

        /** `owner/repo` or `owner/repo/path/to/skill`, as the hub writes GitHub identifiers. */
        private fun shorthand(raw: String): SkillLink? {
            val parts = raw.trim('/').split('/')
            if (parts.size < 2 || parts.any { it.isEmpty() || it == "." || it == ".." }) return null
            return github(parts[0], parts[1], parts.drop(2), null)
        }

        private fun github(owner: String, repoName: String, dir: List<String>, ref: String?): SkillLink? {
            val repo = repoName.removeSuffix(".git")
            if (!ownerRe.matches(owner) || !repoRe.matches(repo) || dir.any { it == "." || it == ".." }) return null
            val path = dir.joinToString("/")
            return SkillLink(identifier = "$owner/$repo/$path", repo = "$owner/$repo", path = path, ref = ref)
        }

        private fun String.decodeSegment(): String = runCatching { decodeURLPart() }.getOrDefault(this)
    }
}

/** What a gateway carrying the skill-import patch can do (`GET /api/skills/import/capabilities`); none on a stock one. */
@Serializable
data class SkillImportSupport(
    val zip: Boolean = false,
    @SerialName("repo_scan") val repoScan: Boolean = false,
    @SerialName("max_zip_bytes") val maxZipBytes: Long = 0,
)

/** A zip's skill, quarantined and scanned on the gateway; [token] installs exactly what was scanned. */
@Serializable
data class ZipSkillScan(
    val token: String = "",
    val name: String = "",
    val verdict: String = "",
    val summary: String = "",
    /** `allow`, `ask` or `block`, as the hub's scan says. */
    val policy: String = "",
    @SerialName("policy_reason") val policyReason: String = "",
    val findings: List<HubFinding> = emptyList(),
    @SerialName("skill_md") val skillMd: String = "",
    val files: List<String> = emptyList(),
)

/**
 * The routes the skill-import gateway patch adds (server-patches/port3-skills-tools/): listing a repo's skills
 * before picking which to install, and installing a skill from a zip, scanned by the gateway's own guard first.
 * A stock gateway answers 404 to [support], and the app offers neither.
 */
class SkillImportApi(client: HttpClient) : AdminRest(client) {

    suspend fun support(url: GatewayUrl, profile: String?): ApiResult<SkillImportSupport> =
        getJson(url, "api/skills/import/capabilities", profile)

    /** The skill folders in [repo] (`owner/repo`), each with the hub identifier that installs it. */
    suspend fun repoSkills(url: GatewayUrl, profile: String?, repo: String, path: String = ""): ApiResult<List<HubSkill>> =
        getJson<RepoSkills>(url, "api/skills/hub/repo", profile) {
            parameter("repo", repo)
            if (path.isNotEmpty()) parameter("path", path)
            slow()
        }.map { it.skills }

    @OptIn(ExperimentalEncodingApi::class)
    suspend fun scanZip(url: GatewayUrl, profile: String?, fileName: String, bytes: ByteArray): ApiResult<ZipSkillScan> =
        sendJson<JsonObject, ZipSkillScan>(url, Verb.Post, "api/skills/import/zip/scan", profile, buildJsonObject {
            put("filename", fileName)
            put("data_base64", Base64.encode(bytes))
            profile?.let { put("profile", it) }
        }) { slow() }

    suspend fun installZip(url: GatewayUrl, profile: String?, token: String): ApiResult<JsonObject> =
        sendJson<JsonObject, JsonObject>(url, Verb.Post, "api/skills/import/zip/install", profile, buildJsonObject {
            put("token", token)
            profile?.let { put("profile", it) }
        }) { slow() }

    @Serializable
    private data class RepoSkills(val skills: List<HubSkill> = emptyList())
}
