package dev.hermeskotlin.ui.admin

import kotlin.test.Test
import kotlin.test.assertEquals

/** The operations console's form values. */
class OpsViewModelTest {
    @Test
    fun anUnsetChoiceIsSentAsNothing() {
        assertEquals(mapOf("a" to "", "b" to "true"), OpsViewModel.cleaned(mapOf("a" to OpsViewModel.UNSET, "b" to "true")))
    }
}
