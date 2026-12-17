package dev.hermeskotlin.core.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpokenAsidesTest {

    @Test
    fun aNarratedActionIsLeftOut() {
        assertEquals("Sure, I can help.", speakableText("*smiles warmly at you* Sure, I can help."))
        assertEquals("Fine. Let's go.", speakableText("Fine. _sighs_ Let's go."))
        assertEquals("Here it is.", speakableText("Here it is. *sets down the cup*"))
        assertEquals("Okay.", speakableText("*nods*\nOkay."))
    }

    @Test
    fun emphasisBoldAndArithmeticKeepTheirWords() {
        assertEquals("This is really good.", speakableText("This is *really* good."))
        assertEquals("This is very important.", speakableText("This is **very** important."))
        // The markup strip takes the symbol itself out, as it always did; nothing around it goes.
        assertEquals("Compute 2 3 and 45.", speakableText("Compute 2 * 3 and 4*5."))
        assertEquals("Set maxtokens and myvar.", speakableText("Set max_tokens and my_var."))
        assertEquals("Note: read this.", speakableText("*Note:* read this."))
    }

    @Test
    fun anUnclosedMarkerIsText() {
        assertEquals("a b c", speakableText("a *b c"))
        assertEquals("start here and on", speakableText("start *here\nand on"))
    }

    @Test
    fun deliveryDirectivesAndMoodTagsArentSaid() {
        assertEquals("Here is the summary.", speakableText("[[audio_as_voice]] Here is the summary."))
        assertEquals("Great news!", speakableText("[MOOD:happy] Great news!"))
        assertEquals("Great news!", speakableText("Great [mood: Surprised]news!"))
        assertEquals("See [the docs] for more.", withoutSpokenAsides("See [the docs] for more."))
    }

    @Test
    fun onlyTheSpeechIsFiltered() {
        assertEquals("  Hello", withoutSpokenAsides("*smiles* Hello"))
        assertEquals("Read the docs here.", readAloudText("*smiles* Read the [docs](https://example.com) here."))
    }

    @Test
    fun aReplyStillBeingWrittenHoldsBackWhatMayBecomeOne() {
        assertEquals("Okay. ", withoutSpokenAsides("Okay. *leans back in", complete = false))
        assertEquals("Okay.   Ready.", withoutSpokenAsides("Okay. *leans back in the chair* Ready.", complete = false))
        assertEquals("Okay. ", withoutSpokenAsides("Okay. *", complete = false))
        assertEquals("Say ", withoutSpokenAsides("Say [[audio_as", complete = false))
        assertEquals("Say ", withoutSpokenAsides("Say [[audio_as_voice]", complete = false))
        assertEquals("Say ", withoutSpokenAsides("Say [MOO", complete = false))
        // A bracket that can't become a tag goes on.
        assertEquals("See [the", withoutSpokenAsides("See [the", complete = false))
        // An opener with no close by the end of its line was text all along.
        assertEquals("a *b c\nd", withoutSpokenAsides("a *b c\nd", complete = false))
    }

    @Test
    fun whatComesOutForALongerPrefixStartsWithWhatCameBefore() {
        val reply = "Right. *pauses for a moment* So [[audio_as_voice]] the plan is **bold** and 2*3 is six. _shrugs_ Done [MOOD:happy]."
        var before = ""
        for (end in 1..reply.length) {
            val now = withoutSpokenAsides(reply.substring(0, end), complete = end == reply.length)
            assertTrue(now.startsWith(before), "\"$now\" doesn't start with \"$before\" at $end")
            before = now
        }
        assertEquals("Right.   So  the plan is **bold** and 2*3 is six.   Done .", before)
    }

    @Test
    fun speakableSoFarLeavesActionsOutOfTheStreamedVoice() {
        assertEquals("Hi. ", speakableSoFar("Hi. *waves at", complete = false))
        assertEquals("Hi.   there", speakableSoFar("Hi. *waves at you* there", complete = true))
    }
}
