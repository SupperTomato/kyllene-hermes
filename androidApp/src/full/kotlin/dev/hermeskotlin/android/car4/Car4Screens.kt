package dev.hermeskotlin.android.car4

import android.content.Intent
import android.text.format.DateUtils
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.messaging.model.CarMessage
import androidx.car.app.messaging.model.ConversationCallback
import androidx.car.app.messaging.model.ConversationItem
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarText
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.core.app.Person
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import dev.hermeskotlin.android.LunaActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.notify.ChatNotifications
import dev.hermeskotlin.core.chat.AppLink
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

/*
 * Luna in Android Auto (car4): the car's home (Talk, Chats, Call Hermes, Scheduled jobs), a chat's latest messages as a
 * conversation the car reads aloud and answers by voice, Talk with the car's microphone (Car4TalkScreen.kt), and the
 * scheduled jobs, read only unless Run now is tapped. Car App Library templates only: the car draws them, limits them
 * while driving, and nothing here is typed. Live calls still show in the car's own call screen (AutoCallService).
 *
 * Source: SnotacusNexus/hermes-android-conduit e19f985da (MIT): CarHomeScreen's Talk / Chats / Jobs rows and
 * ConversationScreen's ConversationItem with a voice reply; reimplemented on Luna's relay, voice and design.
 */

/** The car's Car App API level; 1 when the host hasn't said. */
internal fun CarContext.car4Api(): Int = runCatching { carAppApiLevel }.getOrDefault(1)

/** How many rows the car shows in a list now (fewer while driving); at most [cap]. */
internal fun CarContext.car4ListLimit(cap: Int = 12): Int {
    val limit = if (car4Api() >= 2) runCatching {
        getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
    }.getOrNull() else null
    return (limit ?: 6).coerceIn(1, cap)
}

/** Redraws [screen] whenever [signature] changes, while the screen lives. */
internal fun car4Follow(screen: Screen, signature: Flow<Any?>) {
    screen.lifecycleScope.launch { signature.distinctUntilChanged().drop(1).collect { runCatching { screen.invalidate() } } }
}

internal fun car4Row(title: String, detail: String? = null, onClick: (() -> Unit)? = null): Row =
    Row.Builder().setTitle(title).apply {
        detail?.takeIf { it.isNotBlank() }?.let { addText(it) }
        onClick?.let { click -> setOnClickListener { click() } }
    }.build()

internal fun car4Toast(context: CarContext, text: String) {
    runCatching { CarToast.makeText(context, text, CarToast.LENGTH_LONG).show() }
}

@Suppress("DEPRECATION") // setTitle / setHeaderAction: the header Car App API level 1 hosts have.
internal fun car4List(title: String, list: ItemList?, back: Boolean = true, strip: ActionStrip? = null): Template =
    ListTemplate.Builder().setTitle(title).setHeaderAction(if (back) Action.BACK else Action.APP_ICON).apply {
        if (list == null) setLoading(true) else setSingleList(list)
        strip?.let(::setActionStrip)
    }.build()

/** The car's home: Talk, Chats, Call Hermes and Scheduled jobs. */
class Car4HomeScreen(carContext: CarContext, private val hermes: Car4Hermes) : Screen(carContext) {
    override fun onGetTemplate(): Template {
        val c = carContext
        val list = ItemList.Builder()
            .addItem(car4Row(c.getString(R.string.car4_talk), c.getString(R.string.car4_talk_detail)) {
                screenManager.push(Car4TalkScreen(c, hermes, hermes.currentChat))
            })
            .addItem(car4Row(c.getString(R.string.car4_chats), c.getString(R.string.car4_chats_detail)) {
                screenManager.push(Car4ChatsScreen(c, hermes))
            })
            .addItem(car4Row(c.getString(R.string.car4_call), c.getString(R.string.car4_call_detail)) { car4StartCall(c) })
            .addItem(car4Row(c.getString(R.string.car4_jobs), c.getString(R.string.car4_jobs_detail)) {
                screenManager.push(Car4JobsScreen(c, hermes))
            })
            .build()
        return car4List(c.getString(R.string.app_name), list, back = false)
    }
}

/**
 * Call Hermes from the car: the app's live voice chat (`hermes://voice-chat`, as the launcher shortcut and the tile
 * open it) starts on the phone; with Android call controls on (Settings › Voice) it shows in the car's call screen.
 */
internal fun car4StartCall(context: CarContext) {
    val started = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, (AppLink.SCHEME + "://voice-chat").toUri(), context, LunaActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }.isSuccess
    car4Toast(context, context.getString(if (started) R.string.car4_call_started else R.string.car4_call_failed))
}

/** The recent chats and bots; one opens as a conversation. */
class Car4ChatsScreen(carContext: CarContext, private val hermes: Car4Hermes) : Screen(carContext) {
    init {
        car4Follow(this, hermes.chats)
        hermes.refreshChats()
    }

    override fun onGetTemplate(): Template {
        val c = carContext
        val state = hermes.chats.value
        if (state.loading && state.chats.isEmpty()) return car4List(c.getString(R.string.car4_chats), null)
        val list = ItemList.Builder()
        list.addItem(car4Row(c.getString(R.string.car4_new_chat), c.getString(R.string.car4_new_chat_detail)) {
            hermes.newChat()
            screenManager.push(Car4TalkScreen(c, hermes, null))
        })
        state.chats.take(c.car4ListLimit() - 1).forEach { chat ->
            val detail = if (chat.botProfile != null) c.getString(R.string.car4_bot) else chat.activityAt?.let(::ago)
            list.addItem(car4Row(Car4Text.title(chat.title, c.getString(R.string.car4_untitled)), detail) {
                hermes.open(chat)
                screenManager.push(Car4ConversationScreen(c, hermes, chat))
            })
        }
        if (state.chats.isEmpty()) state.error?.let { list.setNoItemsMessage(it) }
        return car4List(c.getString(R.string.car4_chats), list.build())
    }

    private fun ago(seconds: Double): String =
        DateUtils.getRelativeTimeSpanString((seconds * 1000).toLong(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
}

/**
 * One chat's latest messages. On a car that has them (Car App API 7) it's a conversation the car reads aloud and
 * answers by voice; an older car shows the latest messages with Read aloud and Ask by voice.
 */
class Car4ConversationScreen(carContext: CarContext, private val hermes: Car4Hermes, private val chat: Car4Chat) : Screen(carContext) {
    init {
        car4Follow(this, kotlinx.coroutines.flow.combine(hermes.thread, hermes.turn) { thread, turn ->
            listOf(thread?.loading, thread?.lines, thread?.error, turn?.askId, turn?.phase)
        })
    }

    override fun onGetTemplate(): Template {
        val c = carContext
        val title = Car4Text.title(chat.title, c.getString(R.string.car4_untitled))
        val thread = hermes.thread.value?.takeIf { it.chat.key == chat.key }
        if (thread == null || thread.loading && thread.lines.isEmpty()) return car4List(title, null)
        val turn = hermes.turn.value?.takeIf { !it.finished && (it.chatId == chat.id || chat.botProfile != null && hermes.currentChat?.botProfile == chat.botProfile) }
        val talk = if (c.car4Api() >= 5) ActionStrip.Builder().addAction(
            Action.Builder().setTitle(c.getString(R.string.car4_ask_by_voice)).setOnClickListener {
                screenManager.push(Car4TalkScreen(c, hermes, chat))
            }.build(),
        ).build() else null
        if (c.car4Api() >= 7) return conversation(title, thread, turn, talk)
        return pane(title, thread, turn)
    }

    private fun conversation(title: String, thread: Car4Thread, turn: Car4Turn?, strip: ActionStrip?): Template {
        val c = carContext
        val me = Person.Builder().setName(c.getString(R.string.notification_you)).setKey("luna-you").build()
        val hermesPerson = Person.Builder().setName(HERMES).setKey("hermes").build()
        val now = System.currentTimeMillis()
        val lines = thread.lines.ifEmpty {
            listOf(Car4Line("empty", fromUser = false, text = thread.error ?: c.getString(R.string.car4_no_messages)))
        }
        val messages = lines.mapIndexed { index, line ->
            CarMessage.Builder()
                .setSender(if (line.fromUser) me else hermesPerson)
                .setBody(CarText.create(line.text))
                .setReceivedTimeEpochMillis(now - (lines.size - index) * 1_000L)
                .setRead(true)
                .build()
        }.toMutableList()
        if (turn != null) {
            if (messages.size >= Car4Hermes.MAX_LINES) messages.removeAt(0)
            messages += CarMessage.Builder().setSender(hermesPerson).setBody(CarText.create(c.getString(R.string.car4_working)))
                .setReceivedTimeEpochMillis(now).setRead(true).build()
        }
        val callback = object : ConversationCallback {
            override fun onMarkAsRead() {
                car4MarkRead(chat)
            }

            override fun onTextReply(replyText: String) {
                hermes.ask(replyText, chat)
            }
        }
        val item = ConversationItem.Builder(chat.key, CarText.create(title), me, messages, callback)
            .setGroupConversation(false)
            .build()
        return car4List(title, ItemList.Builder().addItem(item).build(), strip = strip)
    }

    @Suppress("DEPRECATION") // setTitle / setHeaderAction: the header Car App API level 1 hosts have.
    private fun pane(title: String, thread: Car4Thread, turn: Car4Turn?): Template {
        val c = carContext
        val pane = Pane.Builder()
        val shown = thread.lines.takeLast(PANE_LINES)
        if (shown.isEmpty()) pane.addRow(car4Row(thread.error ?: c.getString(R.string.car4_no_messages)))
        shown.forEach { line ->
            pane.addRow(car4Row(if (line.fromUser) c.getString(R.string.notification_you) else HERMES, Car4Text.cut(line.text, PANE_CHARS)))
        }
        if (turn != null) pane.addRow(car4Row(HERMES, c.getString(R.string.car4_working)))
        thread.lines.lastOrNull { !it.fromUser }?.let { reply ->
            pane.addAction(Action.Builder().setTitle(c.getString(R.string.car4_read_aloud)).setOnClickListener { hermes.readAloud(reply.text) }.build())
        }
        if (c.car4Api() >= 5) {
            pane.addAction(Action.Builder().setTitle(c.getString(R.string.car4_ask_by_voice)).setOnClickListener {
                screenManager.push(Car4TalkScreen(c, hermes, chat))
            }.build())
        }
        return PaneTemplate.Builder(pane.build()).setTitle(title).setHeaderAction(Action.BACK).build()
    }

    private companion object {
        const val HERMES = "Hermes"
        const val PANE_LINES = 3
        const val PANE_CHARS = 240
    }
}

/** The car marked a chat read: its reply notification goes. */
internal fun car4MarkRead(chat: Car4Chat) {
    val notifications = GlobalContext.getOrNull()?.getOrNull<ChatNotifications>() ?: return
    runCatching {
        if (chat.botProfile != null) notifications.cancelBot(chat.botProfile) else chat.id?.let(notifications::cancelReply)
    }
}

/** The scheduled jobs: what runs next and how the last run went. Nothing changes unless Run now is tapped. */
class Car4JobsScreen(carContext: CarContext, private val hermes: Car4Hermes) : Screen(carContext) {
    init {
        car4Follow(this, hermes.jobs)
        hermes.refreshJobs()
    }

    override fun onGetTemplate(): Template {
        val c = carContext
        val state = hermes.jobs.value
        if (state.loading && state.jobs.isEmpty()) return car4List(c.getString(R.string.car4_jobs), null)
        val list = ItemList.Builder()
        state.jobs.take(c.car4ListLimit()).forEach { job ->
            list.addItem(car4Row(Car4Text.title(job.name, c.getString(R.string.car4_untitled)), car4JobLine(c, job)) {
                screenManager.push(Car4JobScreen(c, hermes, job))
            })
        }
        if (state.jobs.isEmpty()) list.setNoItemsMessage(state.error ?: c.getString(R.string.car4_no_jobs))
        return car4List(c.getString(R.string.car4_jobs), list.build())
    }
}

/** A job's one line: its schedule, then whether it's paused or off, else when it runs next. */
internal fun car4JobLine(c: CarContext, job: Car4Job): String = listOfNotNull(
    job.schedule.trim().takeIf { it.isNotEmpty() },
    when {
        !job.enabled -> c.getString(R.string.car4_job_off)
        job.paused -> c.getString(R.string.car4_job_paused)
        else -> job.nextRunAt?.let { c.getString(R.string.car4_job_next_at, car4When(it)) }
    },
).joinToString(" · ")

internal fun car4When(seconds: Double): String =
    DateUtils.getRelativeTimeSpanString((seconds * 1000).toLong(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

/** One job: its schedule, next and last run, and Run now, the one thing here that changes anything. */
class Car4JobScreen(carContext: CarContext, private val hermes: Car4Hermes, private val job: Car4Job) : Screen(carContext) {
    @Volatile private var running = false

    @Suppress("DEPRECATION") // setTitle / setHeaderAction: the header Car App API level 1 hosts have.
    override fun onGetTemplate(): Template {
        val c = carContext
        val pane = Pane.Builder()
        pane.addRow(car4Row(c.getString(R.string.car4_job_schedule), job.schedule.ifBlank { "—" }))
        val next = when {
            !job.enabled -> c.getString(R.string.car4_job_off)
            job.paused -> c.getString(R.string.car4_job_paused)
            else -> job.nextRunAt?.let(::car4When) ?: "—"
        }
        pane.addRow(car4Row(c.getString(R.string.car4_job_next), next))
        val last = listOfNotNull(job.lastStatus?.takeIf { it.isNotBlank() }, job.lastRunAt?.let(::car4When)).joinToString(" · ")
        pane.addRow(car4Row(c.getString(R.string.car4_job_last), last.ifBlank { "—" }))
        job.lastError?.takeIf { it.isNotBlank() }?.let { pane.addRow(car4Row(c.getString(R.string.car4_job_error), Car4Text.cut(it, 120))) }
        pane.addAction(Action.Builder().setTitle(c.getString(R.string.car4_run_now)).setOnClickListener(::runNow).build())
        return PaneTemplate.Builder(pane.build()).setTitle(Car4Text.title(job.name, c.getString(R.string.car4_untitled)))
            .setHeaderAction(Action.BACK).build()
    }

    private fun runNow() {
        if (running) return
        running = true
        lifecycleScope.launch {
            val ok = hermes.runJob(job)
            running = false
            car4Toast(carContext, carContext.getString(if (ok) R.string.car4_job_started else R.string.car4_job_run_failed))
        }
    }
}
