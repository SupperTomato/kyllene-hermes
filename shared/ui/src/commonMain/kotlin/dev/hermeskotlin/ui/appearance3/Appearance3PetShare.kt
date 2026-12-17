package dev.hermeskotlin.ui.appearance3

import dev.hermeskotlin.core.pet.PetSprite
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The pet the app last drew (a chat's `PetController` offers each one it reads), for the pet floating over other apps:
 * it shows the same pet without asking the gateway again. Hiding the pet takes it away.
 */
object Appearance3PetShare {
    private val _sprite = MutableStateFlow<PetSprite?>(null)
    val sprite: StateFlow<PetSprite?> = _sprite.asStateFlow()

    /** A pet a chat just drew; a profile without one leaves the last pet in place. */
    fun offer(sprite: PetSprite?) {
        if (sprite != null) _sprite.value = sprite
    }

    /** The pet was put away (for every client of its profile). */
    fun hidden() {
        _sprite.value = null
    }
}
