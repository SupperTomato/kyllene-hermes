package dev.hermeskotlin.ui.desktop4

import dev.hermeskotlin.core.desktop4.Desktop4Settings
import dev.hermeskotlin.core.desktop4.LOCAL_COMPUTER4_NOTE_END
import dev.hermeskotlin.core.desktop4.LOCAL_COMPUTER4_NOTE_TAG
import dev.hermeskotlin.core.desktop4.LocalComputer4Machine
import dev.hermeskotlin.core.desktop4.LocalComputer4Run
import dev.hermeskotlin.core.desktop4.LocalComputer4Shell
import dev.hermeskotlin.core.desktop4.LocalComputer4Shells
import dev.hermeskotlin.core.desktop4.localComputer4ChatKey
import dev.hermeskotlin.core.settings.AppSettings
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a message in a chat linked to this computer carries: the note once, and nothing in any other chat. */
class LocalComputer4SendTest {
    private val gateway = "https://hermes.fixture.example"
    private val chat = localComputer4ChatKey(gateway, null, "s1")

    private object FakeShells : LocalComputer4Shells {
        override val available = true
        override val machine = LocalComputer4Machine("fixture-laptop", "Linux 6.8", "/bin/bash", "/home/fixture")
        override fun forChat(chat: String): LocalComputer4Shell = object : LocalComputer4Shell {
            override val cwd = "/home/fixture"
            override suspend fun run(script: String, timeoutMs: Long) = LocalComputer4Run(0, "")
            override suspend fun write(path: String, content: String) = LocalComputer4Run(0, "")
            override fun close() = Unit
        }
        override fun close(chat: String) = Unit
        override fun closeAll() = Unit
    }

    @AfterTest
    fun stop() {
        runCatching { stopKoin() }
        LocalComputer4Notes.forget(chat)
    }

    private fun settings(on: Boolean, linked: Boolean) = AppSettings(
        desktop4 = Desktop4Settings(localCommands = on).let { if (linked) it.linked(chat, "abcdef0123456789abcdef01") else it },
    )

    @Test
    fun aLinkedChatGetsTheNoteOnceThenPlainText() {
        runCatching { stopKoin() }
        startKoin { modules(module { single<LocalComputer4Shells> { FakeShells } }) }
        LocalComputer4Notes.forget(chat)
        val first = localComputer4Outgoing(settings(on = true, linked = true), gateway, null, "s1", "list my projects")
        assertTrue(first.startsWith(LOCAL_COMPUTER4_NOTE_TAG))
        assertTrue("luna-abcdef0123456789abcdef01" in first)
        assertTrue(first.endsWith("$LOCAL_COMPUTER4_NOTE_END\n\nlist my projects"))
        assertEquals("list my projects", localComputer4Shown(first))
        assertEquals("and now?", localComputer4Outgoing(settings(on = true, linked = true), gateway, null, "s1", "and now?"))
        // Linking again tells it again.
        LocalComputer4Notes.forget(chat)
        assertTrue(localComputer4Outgoing(settings(on = true, linked = true), gateway, null, "s1", "x").startsWith(LOCAL_COMPUTER4_NOTE_TAG))
    }

    @Test
    fun anyOtherChatGoesAsWritten() {
        runCatching { stopKoin() }
        startKoin { modules(module { single<LocalComputer4Shells> { FakeShells } }) }
        LocalComputer4Notes.forget(chat)
        assertEquals("hi", localComputer4Outgoing(settings(on = false, linked = true), gateway, null, "s1", "hi"))
        assertEquals("hi", localComputer4Outgoing(settings(on = true, linked = false), gateway, null, "s1", "hi"))
        assertEquals("hi", localComputer4Outgoing(settings(on = true, linked = true), gateway, "work", "s1", "hi"))
        assertEquals("hi", localComputer4Outgoing(settings(on = true, linked = true), gateway, null, null, "hi"))
        assertNull(localComputer4Shown("hi"))
    }

    @Test
    fun withoutThisComputersShellNothingIsAdded() {
        runCatching { stopKoin() }
        LocalComputer4Notes.forget(chat)
        assertEquals("hi", localComputer4Outgoing(settings(on = true, linked = true), gateway, null, "s1", "hi"))
    }
}
