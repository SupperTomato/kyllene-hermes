package dev.hermeskotlin.ui.appearance3

import dev.hermeskotlin.core.appearance3.Appearance3HatchProgress
import dev.hermeskotlin.core.appearance3.Appearance3HatchedPet
import dev.hermeskotlin.core.appearance3.Appearance3PetDrafts
import dev.hermeskotlin.core.appearance3.Appearance3PetProvider
import dev.hermeskotlin.core.appearance3.Appearance3PetStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class Appearance3PetMakerTest {

    /** Counts every paid call; drafts and hatches wait for [release] when it's set. */
    private class FakePets(private val available: Boolean = true) : Appearance3PetGenerator {
        val calls = mutableListOf<String>()
        var release: CompletableDeferred<Unit>? = null
        var failDrafts = false

        override suspend fun status() = Appearance3PetStatus(available, listOf(Appearance3PetProvider("openai", "OpenAI", true)))

        override suspend fun drafts(prompt: String, reference: ByteArray?, provider: String?, onToken: (String) -> Unit, onDraft: (Int, ByteArray) -> Unit): Appearance3PetDrafts {
            calls += "drafts:$prompt"
            onToken("run1")
            onDraft(0, byteArrayOf(1))
            release?.await()
            if (failDrafts) error("quota")
            return Appearance3PetDrafts("run1", (0 until 4).associateWith { byteArrayOf(it.toByte()) })
        }

        override suspend fun hatch(token: String, index: Int, name: String, prompt: String, provider: String?, cancelToken: String, onProgress: (Appearance3HatchProgress) -> Unit): Appearance3HatchedPet {
            calls += "hatch:$token:$index:$name"
            onProgress(Appearance3HatchProgress("idle", 1, 8))
            release?.await()
            return Appearance3HatchedPet("fox", name, emptyList())
        }

        override suspend fun cancel(token: String) {
            calls += "cancel:$token"
        }

        override suspend fun remove(slug: String, profile: String?) {
            calls += "remove:$slug"
        }
    }

    @Test
    fun nothingPaidRunsUntilTheUserTaps() = runTest {
        val pets = FakePets()
        val maker = Appearance3PetMaker(pets, this, adopt = { "Fox" })
        maker.check()
        advanceUntilIdle()
        assertIs<Appearance3PetStep.Describe>(maker.state.value.step)
        assertEquals(emptyList(), pets.calls)
        // No description, no reference: Generate does nothing.
        maker.generate()
        advanceUntilIdle()
        assertEquals(emptyList(), pets.calls)
    }

    @Test
    fun draftsThenHatchThenAdoptEachOnce() = runTest {
        val pets = FakePets()
        var adopted: String? = null
        val maker = Appearance3PetMaker(pets, this, adopt = { slug -> adopted = slug; "Fox" })
        maker.check()
        advanceUntilIdle()
        maker.setPrompt("a fox")
        maker.generate()
        maker.generate()
        advanceUntilIdle()
        val picking = assertIs<Appearance3PetStep.Picking>(maker.state.value.step)
        assertEquals(4, picking.drafts.size)
        assertEquals(listOf("drafts:a fox"), pets.calls)
        maker.pick(2)
        maker.hatch("")
        advanceUntilIdle()
        assertEquals(1, pets.calls.size, "a hatch needs a name")
        maker.hatch("Rusty")
        advanceUntilIdle()
        assertIs<Appearance3PetStep.Hatched>(maker.state.value.step)
        assertEquals("hatch:run1:2:Rusty", pets.calls.last())
        maker.adoptHatched()
        advanceUntilIdle()
        assertEquals("fox", adopted)
        assertIs<Appearance3PetStep.Adopted>(maker.state.value.step)
        assertEquals(2, pets.calls.size)
    }

    @Test
    fun aFailedRunIsNotRetried() = runTest {
        val pets = FakePets().apply { failDrafts = true }
        val maker = Appearance3PetMaker(pets, this, adopt = { "x" })
        maker.check()
        advanceUntilIdle()
        maker.setPrompt("cat")
        maker.generate()
        advanceUntilIdle()
        assertIs<Appearance3PetStep.Describe>(maker.state.value.step)
        assertEquals("quota", maker.state.value.error)
        assertEquals(1, pets.calls.size)
    }

    @Test
    fun stopCancelsOnTheGatewayAndClosingStopsToo() = runTest {
        val pets = FakePets().apply { release = CompletableDeferred() }
        val maker = Appearance3PetMaker(pets, this, adopt = { "x" })
        maker.check()
        advanceUntilIdle()
        maker.setPrompt("owl")
        maker.generate()
        advanceUntilIdle()
        val drafting = assertIs<Appearance3PetStep.Drafting>(maker.state.value.step)
        assertEquals(1, drafting.drafts.size)
        maker.stop()
        advanceUntilIdle()
        assertTrue("cancel:run1" in pets.calls)
        assertIs<Appearance3PetStep.Describe>(maker.state.value.step)
        pets.release?.complete(Unit)
    }

    @Test
    fun aDiscardedHatchIsRemoved() = runTest {
        val pets = FakePets()
        val maker = Appearance3PetMaker(pets, this, adopt = { "x" })
        maker.check()
        advanceUntilIdle()
        maker.setPrompt("owl")
        maker.generate()
        advanceUntilIdle()
        maker.hatch("Hoot")
        advanceUntilIdle()
        maker.discard()
        advanceUntilIdle()
        assertEquals("remove:fox", pets.calls.last())
        assertIs<Appearance3PetStep.Describe>(maker.state.value.step)
    }

    @Test
    fun aGatewayWithoutImagesSaysSo() = runTest {
        val maker = Appearance3PetMaker(FakePets(available = false), this, adopt = { "x" })
        maker.check()
        advanceUntilIdle()
        assertIs<Appearance3PetStep.Unavailable>(maker.state.value.step)
    }
}
