package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable

/** The desktop has no wearables to connect: nothing is granted, nothing is asked. */
@Composable
actual fun rememberWear3Permissions(): Wear3Permissions = Wear3NoPermissions

private object Wear3NoPermissions : Wear3Permissions {
    override fun granted(permission: Wear3Permission): Boolean = false

    override fun ask(permission: Wear3Permission, then: (Boolean) -> Unit) = then(false)
}
