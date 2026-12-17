package dev.hermeskotlin.android.entry3

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.notify.BotShortcuts
import dev.hermeskotlin.core.entry3.Entry3Capture
import dev.hermeskotlin.core.entry3.Entry3ChatShortcut
import dev.hermeskotlin.core.entry3.Entry3ChatShortcuts
import dev.hermeskotlin.core.entry3.entry3CaptureLink
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.entry3.Entry3ShortcutPublisher
import org.koin.core.context.GlobalContext

/**
 * The launcher's and the share sheet's extra entries (R3-4-11, R3-15-13, R3-17-13): pinned and recent chats as
 * long-lived share-target shortcuts, and the Remind me… and Watch this… captures. Published beside the bots
 * (BotShortcuts asks [extras] whenever it sets its list, so they survive its refreshes). No chat is published while App
 * lock is on or the switch is off, and ones published before are removed then, from the share sheet's cache too.
 */
internal class Entry3Shortcuts(private val context: Context) : Entry3ShortcutPublisher {

    @Volatile private var chats: List<Entry3ChatShortcut> = emptyList()

    override fun publishChats(chats: List<SessionSummary>, gateway: String, profile: String?) {
        val prefs = settings() ?: return
        val own = prefs.entryAutomation3
        val picked = Entry3ChatShortcuts.pick(chats, gateway, profile, MAX_CHATS, on = own.chatShortcuts, locked = prefs.appLock)
        if (picked == this.chats) return
        this.chats = picked
        scope = Entry3ChatShortcuts.scopeKey(gateway, profile)
        refresh()
    }

    /** The settings changed (the switches, App lock): publish again from what's kept. */
    fun settingsChanged() {
        val prefs = settings() ?: return
        if (!prefs.entryAutomation3.chatShortcuts || prefs.appLock) chats = emptyList()
        refresh()
    }

    /** Ours, as Android should list them now. */
    fun extras(): List<ShortcutInfoCompat> {
        val prefs = settings() ?: return emptyList()
        val captures = if (prefs.entryAutomation3.captureShortcuts) Entry3Capture.entries.mapIndexed { i, c -> capture(c, 20 + i) } else emptyList()
        val chatInfos = if (prefs.entryAutomation3.chatShortcuts && !prefs.appLock) chats.map(::chatInfo) else emptyList()
        return captures + chatInfos
    }

    @Synchronized
    private fun refresh() = runCatching {
        val wanted = extras()
        val wantedIds = wanted.map { it.id }.toSet()
        val ours = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or ShortcutManagerCompat.FLAG_MATCH_CACHED)
            .map { it.id }.filter(::isOurs)
        val stale = ours.filter { it !in wantedIds }
        if (stale.isNotEmpty()) {
            ShortcutManagerCompat.removeDynamicShortcuts(context, stale)
            ShortcutManagerCompat.removeLongLivedShortcuts(context, stale)
        }
        if (wanted.isEmpty() || ShortcutManagerCompat.isRateLimitingActive(context)) return@runCatching
        // Only into the room the launcher has: the bots and the call come first.
        val dynamic = ShortcutManagerCompat.getDynamicShortcuts(context).count { !isOurs(it.id) }
        val fixed = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_MANIFEST).size
        val room = (ShortcutManagerCompat.getMaxShortcutCountPerActivity(context) - fixed - dynamic).coerceAtLeast(0)
        ShortcutManagerCompat.addDynamicShortcuts(context, wanted.take(room))
    }

    private fun chatInfo(chat: Entry3ChatShortcut): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(context, chat.id)
            .apply { context.packageManager.getLaunchIntentForPackage(context.packageName)?.component?.let(::setActivity) }
            .setShortLabel(chat.title.take(24))
            .setLongLabel(chat.title)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_shortcut_new_chat))
            .setIntent(
                Intent(Intent.ACTION_VIEW, Uri.parse("hermes://session/" + Uri.encode(chat.sessionId)), context, HeraldActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
            .setLongLived(true)
            .setCategories(setOf(BotShortcuts.SHARE_CATEGORY))
            .setRank(chat.rank)
            .build()

    private fun capture(capture: Entry3Capture, rank: Int): ShortcutInfoCompat {
        val label = context.getString(if (capture == Entry3Capture.Remind) R.string.ea3_shortcut_remind else R.string.ea3_shortcut_watch)
        return ShortcutInfoCompat.Builder(context, capture.id)
            .apply { context.packageManager.getLaunchIntentForPackage(context.packageName)?.component?.let(::setActivity) }
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_shortcut_new_chat))
            .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse(entry3CaptureLink(capture)), context, HeraldActivity::class.java))
            .setRank(rank)
            .build()
    }

    private fun settings(): AppSettings? = GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value

    companion object {
        private const val MAX_CHATS = 3

        /** The gateway and profile the published chats belong to (as [Entry3ChatShortcuts.scopeKey] makes it). */
        @Volatile var scope: String? = null
            private set

        fun isOurs(id: String): Boolean = id.startsWith(Entry3ChatShortcuts.PREFIX) || Entry3Capture.entries.any { it.id == id }

        /**
         * The stored chat a share through chat shortcut [shortcutId] goes to, or null: not one of ours, or published for
         * another gateway or profile than the app's now (then the share goes the usual way).
         */
        fun shareTarget(shortcutId: String?): String? {
            val (key, chat) = Entry3ChatShortcuts.parse(shortcutId) ?: return null
            return chat.takeIf { key == scope }
        }

        /** BotShortcuts' hook: ours, to set with its list. */
        fun extras(): List<ShortcutInfoCompat> = runCatching { GlobalContext.getOrNull()?.getOrNull<Entry3Shortcuts>()?.extras() }.getOrNull().orEmpty()
    }
}
