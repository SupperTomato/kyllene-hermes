package dev.hermeskotlin.android.car4

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import dev.hermeskotlin.android.notify.ChatNotifications
import dev.hermeskotlin.core.bots.Bot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class Car4NoticesTest {
    private val context = RuntimeEnvironment.getApplication()
    private val posted = context.getSystemService(NotificationManager::class.java)
    private val notifications = ChatNotifications(context)

    @After
    fun reset() = Car4Presence.reset()

    private fun only(): Notification = posted.activeNotifications.single().notification

    private fun reply(notification: Notification): NotificationCompat.Action =
        (0 until NotificationCompat.getActionCount(notification)).map { NotificationCompat.getAction(notification, it)!! }
            .single { it.remoteInputs?.isNotEmpty() == true }

    private fun invisible(notification: Notification): List<NotificationCompat.Action> =
        NotificationCompat.getInvisibleActions(notification)

    @Test
    fun offTheCarAReplyNoticeStaysAsItWas() {
        notifications.postReply("chat-1", "Trip plans", "**Leave at nine.**", failed = false)

        val notification = only()
        assertNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification))
        assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_NONE, reply(notification).semanticAction)
        assertTrue(reply(notification).showsUserInterface)
        assertTrue(invisible(notification).isEmpty())
    }

    @Test
    fun inTheCarAReplyIsAMessageTheCarCanReadAndAnswer() {
        Car4Presence.projecting(true)
        notifications.postReply("chat-1", "Trip plans", "**Leave at nine.**", failed = false)

        val notification = only()
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)!!
        assertEquals("Leave at nine.", style.messages.single().text.toString())
        assertEquals("Hermes", style.messages.single().person?.name.toString())
        assertEquals("Trip plans", style.conversationTitle.toString())
        assertFalse(style.isGroupConversation)
        val answer = reply(notification)
        assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_REPLY, answer.semanticAction)
        assertFalse(answer.showsUserInterface)
        val read = invisible(notification).single()
        assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ, read.semanticAction)
        assertFalse(read.showsUserInterface)
    }

    @Test
    fun inTheCarABotMessageGetsAMarkAsReadAndAQuietReply() {
        Car4Presence.projecting(true)
        notifications.postBotMessage(Bot("work"), picture = null, storedSessionId = "chat-2", text = "Done with the report.")

        val notification = only()
        assertFalse(reply(notification).showsUserInterface)
        assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_REPLY, reply(notification).semanticAction)
        assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ, invisible(notification).single().semanticAction)
    }

    @Test
    fun offTheCarABotMessageHasNoHiddenAction() {
        notifications.postBotMessage(Bot("work"), picture = null, storedSessionId = "chat-2", text = "Done with the report.")

        assertTrue(invisible(only()).isEmpty())
        assertTrue(reply(only()).showsUserInterface)
    }

    @Test
    fun markAsReadClearsTheNotice() {
        Car4Presence.projecting(true)
        notifications.postReply("chat-1", "Trip plans", "Leave at nine.", failed = false)
        val read = invisible(only()).single()

        // With no app graph (as in this test) the receiver clears it through the system.
        Car4ReadReceiver().onReceive(context, shadowIntent(read))

        assertEquals(0, posted.activeNotifications.size)
    }

    private fun shadowIntent(action: NotificationCompat.Action) =
        org.robolectric.Shadows.shadowOf(action.actionIntent).savedIntent
}
