package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.Voice4Settings
import org.koin.core.Koin

/** voice4's settings as they are now, read from [koin]'s settings store each time; the defaults without one. */
fun voice4SettingsOf(koin: Koin): () -> Voice4Settings = {
    runCatching { koin.getOrNull<SettingsStore>()?.settings?.value?.voice4 }.getOrNull() ?: Voice4Settings()
}
