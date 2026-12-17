package dev.hermeskotlin.core.replycards

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EmailDraftTest {
    @Test
    fun emailFenceHeadersAndBody() {
        val draft = EmailDraft.parse("email", "To: Ann <ann@example.org>, bob@example.org\nCc: carol@example.org\nSubject: Friday & lunch\n\nHi both,\n\nSee you at 12.\n")!!
        assertEquals(listOf("ann@example.org", "bob@example.org"), draft.to)
        assertEquals(listOf("carol@example.org"), draft.cc)
        assertEquals("Friday & lunch", draft.subject)
        assertEquals("Hi both,\n\nSee you at 12.", draft.body)
        val mailto = draft.mailto()
        assertTrue(mailto.startsWith("mailto:ann@example.org,bob@example.org?cc=carol@example.org&subject=Friday%20%26%20lunch&body=Hi%20both%2C%0D%0A"))
    }

    @Test
    fun plainBlocksOnlyWhenTheyStartWithTo() {
        assertEquals("x", EmailDraft.parse(null, "To: a@b.c\nSubject: x\n\nbody")?.subject)
        assertNull(EmailDraft.parse(null, "Subject: x\nTo: a@b.c\n\nbody"))
        assertNull(EmailDraft.parse("text", "Note: this\n\nbody"))
        assertNull(EmailDraft.parse("kotlin", "To: a@b.c\nSubject: x"))
        assertNull(EmailDraft.parse("email", "To: a@b.c\n\nno subject"))
    }

    @Test
    fun longLines() {
        EmailDraft.parse("email", "To: " + "a".repeat(50_000) + "\nSubject: s\n\nb")
        EmailDraft.parse("email", "Subject: " + "é".repeat(20_000) + "\n\n" + "b".repeat(15_000))?.mailto()
    }
}
