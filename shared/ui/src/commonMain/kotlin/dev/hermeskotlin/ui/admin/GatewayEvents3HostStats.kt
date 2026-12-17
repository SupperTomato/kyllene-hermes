package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.GevHostApi
import dev.hermeskotlin.core.admin.GevHostPressure
import dev.hermeskotlin.core.admin.GevPressure
import dev.hermeskotlin.core.admin.GevSeries
import dev.hermeskotlin.core.admin.SystemStats
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Maintenance › Live host: the gateway's computer every few seconds while the page is in sight (`/api/system/stats`),
 * CPU and memory with a short history line, disk, uptime and the Hermes process, plus its memory and disk pressure
 * (`/api/status`). Pause stops reading. Nothing is read with the page away; nothing shown where the route 404s.
 */
@Composable
internal fun GevLiveHostStats(gateway: GatewayUrl, profile: String?) {
    val api = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GevHostApi>() }.getOrNull() } ?: return
    var live by remember(gateway) { mutableStateOf(true) }
    var stats by remember(gateway) { mutableStateOf<SystemStats?>(null) }
    var cpu by remember(gateway) { mutableStateOf(GevSeries()) }
    var memory by remember(gateway) { mutableStateOf(GevSeries()) }
    var pressure by remember(gateway) { mutableStateOf(GevHostPressure()) }
    var missing by remember(gateway) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(gateway, profile, live) {
        if (!live) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var tick = 0
            while (true) {
                when (val read = api.systemStats(gateway)) {
                    is ApiResult.Success -> {
                        stats = read.value
                        cpu = cpu.plus(read.value.cpuPercent)
                        memory = memory.plus(read.value.memory?.percent)
                    }
                    // An older Hermes without the route: the section stays away.
                    is ApiResult.Failed -> if (read.status == 404 && stats == null) {
                        missing = true
                        return@repeatOnLifecycle
                    }
                    else -> Unit
                }
                // Pressure moves slowly: every tenth reading.
                if (tick % 10 == 0) (api.status(gateway, profile) as? ApiResult.Success)?.let { pressure = GevHostPressure.reconcile(pressure, it.value) }
                tick++
                delay(GEV_HOST_STATS_MS)
            }
        }
    }
    if (missing) return
    Section(stringResource(Res.string.gev_host_title)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(if (live) Res.string.gev_host_live else Res.string.gev_host_paused),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
                modifier = Modifier.weight(1f),
            )
            Button(
                stringResource(if (live) Res.string.gev_host_pause else Res.string.gev_host_resume),
                onClick = { live = !live },
                variant = ButtonVariant.Ghost,
                size = ButtonSize.Small,
                leadingIcon = if (live) Lucide.Pause else Lucide.Play,
            )
        }
        val now = stats ?: return@Section
        now.cpuPercent?.let {
            Divider()
            GevStatRow(stringResource(Res.string.gev_host_cpu), "${it.toInt()}%", cpu, Theme[colors][accent])
        }
        now.memory?.let {
            Divider()
            GevStatRow(
                stringResource(Res.string.gev_host_memory),
                "${it.percent?.toInt() ?: "?"}% · ${bytesText(it.used)} / ${bytesText(it.total)}",
                memory,
                gevPressureColor(pressure.memory) ?: Theme[colors][accent],
            )
        }
        now.disk?.let {
            Divider()
            AdminValueRow(
                stringResource(Res.string.gev_host_disk),
                "${it.percent?.toInt() ?: "?"}% · ${bytesText(it.used)} / ${bytesText(it.total)}",
                valueColor = gevPressureColor(pressure.disk),
            )
        }
        now.uptimeSeconds?.let {
            Divider()
            AdminValueRow(stringResource(Res.string.gev_host_uptime), stringResource(Res.string.gev_host_uptime_value, (it / 86_400).toInt(), (it / 3_600 % 24).toInt(), (it / 60 % 60).toInt()))
        }
        now.process?.let { process ->
            Divider()
            AdminValueRow(
                stringResource(Res.string.gev_host_process),
                listOfNotNull(
                    process.pid?.let { "PID $it" },
                    process.rss?.let { bytesText(it) },
                    process.threads?.let { stringResource(Res.string.gev_host_threads, it) },
                ).joinToString(" · ").ifBlank { "?" },
            )
        }
        if (pressure.suspectedOom) {
            Divider()
            AdminValueRow(stringResource(Res.string.gev_host_last_boot), stringResource(Res.string.gev_pressure_oom), valueColor = Theme[colors][warning])
        }
    }
}

@Composable
private fun gevPressureColor(pressure: GevPressure): Color? = when (pressure) {
    GevPressure.Critical -> Theme[colors][danger]
    GevPressure.Elevated -> Theme[colors][warning]
    else -> null
}

/** A number with its last readings drawn as a line, 0 to 100. */
@Composable
private fun GevStatRow(title: String, value: String, series: GevSeries, tint: Color) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][textColor])
            Text(value, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
        GevSparkline(series, tint, Modifier.width(96.dp).height(28.dp))
    }
}

@Composable
internal fun GevSparkline(series: GevSeries, tint: Color, modifier: Modifier = Modifier) {
    val values = series.values
    val baseline = Theme[colors][stroke]
    Canvas(modifier.clearAndSetSemantics {}) {
        drawLine(baseline, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
        if (values.size < 2) return@Canvas
        val step = size.width / (series.capacity - 1).coerceAtLeast(1)
        val start = size.width - step * (values.size - 1)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = start + step * i
            val y = size.height - (v.coerceIn(0.0, 100.0) / 100.0).toFloat() * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, tint, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private const val GEV_HOST_STATS_MS = 3_000L
