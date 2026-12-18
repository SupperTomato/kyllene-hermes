package dev.hermeskotlin.core.plugins

import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import kotlinx.serialization.Serializable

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
