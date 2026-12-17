package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.proactive.ProactiveAutonomy
import dev.hermeskotlin.core.proactive.ProactiveCheckInPlan
import dev.hermeskotlin.core.proactive.ProactiveCheckInTrouble
import dev.hermeskotlin.core.proactive.ProactiveCheckIns
import dev.hermeskotlin.core.proactive.ProactivePace
import dev.hermeskotlin.core.proactive.ProactivePreferences
import dev.hermeskotlin.core.proactive.ProactiveSlot
import dev.hermeskotlin.core.proactive.ProactiveStore
import dev.hermeskotlin.core.proactive.proactiveCheckInTrouble
import dev.hermeskotlin.core.proactive.proactiveGatewayClock
import dev.hermeskotlin.core.proactive.proactiveNextCheckIn
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What saving the check-ins will do on the gateway: jobs to make, change and delete. */
internal data class CheckInChanges(
    val create: List<ProactiveSlot>,
    val update: List<ProactiveSlot>,
    val delete: List<ProactiveSlot>,
    /** Slots switched on that can't run: their time is in quiet hours. */
    val blocked: List<ProactiveSlot>,
) {
    val none: Boolean get() = create.isEmpty() && update.isEmpty() && delete.isEmpty()
}

/** What [plan] (the slots switched on in it) changes about the gateway's [jobs]. */
internal fun checkInChanges(plan: ProactiveCheckInPlan, jobs: Map<ProactiveSlot, CronJob>): CheckInChanges {
    val on = plan.slots.keys
    val runnable = on.filter { ProactiveCheckIns.schedule(it, plan) != null }
    return CheckInChanges(
        create = runnable.filter { it !in jobs },
        update = runnable.filter { it in jobs },
        delete = jobs.keys.filter { it !in runnable },
        blocked = on.filter { it !in runnable },
    )
}

/**
 * The check-ins: morning, midday and evening, and a radar that looks in through the active hours; on which days,
 * quiet hours, whether they may act or only prepare, and the user's preferences in four parts. Saved as ordinary
 * cron jobs after a confirmation (each run is a paid model turn); a check-in stays silent unless something needs the
 * user. Shows the next check-in on the gateway's clock and what went wrong with any lately.
 */
@Composable
internal fun CheckInsView(gateway: GatewayUrl) {
    val cron = remember { proactiveKoin<CronApi>() } ?: return ProactiveNote(stringResource(Res.string.proactive_unavailable))
    val store = remember { proactiveKoin<ProactiveStore>() }
    val appSettings = rememberProactiveSettingsStore()?.settings?.value ?: AppSettings()
    val scope = rememberCoroutineScope()
    var jobs by remember(gateway) { mutableStateOf<Map<ProactiveSlot, CronJob>?>(null) }
    var offline by remember { mutableStateOf(false) }
    var loads by remember { mutableIntStateOf(0) }
    var plan by remember(gateway) { mutableStateOf(ProactiveCheckInPlan(quietFrom = appSettings.quietFrom, quietUntil = appSettings.quietUntil)) }
    var confirm by remember { mutableStateOf<CheckInChanges?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var pausedUntil by remember(gateway) { mutableStateOf(0L) }
    val tell = remember { TextFieldState() }
    val never = remember { TextFieldState() }
    val whenField = remember { TextFieldState() }
    val how = remember { TextFieldState() }

    LaunchedEffect(gateway, loads) {
        when (val listed = cron.jobs(gateway)) {
            is ApiResult.Success -> {
                val found = ProactiveCheckIns.find(listed.value)
                jobs = found
                offline = false
                pausedUntil = store?.checkInsPausedUntil(gateway.value) ?: 0
                // Paused from here until tomorrow, and tomorrow has come: they go on again.
                if (pausedUntil in 1..proactiveNow()) {
                    found.values.filter { it.paused }.forEach { cron.resume(gateway, it.id, it.profile) }
                    store?.setCheckInsPausedUntil(gateway.value, 0)
                    pausedUntil = 0
                    loads++
                }
                if (loads == 0 || found.isNotEmpty()) {
                    plan = ProactiveCheckIns.planOf(found, plan)
                    tell.setTextAndPlaceCursorAtEnd(plan.preferences.tellMe)
                    never.setTextAndPlaceCursorAtEnd(plan.preferences.never)
                    whenField.setTextAndPlaceCursorAtEnd(plan.preferences.`when`)
                    how.setTextAndPlaceCursorAtEnd(plan.preferences.how)
                }
            }
            else -> offline = true
        }
    }
    val current = jobs
    Column(Modifier.fillMaxSize().verticalScrollWithBar().then(TodayListPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        problem?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
        if (offline) {
            ProactiveNote(stringResource(Res.string.proactive_offline)) {
                Button(stringResource(Res.string.proactive_retry), onClick = { loads++ }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
            }
            return@Column
        }
        if (current == null) {
            Spinner()
            return@Column
        }
        CheckInStatus(current, pausedUntil, busy, onPause = {
            scope.launch {
                busy = true
                current.values.filter { !it.paused }.forEach { cron.pause(gateway, it.id, it.profile) }
                store?.setCheckInsPausedUntil(gateway.value, nextMidnight())
                busy = false
                loads++
            }
        }, onResume = {
            scope.launch {
                busy = true
                current.values.filter { it.paused }.forEach { cron.resume(gateway, it.id, it.profile) }
                store?.setCheckInsPausedUntil(gateway.value, 0)
                busy = false
                loads++
            }
        })
        ProactiveCard(stringResource(Res.string.proactive_checkins_when)) {
            for (slot in ProactiveSlot.entries) SlotRow(slot, plan) { plan = it }
            Text(stringResource(Res.string.proactive_checkins_days), style = Theme[typography][body], color = Theme[colors][text])
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DAY_NAMES.forEachIndexed { i, name ->
                    val day = i + 1
                    Chip(stringResource(name), selected = day in plan.days, onClick = {
                        plan = plan.copy(days = if (day in plan.days) plan.days - day else plan.days + day)
                    })
                }
            }
            Text(stringResource(Res.string.proactive_checkins_quiet), style = Theme[typography][body], color = Theme[colors][text])
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((from, until) in QUIET_CHOICES) {
                    val label = if (from == until) stringResource(Res.string.proactive_none) else "${hm(from)}–${hm(until)}"
                    Chip(label, selected = plan.quietFrom == from && plan.quietUntil == until, onClick = { plan = plan.copy(quietFrom = from, quietUntil = until) })
                }
            }
            Text(stringResource(Res.string.proactive_checkins_autonomy), style = Theme[typography][body], color = Theme[colors][text])
            val prepare = stringResource(Res.string.proactive_checkins_prepare)
            val act = stringResource(Res.string.proactive_checkins_act)
            SegmentedControl(
                options = ProactiveAutonomy.entries,
                selected = plan.autonomy,
                onSelect = { plan = plan.copy(autonomy = it) },
                optionLabel = { if (it == ProactiveAutonomy.Prepare) prepare else act },
            )
        }
        ProactiveCard(stringResource(Res.string.proactive_checkins_prefs)) {
            Text(stringResource(Res.string.proactive_checkins_prefs_detail), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            TextField(tell, label = stringResource(Res.string.proactive_prefs_tell), singleLine = false, maxLines = 6)
            TextField(never, label = stringResource(Res.string.proactive_prefs_never), singleLine = false, maxLines = 6)
            TextField(whenField, label = stringResource(Res.string.proactive_prefs_when), singleLine = false, maxLines = 4)
            TextField(how, label = stringResource(Res.string.proactive_prefs_how), singleLine = false, maxLines = 4)
        }
        Text(stringResource(Res.string.proactive_checkins_paid), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        Button(
            stringResource(Res.string.proactive_checkins_save),
            loading = busy,
            enabled = !busy,
            onClick = {
                plan = plan.copy(preferences = ProactivePreferences(tell.text.toString(), never.text.toString(), whenField.text.toString(), how.text.toString()))
                confirm = checkInChanges(plan, current)
            },
        )
    }
    val changes = confirm
    if (changes != null) {
        Dialog(
            visible = true,
            onDismissRequest = { confirm = null },
            title = stringResource(Res.string.proactive_checkins_confirm_title),
            message = checkInChangesWords(changes, plan),
            actions = {
                Button(stringResource(Res.string.proactive_cancel), onClick = { confirm = null }, variant = ButtonVariant.Ghost)
                Button(stringResource(Res.string.proactive_save), onClick = {
                    confirm = null
                    scope.launch {
                        val held = current ?: return@launch
                        busy = true
                        problem = applyCheckIns(cron, gateway, plan, held, changes)
                        busy = false
                        loads++
                    }
                })
            },
        )
    }
}

/** Makes, changes and deletes the check-in jobs; the first failure's words, or null when all went. */
private suspend fun applyCheckIns(
    cron: CronApi,
    gateway: GatewayUrl,
    plan: ProactiveCheckInPlan,
    jobs: Map<ProactiveSlot, CronJob>,
    changes: CheckInChanges,
): String? {
    // A check-in runs on the bot's own model, with its tools: the faster summary model is for summaries.
    val model = dev.hermeskotlin.core.proactive.ProactiveModel(null, null)
    for (slot in changes.create) {
        val draft = ProactiveCheckIns.draft(slot, plan, model) ?: continue
        val made = cron.create(gateway, draft)
        if (made !is ApiResult.Success) return failure(made)
        proactiveFollow(gateway, made.value.id)
    }
    for (slot in changes.update) {
        val job = jobs.getValue(slot)
        val draft = ProactiveCheckIns.draft(slot, plan, model) ?: continue
        val changed = cron.update(gateway, job.id, mapOf("prompt" to draft.prompt, "schedule" to draft.schedule), job.profile)
        if (changed !is ApiResult.Success) return failure(changed)
    }
    for (slot in changes.delete) {
        val job = jobs.getValue(slot)
        val gone = cron.delete(gateway, job.id, job.profile)
        if (gone !is ApiResult.Success) return failure(gone)
    }
    return null
}

private fun failure(result: ApiResult<*>): String = when (result) {
    is ApiResult.Failed -> result.message
    is ApiResult.Unavailable -> result.message
    else -> result.toString()
}

@Composable
private fun checkInChangesWords(changes: CheckInChanges, plan: ProactiveCheckInPlan): String {
    val parts = ArrayList<String>()
    val names = ProactiveSlot.entries.associateWith { slotName(it) }
    fun line(slot: ProactiveSlot): String = ProactiveCheckIns.schedule(slot, plan)?.let { "${names.getValue(slot)} ($it)" } ?: names.getValue(slot)
    if (changes.create.isNotEmpty()) parts += stringResource(Res.string.proactive_checkins_will_create, changes.create.joinToString(", ") { line(it) })
    if (changes.update.isNotEmpty()) parts += stringResource(Res.string.proactive_checkins_will_update, changes.update.joinToString(", ") { line(it) })
    if (changes.delete.isNotEmpty()) parts += stringResource(Res.string.proactive_checkins_will_delete, changes.delete.joinToString(", ") { names.getValue(it) })
    if (changes.blocked.isNotEmpty()) parts += stringResource(Res.string.proactive_checkins_blocked, changes.blocked.joinToString(", ") { names.getValue(it) })
    if (changes.none) parts += stringResource(Res.string.proactive_checkins_nothing)
    parts += stringResource(Res.string.proactive_checkins_paid)
    return parts.joinToString("\n\n")
}

@Composable
private fun slotName(slot: ProactiveSlot): String = stringResource(
    when (slot) {
        ProactiveSlot.Morning -> Res.string.proactive_slot_morning
        ProactiveSlot.Midday -> Res.string.proactive_slot_midday
        ProactiveSlot.Evening -> Res.string.proactive_slot_evening
        ProactiveSlot.Radar -> Res.string.proactive_slot_radar
    },
)

@Composable
private fun SlotRow(slot: ProactiveSlot, plan: ProactiveCheckInPlan, onPlan: (ProactiveCheckInPlan) -> Unit) {
    val on = slot in plan.slots
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(slotName(slot), style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.weight(1f))
            Chip(stringResource(if (on) Res.string.proactive_on else Res.string.proactive_off), selected = on, onClick = {
                onPlan(plan.copy(slots = if (on) plan.slots - slot else plan.slots + (slot to slot.defaultMinute)))
            })
        }
        if (on) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (slot == ProactiveSlot.Radar) {
                val paces = mapOf(
                    ProactivePace.Calm to Res.string.proactive_pace_calm,
                    ProactivePace.Steady to Res.string.proactive_pace_steady,
                    ProactivePace.Brisk to Res.string.proactive_pace_brisk,
                    ProactivePace.Close to Res.string.proactive_pace_close,
                )
                for ((pace, name) in paces) Chip(stringResource(name), selected = plan.pace == pace, onClick = { onPlan(plan.copy(pace = pace)) })
            } else {
                val minute = plan.slots[slot] ?: slot.defaultMinute
                for (choice in slotChoices(slot)) {
                    Chip(hm(choice), selected = minute == choice, onClick = { onPlan(plan.copy(slots = plan.slots + (slot to choice))) })
                }
            }
        }
    }
}

@Composable
private fun CheckInStatus(jobs: Map<ProactiveSlot, CronJob>, pausedUntil: Long, busy: Boolean, onPause: () -> Unit, onResume: () -> Unit) {
    ProactiveCard(stringResource(Res.string.proactive_checkins_status)) {
        if (jobs.isEmpty()) {
            Text(stringResource(Res.string.proactive_checkins_none), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            return@ProactiveCard
        }
        val next = proactiveNextCheckIn(jobs.values)
        val nextSlot = next?.let { ProactiveCheckIns.slotOf(it) }
        val clock = proactiveGatewayClock(next?.nextRunAt)
        Text(
            if (next != null && nextSlot != null && clock != null) {
                stringResource(Res.string.proactive_checkins_next, slotName(nextSlot), clock.first, clock.second)
            } else {
                stringResource(Res.string.proactive_checkins_no_next)
            },
            style = Theme[typography][body],
            color = Theme[colors][text],
        )
        for ((slot, job) in jobs) {
            val trouble = proactiveCheckInTrouble(job) ?: continue
            Text(
                stringResource(troubleWords(trouble), slotName(slot)) + (job.lastError ?: job.lastDeliveryError ?: job.pausedReason)?.let { " ($it)" }.orEmpty(),
                style = Theme[typography][bodySmall],
                color = Theme[colors][warning],
            )
        }
        val anyRunning = jobs.values.any { !it.paused }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (anyRunning) {
                Button(stringResource(Res.string.proactive_checkins_pause), onClick = onPause, size = ButtonSize.Small, variant = ButtonVariant.Secondary, enabled = !busy)
            } else {
                Button(stringResource(Res.string.proactive_checkins_resume), onClick = onResume, size = ButtonSize.Small, variant = ButtonVariant.Secondary, enabled = !busy)
            }
        }
        if (pausedUntil > 0) Text(stringResource(Res.string.proactive_checkins_paused_until), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        Text(stringResource(Res.string.proactive_checkins_where), style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

private fun troubleWords(trouble: ProactiveCheckInTrouble): StringResource = when (trouble) {
    ProactiveCheckInTrouble.Missed -> Res.string.proactive_trouble_missed
    ProactiveCheckInTrouble.Failed -> Res.string.proactive_trouble_failed
    ProactiveCheckInTrouble.Undelivered -> Res.string.proactive_trouble_undelivered
    ProactiveCheckInTrouble.PausedByGateway -> Res.string.proactive_trouble_paused
}

private fun slotChoices(slot: ProactiveSlot): List<Int> = when (slot) {
    ProactiveSlot.Morning -> listOf(6 * 60 + 30, 7 * 60, 7 * 60 + 30, 8 * 60, 9 * 60)
    ProactiveSlot.Midday -> listOf(12 * 60, 12 * 60 + 30, 13 * 60, 14 * 60)
    ProactiveSlot.Evening -> listOf(17 * 60, 18 * 60, 19 * 60, 20 * 60, 21 * 60)
    ProactiveSlot.Radar -> emptyList()
}

private val QUIET_CHOICES = listOf(22 * 60 to 7 * 60, 23 * 60 to 8 * 60, 21 * 60 to 6 * 60, 0 to 0)

private val DAY_NAMES = listOf(
    Res.string.proactive_day_mon, Res.string.proactive_day_tue, Res.string.proactive_day_wed, Res.string.proactive_day_thu,
    Res.string.proactive_day_fri, Res.string.proactive_day_sat, Res.string.proactive_day_sun,
)

internal fun hm(minute: Int) = "${(minute / 60).toString().padStart(2, '0')}:${(minute % 60).toString().padStart(2, '0')}"

/** The start of tomorrow on this device's clock, epoch ms. */
private fun nextMidnight(): Long {
    val now = proactiveNow()
    val at = localMoment(now)
    val sinceMidnight = (at.hour * 60 + at.minute) * 60_000L
    return now - sinceMidnight + 86_400_000L
}
