package dev.hermeskotlin.wear

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.tiles.TileService
import dev.hermeskotlin.wearlink.ChatList
import dev.hermeskotlin.wearlink.WatchRing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/*
 * Luna's tile, as the mockup's watch tile draws it (luna-moonlight.html, "Watch app and tile"): the name at the top, a
 * large gold moon with the voice wave that starts a call, and chips that count what's waiting ("2 chats", "1 approval").
 * The counts are only what the watch really knows: chats with activity today in the last list the phone sent, and the
 * approvals and questions ringing now. With nothing to count it shows the last reply's first lines, as it did before.
 */

/** What the tile counts: chats active today, and the approvals and questions Hermes is ringing about now. */
internal data class LunaTileCounts(val chatsToday: Int = 0, val approvals: Int = 0, val questions: Int = 0)

/** One chip: how many, the plural that says it, and the one a screen reader says. */
internal data class LunaTileChip(val count: Int, @PluralsRes val label: Int, @PluralsRes val spoken: Int)

/** The chips for [counts], at most two (the round screen's width): chats first, then approvals, then questions. */
internal fun lunaTileChips(counts: LunaTileCounts): List<LunaTileChip> = listOfNotNull(
    LunaTileChip(counts.chatsToday, R.plurals.luna_wear_tile_chats, R.plurals.luna_wear_tile_chats_today).takeIf { counts.chatsToday > 0 },
    LunaTileChip(counts.approvals, R.plurals.luna_wear_tile_approvals, R.plurals.luna_wear_tile_approvals).takeIf { counts.approvals > 0 },
    LunaTileChip(counts.questions, R.plurals.luna_wear_tile_questions, R.plurals.luna_wear_tile_questions).takeIf { counts.questions > 0 },
).take(2)

/** How many of [list]'s chats had activity on [today] (in [zone]); bots aren't chats. */
internal fun chatsActiveOn(list: ChatList, today: LocalDate, zone: ZoneId): Int = list.chats.count { chat ->
    val at = chat.activityAt ?: return@count false
    Instant.ofEpochMilli((at * 1000).toLong()).atZone(zone).toLocalDate() == today
}

/** The approvals and questions (an agent wanting to talk counts as one) ringing in [ringing]. */
internal fun ringCounts(ringing: Collection<WatchRing>): Pair<Int, Int> =
    ringing.count { it.approval && !it.agent } to ringing.count { !it.approval || it.agent }

/**
 * The count of today's chats, kept on the watch so the tile can show it between the phone's lists. Stored with its
 * day: tomorrow it counts for nothing until a new list comes.
 */
internal class LunaTileNotes(context: Context) {
    private val prefs = context.getSharedPreferences("luna_tile", Context.MODE_PRIVATE)

    /** Today's count, or 0 when the last one was noted another day. */
    fun chatsToday(today: LocalDate = LocalDate.now()): Int =
        if (prefs.getString(DAY, null) == today.toString()) prefs.getInt(CHATS, 0) else 0

    /** Notes [count] for [today]; true when that changes what the tile shows. */
    fun noteChats(count: Int, today: LocalDate = LocalDate.now()): Boolean {
        if (chatsToday(today) == count && prefs.getString(DAY, null) == today.toString()) return false
        prefs.edit().putString(DAY, today.toString()).putInt(CHATS, count).apply()
        return true
    }

    private companion object {
        const val DAY = "chats_day"
        const val CHATS = "chats_today"
    }
}

/** Asks the system to draw the tile again. */
internal fun requestLunaTile(context: Context) {
    runCatching { TileService.getUpdater(context).requestUpdate(AskTileService::class.java) }
}

/** Keeps the tile's counts current: a new chat list notes today's chats; a ring starting or ending redraws it. */
internal fun followForLunaTile(context: Context, chats: StateFlow<ChatList?>, ringing: StateFlow<Map<String, WatchRing>>, scope: CoroutineScope) {
    val notes = LunaTileNotes(context)
    scope.launch {
        chats.filterNotNull().collect { list ->
            if (list.error == null && notes.noteChats(chatsActiveOn(list, LocalDate.now(), ZoneId.systemDefault()))) requestLunaTile(context)
        }
    }
    scope.launch {
        ringing.map { ringCounts(it.values) }.distinctUntilChanged().drop(1).collect { requestLunaTile(context) }
    }
}

/** What the tile is drawn with: its counts, the last reply (shown when there's nothing to count), and the accent. */
internal class LunaTileModel(val counts: LunaTileCounts, val lastReply: String?, val fill: Int, val onFill: Int)

/**
 * The tile's layout for [model]: "Luna" over a gold moon that starts a call ([call]), then the counts as chips, which
 * open the app ([open]), or the last reply's first two lines. [wave] is the image resource id of the voice wave.
 */
internal fun lunaTileLayout(
    context: Context,
    model: LunaTileModel,
    call: ModifiersBuilders.Clickable,
    open: ModifiersBuilders.Clickable,
    wave: String,
    sphere: String? = null,
): LayoutElementBuilders.LayoutElement {
    // In Luna's own gold the moon is the lit sphere in its glow ([sphere], an image); another accent the phone sent is
    // a flat disc in that accent, as before.
    val lit = sphere != null && model.fill == TILE_GOLD
    val moon = LayoutElementBuilders.Box.Builder()
        .setWidth(dp(TILE_MOON))
        .setHeight(dp(TILE_MOON))
        .setModifiers(
            ModifiersBuilders.Modifiers.Builder()
                .setClickable(call)
                .apply { if (!lit) setBackground(round(model.fill, TILE_MOON)) }
                .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription(context.getString(R.string.wear_call_hermes)).build())
                .build(),
        )
        .addContent(
            LayoutElementBuilders.Image.Builder()
                .setResourceId(wave)
                .setColorFilter(LayoutElementBuilders.ColorFilter.Builder().setTint(argb(model.onFill)).build())
                .setWidth(dp(TILE_WAVE))
                .setHeight(dp(TILE_WAVE))
                .build(),
        )
        .build()
    // The moon's glow: the accent at a quarter, as a soft ring round it.
    val glow = LayoutElementBuilders.Box.Builder()
        .setWidth(dp(TILE_GLOW))
        .setHeight(dp(TILE_GLOW))
        .apply {
            if (lit) {
                addContent(LayoutElementBuilders.Image.Builder().setResourceId(sphere!!).setWidth(dp(TILE_GLOW)).setHeight(dp(TILE_GLOW)).build())
            } else {
                setModifiers(ModifiersBuilders.Modifiers.Builder().setBackground(round(softRing(model.fill), TILE_GLOW)).build())
            }
        }
        .addContent(moon)
        .build()
    val chips = lunaTileChips(model.counts)
    val below: LayoutElementBuilders.LayoutElement = if (chips.isNotEmpty()) {
        val row = LayoutElementBuilders.Row.Builder().setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
        chips.forEachIndexed { i, chip ->
            if (i > 0) row.addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(6f)).build())
            row.addContent(chipOf(context, chip, open))
        }
        row.build()
    } else {
        // Two lines: a third would run into the round edge.
        text(model.lastReply ?: context.getString(R.string.wear_start_call), TILE_BODY, if (model.lastReply != null) TILE_TEXT else TILE_MUTED, maxLines = 2)
    }
    val column = LayoutElementBuilders.Column.Builder()
        .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
        .addContent(text(context.getString(R.string.app_name), TILE_LABEL, TILE_SECONDARY, maxLines = 1, bold = true))
        .addContent(spacer(4f))
        .addContent(glow)
        .addContent(spacer(6f))
        .addContent(below)
        .build()
    return LayoutElementBuilders.Box.Builder()
        .setWidth(expand())
        .setHeight(expand())
        .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
        .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
        .addContent(column)
        .build()
}

/** A count as a glass chip, its number in gold and its words in the text colour (the mockup's `.wchip`). */
private fun chipOf(context: Context, chip: LunaTileChip, open: ModifiersBuilders.Clickable): LayoutElementBuilders.LayoutElement {
    val words = context.resources.getQuantityString(chip.label, chip.count, chip.count)
    val number = chip.count.toString()
    val at = words.indexOf(number)
    val spans = LayoutElementBuilders.Spannable.Builder()
    fun span(value: String, color: Int) {
        if (value.isEmpty()) return
        spans.addSpan(
            LayoutElementBuilders.SpanText.Builder()
                .setText(value)
                .setFontStyle(
                    LayoutElementBuilders.FontStyle.Builder()
                        .setSize(sp(TILE_CHIP))
                        .setWeight(LayoutElementBuilders.FONT_WEIGHT_MEDIUM)
                        .setColor(argb(color))
                        .build(),
                )
                .build(),
        )
    }
    if (at < 0) {
        span(words, TILE_TEXT)
    } else {
        span(words.substring(0, at), TILE_TEXT)
        span(number, TILE_GOLD_TEXT)
        span(words.substring(at + number.length), TILE_TEXT)
    }
    return LayoutElementBuilders.Box.Builder()
        .setHeight(dp(28f))
        .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
        .setModifiers(
            ModifiersBuilders.Modifiers.Builder()
                .setClickable(open)
                .setBackground(
                    ModifiersBuilders.Background.Builder()
                        .setColor(argb(TILE_GLASS))
                        .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(14f)).build())
                        .build(),
                )
                .setPadding(ModifiersBuilders.Padding.Builder().setStart(dp(10f)).setEnd(dp(10f)).build())
                .setSemantics(
                    ModifiersBuilders.Semantics.Builder()
                        .setContentDescription(context.resources.getQuantityString(chip.spoken, chip.count, chip.count))
                        .build(),
                )
                .build(),
        )
        .addContent(spans.setMaxLines(1).build())
        .build()
}

private fun round(color: Int, size: Float) = ModifiersBuilders.Background.Builder()
    .setColor(argb(color))
    .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(size / 2)).build())
    .build()

private fun text(value: String, size: Float, color: Int, maxLines: Int, bold: Boolean = false) = LayoutElementBuilders.Text.Builder()
    .setText(value)
    .setMaxLines(maxLines)
    .setMultilineAlignment(LayoutElementBuilders.TEXT_ALIGN_CENTER)
    .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE)
    .setFontStyle(
        LayoutElementBuilders.FontStyle.Builder()
            .setSize(sp(size))
            .setColor(argb(color))
            .apply { if (bold) setWeight(LayoutElementBuilders.FONT_WEIGHT_MEDIUM) }
            .build(),
    )
    .setModifiers(ModifiersBuilders.Modifiers.Builder().setPadding(ModifiersBuilders.Padding.Builder().setStart(dp(24f)).setEnd(dp(24f)).build()).build())
    .build()

private fun spacer(height: Float) = LayoutElementBuilders.Spacer.Builder().setHeight(dp(height)).build()

/** A launch of [MainActivity], with [call] set when it should start a call. */
internal fun lunaTileLaunch(context: Context, id: String, call: Boolean): ModifiersBuilders.Clickable {
    val activity = ActionBuilders.AndroidActivity.Builder()
        .setPackageName(context.packageName)
        .setClassName(MainActivity::class.java.name)
        .apply { if (call) addKeyToExtraMapping(MainActivity.EXTRA_CALL, ActionBuilders.AndroidBooleanExtra.Builder().setValue(true).build()) }
        .build()
    return ModifiersBuilders.Clickable.Builder()
        .setId(id)
        .setOnClick(ActionBuilders.LaunchAction.Builder().setAndroidActivity(activity).build())
        .build()
}

/** Luna's gold and the ink on it, until the phone sends its accent. */
internal const val TILE_GOLD = 0xFFF2CE86.toInt()
internal const val TILE_ON_GOLD = 0xFF1D1405.toInt()
private const val TILE_GOLD_TEXT = 0xFFF6DBA5.toInt()
private const val TILE_TEXT = 0xFFEEF1F8.toInt()
private const val TILE_SECONDARY = 0xFFAAB3C8.toInt()
private const val TILE_MUTED = 0xFF8791AB.toInt()
private const val TILE_GLASS = 0xFF1C1E25.toInt()
private const val TILE_MOON = 76f
private const val TILE_GLOW = 92f
private const val TILE_WAVE = 32f
private const val TILE_LABEL = 12f
private const val TILE_BODY = 14f
private const val TILE_CHIP = 12f
