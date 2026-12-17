package dev.hermeskotlin.ui.voice

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Wear3VisionTest {

    @Test
    fun theWordsThatAskForAPhoto() {
        assertTrue(wear3AsksToLook("Hey, look at this!"))
        assertTrue(wear3AsksToLook("Can you READ THIS for me"))
        assertTrue(wear3AsksToLook("what's this"))
        assertTrue(wear3AsksToLook("Schau dir das an"))
        assertTrue(wear3AsksToLook("¿Qué es esto?"))
        assertTrue(wear3AsksToLook("Qu’est-ce que c’est ?"))
        assertTrue(wear3AsksToLook("Nézd meg ezt"))
        assertTrue(wear3AsksToLook("这是什么"))
        // Words alone, not inside others.
        assertFalse(wear3AsksToLook("I overlooked this thread"))
        assertFalse(wear3AsksToLook("Set a timer for ten minutes"))
    }

    @Test
    fun thePhotoIsTakenOnlyWhenTheSettingsAndTheWordsWantIt() {
        assertFalse(wear3VisionWanted("look at this", whenAsked = false, newScenes = true))
        assertTrue(wear3VisionWanted("look at this", whenAsked = true, newScenes = false))
        assertFalse(wear3VisionWanted("what time is it", whenAsked = true, newScenes = false))
        assertTrue(wear3VisionWanted("what time is it", whenAsked = true, newScenes = true))
    }

    private fun frame(vararg cells: Int) = Wear3Frame(ByteArray(0), IntArray(16) { cells[it % cells.size] })

    @Test
    fun onlyANewSceneGoesAgain() {
        val sampler = Wear3SceneSampler()
        val desk = frame(10, 200, 30, 180)
        assertTrue(sampler.offer(desk))
        assertFalse(sampler.offer(frame(12, 198, 33, 177)))
        // Brighter all over (the exposure settling) is the same scene.
        assertFalse(sampler.offer(frame(60, 250, 80, 230)))
        assertTrue(sampler.offer(frame(200, 10, 180, 30)))
        assertTrue(sampler.frames.size <= 3)
    }

    @Test
    fun aPhotoAskedForIsTheSceneToCompareWith() {
        val sampler = Wear3SceneSampler()
        val street = frame(200, 10, 180, 30)
        sampler.sent(street)
        assertFalse(sampler.offer(frame(201, 12, 178, 31)))
    }
}
