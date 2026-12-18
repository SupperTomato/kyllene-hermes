package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Key
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.User
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.ProvidersDetail
import dev.hermeskotlin.core.magpie.ProvidersIcon
import dev.hermeskotlin.core.magpie.ProvidersItem
import dev.hermeskotlin.core.magpie.ProvidersProvider
import dev.hermeskotlin.core.magpie.ProvidersUse
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.providersFailPct
import dev.hermeskotlin.core.magpie.providersGrouped
import dev.hermeskotlin.core.magpie.providersItem
import dev.hermeskotlin.core.magpie.providersMonogram
import dev.hermeskotlin.core.magpie.providersSvgPath
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Skeleton
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.designsystem.components.verticalScrollWithBar
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.title
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToLong
import kotlin.time.Duration.Companion.seconds

/** A provider's details in a sheet: its accounts and quota, use, models and latest failures, read when it opens. */
@Composable
internal fun MagpieProvidersSheet(p: ProvidersProvider?, icons: Map<String, ProvidersIcon>, dashboardUrl: String, onDismiss: () -> Unit) {
    var kept by remember { mutableStateOf(p) }
    if (p != null) kept = p
    BottomSheet(visible = p != null, onDismiss = onDismiss) {
        val shown = kept ?: return@BottomSheet
        val detail = rememberMagpie("providers/one", mapOf("id" to shown.id), every = 60.seconds) { it.decodeMagpie<ProvidersDetail>() }
        Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).verticalScrollWithBar().padding(horizontal = 18.dp, vertical = 6.dp)) {
            MagpieProvidersDetailView(
                shown.providersItem(),
                icons[shown.icon.orEmpty()],
                detail.value,
                detail.error ?: detail.notes.firstOrNull(),
                dashboardUrl,
                onRetry = detail.retry,
            )
        }
    }
}

/** A provider's details, drawn from [x] and its `/providers/one` reply ([detail], null while it's read). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MagpieProvidersDetailView(
    x: ProvidersItem,
    icon: ProvidersIcon?,
    detail: ProvidersDetail?,
    error: String?,
    dashboardUrl: String,
    onRetry: () -> Unit = {},
) {
    val p = x.p
    val uri = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            MagpieProvidersIcon(p.id, p.name, icon, off = p.off, size = 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(p.name, style = Theme[typography][title].copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 2)
                val sub = listOfNotNull(providersSub(p).ifBlank { null }, providersLine(p)).joinToString(" · ")
                if (sub.isNotBlank()) Text(sub, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            MagpiePill(providersStateLabel(x), providersStateTone(x.state))
        }
        x.problems.forEach { pr -> MagpieNotice(pr.text, if (pr.tone == "bad") MagpieTone.Bad else MagpieTone.Warn, icon = if (pr.tone == "bad") Lucide.CircleAlert else Lucide.TriangleAlert) }
        if (error != null) {
            MagpieNotice(error, MagpieTone.Bad)
            Button(stringResource(Res.string.magpie_retry), onClick = onRetry, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }

        ProvidersPanel(stringResource(Res.string.magpie_providers_accounts_quota)) {
            when {
                detail != null -> ProvidersAccounts(detail)
                error != null -> Text(stringResource(Res.string.magpie_providers_not_available), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                else -> Skeleton(Modifier.fillMaxWidth().heightIn(min = 56.dp))
            }
        }

        ProvidersPanel(stringResource(Res.string.magpie_providers_last30)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProvidersUseTile(stringResource(Res.string.magpie_providers_hermes), p.hermes, Modifier.weight(1f))
                ProvidersUseTile(stringResource(Res.string.magpie_providers_every_app), p.gateway, Modifier.weight(1f))
            }
            MagpieKeyValue(stringResource(Res.string.magpie_providers_first_token), p.speed?.ttftMs?.let { magpieDuration(it) } ?: "—")
            MagpieKeyValue(stringResource(Res.string.magpie_providers_output_speed), p.speed?.tps?.let { "${it.roundToLong()} tok/s" } ?: "—")
            val busyWord = stringResource(Res.string.magpie_providers_lane_busy)
            val waitingWord = stringResource(Res.string.magpie_providers_lane_waiting)
            MagpieKeyValue(
                stringResource(Res.string.magpie_providers_lanes),
                detail?.lanes?.takeIf { it.isNotEmpty() }?.joinToString(" · ") { l ->
                    "${l.busy}${if (l.limit > 0) "/${l.limit}" else ""} $busyWord" + if (l.waiting > 0) " +${l.waiting} $waitingWord" else ""
                } ?: stringResource(Res.string.magpie_providers_idle),
            )
            MagpieKeyValue(stringResource(Res.string.magpie_providers_last_served), detail?.lastServedAt?.let { magpieAgo(it) } ?: "—")
        }

        ProvidersPanel(
            stringResource(Res.string.magpie_providers_models_head, p.chatModels) +
                p.mediaModels.map { (k, n) -> " · $n ${providersMediaLabel(k)}" }.joinToString(""),
        ) {
            ProvidersModels(p)
        }

        val failures = detail?.recentErrors.orEmpty().providersGrouped()
        if (failures.isNotEmpty()) {
            ProvidersPanel(stringResource(Res.string.magpie_providers_failures)) {
                failures.forEachIndexed { i, e ->
                    if (i > 0) MagpieDivider()
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MagpiePill(e.status.ifBlank { stringResource(Res.string.magpie_providers_failed_word) }, MagpieTone.Bad)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                (e.text.ifBlank { if (e.status.isNotBlank() && e.status.all { it.isDigit() }) stringResource(Res.string.magpie_providers_http_no_reason, e.status) else stringResource(Res.string.magpie_providers_no_reason) }) +
                                    if (e.count > 1) " · ${e.count}×" else "",
                                style = Theme[typography][bodySmall],
                                color = Theme[colors][text],
                            )
                            val meta = listOf(e.models.joinToString(", "), e.app).filter { it.isNotBlank() }.joinToString(" · ")
                            if (meta.isNotBlank()) Text(meta, style = Theme[typography][caption], color = Theme[colors][textTertiary])
                        }
                        e.t?.let { Text(magpieAgo(it), style = Theme[typography][caption], color = Theme[colors][textTertiary]) }
                    }
                }
            }
        }

        val foot = listOfNotNull(
            stringResource(Res.string.magpie_providers_id, p.id),
            detail?.modelsFetchedAt?.let { stringResource(Res.string.magpie_providers_models_read, magpieAgo(it)) },
            detail?.vendor?.let { v -> stringResource(Res.string.magpie_providers_vendor_status, v.name, if (v.level == "ok") stringResource(Res.string.magpie_providers_operational) else v.level) },
        )
        Text(foot.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        val dashboard = dashboardUrl.trimEnd('/')
        if (dashboard.isNotBlank()) {
            Button(
                stringResource(Res.string.magpie_providers_open_magpie),
                onClick = { runCatching { uri.openUri("$dashboard/?view=providers") } },
                variant = ButtonVariant.Outline,
                size = ButtonSize.Small,
                leadingIcon = Lucide.ExternalLink,
            )
        }
    }
}

@Composable
private fun ProvidersPanel(label: String, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        Modifier.fillMaxWidth().background(Theme[colors][well].copy(alpha = 0.45f), shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][textTertiary])
        content()
    }
}

@Composable
private fun ProvidersUseTile(label: String, u: ProvidersUse?, modifier: Modifier) {
    val f = u?.failRate
    MagpieStatTile(
        MagpieStat(
            u?.calls?.let { magpieCount(it) } ?: "0",
            label,
            if (u == null) stringResource(Res.string.magpie_providers_no_requests)
            else stringResource(Res.string.magpie_providers_use_line, providersFailPct(u), magpieUsd(u.cost), magpieCount(u.tokens)),
            when {
                f == null -> MagpieTone.Neutral
                f >= 0.2 -> MagpieTone.Bad
                f >= 0.05 -> MagpieTone.Warn
                else -> MagpieTone.Neutral
            },
        ),
        modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProvidersAccounts(d: ProvidersDetail) {
    if (d.quotas.isEmpty() && d.accounts.isEmpty()) {
        Text(stringResource(Res.string.magpie_providers_no_accounts), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        return
    }
    val shape = RoundedCornerShape(10.dp)
    d.quotas.forEach { q ->
        Column(
            Modifier.fillMaxWidth()
                .border(1.dp, if (q.error.isNullOrBlank()) Theme[colors][stroke] else MagpieTone.Bad.color().copy(alpha = 0.4f), shape)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(
                    q.label.removeSuffix("…").ifBlank { stringResource(Res.string.magpie_providers_account) } + if (q.label.endsWith("…")) "…" else "",
                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                    color = Theme[colors][text],
                )
                if (q.plan.isNotBlank()) Text(q.plan, style = Theme[typography][caption], color = Theme[colors][textSecondary])
                if (q.serving) MagpiePill(stringResource(Res.string.magpie_quotas_flag_serving), MagpieTone.Good)
                if (!q.error.isNullOrBlank()) MagpiePill(stringResource(Res.string.magpie_quotas_flag_error), MagpieTone.Bad)
                q.lastServedAt?.let { Text(stringResource(Res.string.magpie_providers_used_ago, magpieAgo(it)), style = Theme[typography][caption], color = Theme[colors][textTertiary]) }
            }
            q.error?.takeIf { it.isNotBlank() }?.let { Text(it, style = Theme[typography][caption], color = MagpieTone.Bad.color()) }
            q.balance?.takeIf { it.isNotBlank() }?.let { b ->
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    b.split(" · ").forEach { MagpiePill(it) }
                }
            }
            if (q.windows.isNotEmpty()) {
                q.windows.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        pair.forEach { w -> MagpieProvidersWindow(w.name, w, Modifier.weight(1f)) }
                        if (pair.size == 1) Box(Modifier.weight(1f))
                    }
                }
            }
        }
    }
    if (d.accounts.isNotEmpty() && d.quotas.isEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            d.accounts.forEach { a ->
                Row(
                    Modifier.border(1.dp, Theme[colors][stroke], RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    UnstyledIcon(if (a.key) Lucide.Key else Lucide.User, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(11.dp))
                    Text(
                        a.label + (a.plan.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") + if (a.on) "" else " · " + stringResource(Res.string.magpie_providers_off),
                        style = Theme[typography][caption],
                        color = Theme[colors][textSecondary],
                    )
                }
            }
        }
    }
    if (d.accounts.isNotEmpty()) {
        Text(
            stringResource(Res.string.magpie_providers_connected_on, d.accounts.size, d.accounts.count { it.on }),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
    }
}

@Composable
private fun ProvidersModels(p: ProvidersProvider) {
    val ids = remember(p.modelIds) { p.modelIds.sortedBy { it.lowercase() } }
    if (ids.isEmpty()) {
        Text(
            stringResource(
                when {
                    (p.models["none"] ?: 0) > 0 -> Res.string.magpie_providers_models_usage_only_long
                    p.mediaModels.isNotEmpty() -> Res.string.magpie_providers_models_other_long
                    else -> Res.string.magpie_providers_models_none_long
                },
            ),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
        return
    }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(copied) {
        if (copied != null) {
            delay(2_000)
            copied = null
        }
    }
    val search = rememberTextFieldState()
    val needle = search.text.toString().trim().lowercase()
    val shown = if (needle.isEmpty()) ids else ids.filter { needle in it.lowercase() }
    val copyAllWords = stringResource(Res.string.magpie_providers_copied_all, ids.size)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ids.size > 8) {
            TextField(state = search, modifier = Modifier.weight(1f), placeholder = stringResource(Res.string.magpie_providers_filter_models), leadingIcon = Lucide.Search, clearable = true)
        } else {
            Text(stringResource(Res.string.magpie_providers_tap_copy), style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
        }
        Button(
            stringResource(Res.string.magpie_providers_copy_all),
            onClick = {
                scope.launch {
                    clipboard.setClipEntry(plainTextClipEntry(ids.joinToString("\n")))
                    copied = copyAllWords
                }
            },
            variant = ButtonVariant.Ghost,
            size = ButtonSize.Small,
            leadingIcon = Lucide.Copy,
        )
    }
    copied?.let { MagpieNotice(it, MagpieTone.Good) }
    val copiedWords = stringResource(Res.string.magpie_providers_copied)
    Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScrollWithBar()) {
        shown.forEach { m ->
            Row(
                Modifier.fillMaxWidth()
                    .clickable {
                        scope.launch {
                            clipboard.setClipEntry(plainTextClipEntry(m))
                            copied = "$copiedWords · $m"
                        }
                    }
                    .padding(horizontal = 4.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(m, style = Theme[typography][caption].copy(fontFamily = FontFamily.Monospace), color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
                UnstyledIcon(Lucide.Copy, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(11.dp))
            }
        }
        if (shown.isEmpty()) MagpieEmpty(stringResource(Res.string.magpie_providers_no_model_match, needle))
    }
    if (p.modelIdsMore > 0 || p.mediaModels.isNotEmpty()) {
        Text(
            listOfNotNull(
                p.modelIdsMore.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_providers_models_more, it) },
                if (p.mediaModels.isNotEmpty()) stringResource(Res.string.magpie_providers_media_in_catalogue) else null,
            ).joinToString(" "),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
    }
}

// ── logos ──

private sealed interface ProvidersShape {
    class Shape(val path: Path, val fill: Boolean, val strokeWidth: Float?) : ProvidersShape
    class Circle(val cx: Float, val cy: Float, val r: Float) : ProvidersShape
    class Rect(val x: Float, val y: Float, val w: Float, val h: Float, val rx: Float, val ry: Float) : ProvidersShape
}

private class ProvidersLogo(val minX: Float, val minY: Float, val w: Float, val h: Float, val shapes: List<ProvidersShape>, val bg: Boolean)

/** A logo from `/providers/icons` as shapes: SVG paths, circles and rects, with an optional transform matrix. */
private fun providersLogo(icon: ProvidersIcon): ProvidersLogo? = runCatching {
    val vb = icon.vb.trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
    if (vb.size != 4 || vb[2] <= 0 || vb[3] <= 0) return null
    val shapes = icon.els.mapNotNull { e ->
        when (e.t) {
            "path" -> {
                val d = e.attr("d") ?: return@mapNotNull null
                val path = PathParser().parsePathString(providersSvgPath(d)).toPath()
                if (e.attr("fill-rule") == "evenodd" || e.attr("clip-rule") == "evenodd") path.fillType = PathFillType.EvenOdd
                providersMatrix(e.attr("transform"))?.let { path.transform(it) }
                val stroked = e.attr("stroke") != null
                ProvidersShape.Shape(path, fill = e.attr("fill") != "none", strokeWidth = if (stroked) e.number("stroke-width") ?: 1f else null)
            }
            "circle" -> ProvidersShape.Circle(e.number("cx") ?: 0f, e.number("cy") ?: 0f, e.number("r") ?: return@mapNotNull null)
            "rect" -> ProvidersShape.Rect(
                e.number("x") ?: 0f, e.number("y") ?: 0f,
                e.number("width") ?: return@mapNotNull null, e.number("height") ?: return@mapNotNull null,
                e.number("rx") ?: e.number("ry") ?: 0f, e.number("ry") ?: e.number("rx") ?: 0f,
            )
            else -> null
        }
    }
    if (shapes.isEmpty()) null else ProvidersLogo(vb[0], vb[1], vb[2], vb[3], shapes, icon.bg)
}.getOrNull()

/** An SVG `matrix(a b c d e f)`, `translate(x y)` or `scale(x y)` transform; null for none or another kind. */
private fun providersMatrix(transform: String?): Matrix? {
    val t = transform?.trim() ?: return null
    val n = Regex("-?\\d*\\.?\\d+(?:[eE][-+]?\\d+)?").findAll(t.substringAfter('(')).map { it.value.toFloat() }.toList()
    val m = Matrix()
    when {
        t.startsWith("matrix") && n.size == 6 -> {
            m[0, 0] = n[0]; m[0, 1] = n[1]; m[1, 0] = n[2]; m[1, 1] = n[3]; m[3, 0] = n[4]; m[3, 1] = n[5]
        }
        t.startsWith("translate") && n.isNotEmpty() -> { m[3, 0] = n[0]; m[3, 1] = n.getOrElse(1) { 0f } }
        t.startsWith("scale") && n.isNotEmpty() -> { m[0, 0] = n[0]; m[1, 1] = n.getOrElse(1) { n[0] } }
        else -> return null
    }
    return m
}

/**
 * A provider's logo on a rounded tile: its SVG shapes from `/providers/icons` when it has one, else its initials on
 * a tint of its own; greyed out when it's [off].
 */
@Composable
internal fun MagpieProvidersIcon(id: String, name: String, icon: ProvidersIcon?, off: Boolean, size: Dp = 34.dp) {
    val logo = remember(icon) { icon?.let(::providersLogo) }
    val tint = magpieSeriesColor(id.fold(0) { h, c -> h * 31 + c.code })
    val ink = Theme[colors][text]
    val tile = Theme[colors][well]
    val shape = RoundedCornerShape(size * 0.3f)
    val alpha = if (off) 0.5f else 1f
    Box(
        Modifier
            .size(size)
            .then(
                when {
                    logo == null -> Modifier.background(tint.copy(alpha = 0.16f * alpha), shape)
                    logo.bg -> Modifier
                    else -> Modifier.background(tile, shape).border(1.dp, Theme[colors][stroke], shape)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (logo == null) {
            Text(
                providersMonogram(name),
                style = Theme[typography][caption].copy(fontSize = if (size < 30.dp) 10.sp else 12.sp, fontWeight = FontWeight.Bold),
                color = (if (off) ink.copy(alpha = 0.5f) else tint),
            )
        } else {
            val inner = if (logo.bg) size else size * 0.56f
            Canvas(Modifier.size(inner)) {
                val s = minOf(this.size.width / logo.w, this.size.height / logo.h)
                val dx = (this.size.width - logo.w * s) / 2 - logo.minX * s
                val dy = (this.size.height - logo.h * s) / 2 - logo.minY * s
                translate(dx, dy) {
                    scale(s, s, pivot = Offset.Zero) {
                        // An SVG draws nothing outside its view box.
                        clipRect(logo.minX, logo.minY, logo.minX + logo.w, logo.minY + logo.h) {
                        logo.shapes.forEachIndexed { i, sh ->
                            val color = (if (logo.bg && i == 0) tile else ink).copy(alpha = alpha)
                            when (sh) {
                                is ProvidersShape.Shape -> {
                                    if (sh.fill) drawPath(sh.path, color, style = Fill)
                                    if (sh.strokeWidth != null) drawPath(sh.path, color, style = Stroke(sh.strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                }
                                is ProvidersShape.Circle -> drawCircle(color, sh.r, Offset(sh.cx, sh.cy))
                                is ProvidersShape.Rect -> drawRoundRect(color, Offset(sh.x, sh.y), Size(sh.w, sh.h), CornerRadius(sh.rx, sh.ry))
                            }
                        }
                        }
                    }
                }
            }
        }
    }
}
