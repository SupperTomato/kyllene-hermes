package dev.hermeskotlin.android.sensitivecontrol

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.core.Koin

/**
 * Starts the sensitive powers with the app (HermesApplication, one line): the keyboard's component follows its switch,
 * so while it is off Android doesn't list it as a keyboard at all.
 */
fun startSensitiveControl(app: Application, koin: Koin) {
    val settings = koin.get<SettingsStore>()
    val scope = koin.get<CoroutineScope>()
    scope.launch(Dispatchers.Default) {
        settings.settings.filterNotNull().map(::sensitiveControlComponents).distinctUntilChanged().collect { states ->
            for ((component, on) in states) sensitiveControlEnable(app, component, on)
        }
    }
}

/** Each power's component and whether [settings] turns it on. */
internal fun sensitiveControlComponents(settings: AppSettings): Map<Class<*>, Boolean> {
    val own = settings.sensitiveControl
    return mapOf(
        SensitiveKeyboardService::class.java to own.keyboard,
    )
}

internal fun sensitiveControlEnable(context: Context, component: Class<*>, on: Boolean) {
    val name = ComponentName(context, component)
    val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    if (context.packageManager.getComponentEnabledSetting(name) == state) return
    runCatching { context.packageManager.setComponentEnabledSetting(name, state, PackageManager.DONT_KILL_APP) }
}
