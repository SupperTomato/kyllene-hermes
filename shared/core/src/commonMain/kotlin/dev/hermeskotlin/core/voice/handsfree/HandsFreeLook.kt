package dev.hermeskotlin.core.voice.handsfree

/*
 * Look to talk (R3-7-2, after M.U.S.E's AttentionPolicy, MIT): looking at the phone while a voice chat waits for Talk
 * presses it. Only the decision is here; the camera is the platform's, and its frames never leave the phone.
 */

/**
 * Whether someone looks at the phone, frame by frame, steadied: [presentAfter] frames with a face in a row make them
 * present, [absentAfter] without make them gone. [frame] is true on the edge from gone to present only, and never for
 * the state the camera first finds: someone already looking when it starts must look away and back.
 */
class FacePresence(private val presentAfter: Int = 2, private val absentAfter: Int = 3) {
    /** Null until the camera's first frames have settled it. */
    var present: Boolean? = null
        private set
    private var run = 0
    private var runOf: Boolean? = null

    fun frame(face: Boolean): Boolean {
        if (runOf == face) run++ else {
            runOf = face
            run = 1
        }
        val needed = if (face) presentAfter else absentAfter
        if (run < needed || present == face) return false
        val was = present
        present = face
        return face && was == false
    }
}
