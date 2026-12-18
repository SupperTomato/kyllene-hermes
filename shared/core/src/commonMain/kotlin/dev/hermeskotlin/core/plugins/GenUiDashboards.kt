package dev.hermeskotlin.core.plugins

import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodedPath
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/** GenUI's Today page: the dashboard its assistant keeps, listed first. Its slug in the Webapp's routes too. */
const val GENUI_TODAY = "today"

/** `GET dashboard/head`: whether there is a Today page; a null title means none. */
@Serializable
data class GenUiToday(val title: String? = null)

/** One designed dashboard, from `GET pages` ([kind] is `dashboard` for the ones the sidebar lists). */
@Serializable
data class GenUiDashboard(val slug: String, val title: String, val kind: String)

/** A dashboard's latest snapshot: when it was taken ([at], ISO time), whether a refresh job is running, and why one failed. */
@Serializable
data class GenUiDashboardStatus(
    val at: String? = null,
    val refreshing: Boolean,
    val error: String? = null,
)

@Serializable
private data class GenUiPagesResponse(val pages: List<GenUiDashboard>)

@Serializable
private data class GenUiTodaySnapshot(val snapshots: GenUiDashboardStatus? = null)

/** A page slug as GenUI's `pages_store` names them; anything else never reaches a route. */
private val genUiPageSlug = Regex("[a-z0-9-]{1,40}")

internal fun isGenUiPageSlug(slug: String): Boolean = genUiPageSlug.matches(slug)

/**
 * Where a dashboard opens in the Hermes Webapp: [url] in full, and whether it is the gateway's own address ([inApp]:
 * the app's plugin viewer shows it, at [genUiDashboardRoute] under the gateway) or a separate one (the user's browser).
 */
data class GenUiDashboardLink(val url: String, val inApp: Boolean)

/**
 * The link after the Webapp's address, `?profile=…#/genui-…`: GenUI registers its pages in the Webapp's hash router
 * by slug. No profile means the Webapp's launch profile.
 */
fun genUiDashboardRoute(profile: String?, slug: String): String =
    (profile?.let { "?profile=" + it.encodeURLParameter() } ?: "") +
        "#" + if (slug == GENUI_TODAY) "/genui-today" else "/genui-board/$slug"

/**
 * The dashboard's Webapp link from the gateway's config (`GET /api/config`, its `webapp` section): the configured
 * public address, or this gateway's own when the Webapp is on its port. Null when Web Access is off or its address
 * is unknown or unsafe (credentials, a query or fragment of its own).
 */
fun genUiDashboardLink(
    gateway: GatewayUrl,
    config: JsonObject,
    profile: String?,
    slug: String,
): GenUiDashboardLink? {
    if (!genUiPageSlug.matches(slug)) return null
    val webapp = config["webapp"] as? JsonObject ?: return null
    if ((webapp["enabled"] as? JsonPrimitive)?.booleanOrNull != true) return null
    val publicUrl = (webapp["public_url"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
    val current = runCatching { Url(gateway.withoutUserInfo().value) }.getOrNull() ?: return null
    val webappUrl = if (publicUrl.isBlank()) {
        val port = (webapp["port"] as? JsonPrimitive)?.intOrNull ?: 9120
        current.takeIf { it.port == port } ?: return null
    } else {
        if (!publicUrl.startsWith("https://", ignoreCase = true) && !publicUrl.startsWith("http://", ignoreCase = true)) return null
        val parsed = runCatching { Url(publicUrl) }.getOrNull() ?: return null
        if (parsed.host.isBlank() || parsed.encodedUser != null || parsed.encodedPassword != null ||
            !parsed.parameters.isEmpty() || parsed.fragment.isNotEmpty()
        ) return null
        parsed
    }
    val inApp = webappUrl.protocol == current.protocol && webappUrl.host.equals(current.host, ignoreCase = true) &&
        webappUrl.port == current.port && webappUrl.encodedPath.trimEnd('/') == current.encodedPath.trimEnd('/')
    val link = URLBuilder(if (inApp) current else webappUrl).apply {
        encodedPath = encodedPath.trimEnd('/') + "/"
        profile?.let { parameters.append("profile", it) }
        encodedFragment = if (slug == GENUI_TODAY) "/genui-today" else "/genui-board/$slug"
    }
    return GenUiDashboardLink(link.buildString(), inApp)
}

suspend fun GenUiApi.today(url: GatewayUrl, profile: String?): ApiResult<GenUiToday> =
    dashboardResource(url, profile, "dashboard/head")

suspend fun GenUiApi.dashboards(url: GatewayUrl, profile: String?): ApiResult<List<GenUiDashboard>> =
    dashboardResource<GenUiPagesResponse>(url, profile, "pages").map { response ->
        response.pages.filter { it.kind == "dashboard" && it.slug != GENUI_TODAY && genUiPageSlug.matches(it.slug) }
            .distinctBy { it.slug }
    }

/** The page's snapshot status; Today's has none of its own until GenUI keeps one (null). */
suspend fun GenUiApi.dashboardStatus(
    url: GatewayUrl,
    profile: String?,
    slug: String,
): ApiResult<GenUiDashboardStatus?> {
    if (!genUiPageSlug.matches(slug)) return ApiResult.Failed(400, "Invalid GenUI dashboard")
    if (slug == GENUI_TODAY) {
        return dashboardResource<GenUiTodaySnapshot>(url, profile, "dashboard").map { it.snapshots }
    }
    return dashboardResource<GenUiDashboardStatus>(url, profile, "pages/$slug")
}

/** Starts the page's refresh job unless one is running; the status after. A reply without `refreshing` is a failure. */
suspend fun GenUiApi.refreshDashboard(
    url: GatewayUrl,
    profile: String?,
    slug: String,
): ApiResult<GenUiDashboardStatus> {
    if (!genUiPageSlug.matches(slug)) return ApiResult.Failed(400, "Invalid GenUI dashboard")
    return apiCall {
        client.post(url.resolve("api/plugins/$GENUI_PLUGIN/pages/$slug/refresh")) {
            profile?.let { parameter("profile", it) }
        }
    }.map { it.body() }
}

private suspend inline fun <reified T> GenUiApi.dashboardResource(
    url: GatewayUrl,
    profile: String?,
    path: String,
): ApiResult<T> = apiCall {
    client.get(url.resolve("api/plugins/$GENUI_PLUGIN/$path")) {
        profile?.let { parameter("profile", it) }
    }
}.map { it.body<T>() }
