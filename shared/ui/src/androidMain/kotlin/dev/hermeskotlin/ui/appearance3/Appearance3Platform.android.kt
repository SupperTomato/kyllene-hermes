package dev.hermeskotlin.ui.appearance3

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.PawPrint
import com.composables.icons.lucide.Wallpaper
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.bots.BOT_PHOTO_EDGE
import dev.hermeskotlin.ui.bots.centreSquare
import dev.hermeskotlin.ui.chat.decodeUpright
import dev.hermeskotlin.ui.overlay.OverlayPermission
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.NavRow
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import java.io.ByteArrayOutputStream
import java.io.File

/** Where a picked Galaxy font is kept: one file per package, so switching back needs no copy. */
private fun galaxyFolder(context: Context) = File(context.filesDir, "fonts/galaxy")

private fun galaxyFile(context: Context, pkg: String) = File(galaxyFolder(context), pkg.replace(Regex("[^A-Za-z0-9._]"), "_") + ".ttf")

@Composable
internal actual fun appearance3GalaxyFontFile(pkg: String): String? {
    val context = LocalContext.current
    return remember(pkg) { galaxyFile(context, pkg).takeIf { it.isFile && it.length() > 0 }?.absolutePath }
}

@Composable
internal actual fun rememberAppearance3Galaxy(): Appearance3Galaxy? {
    val context = LocalContext.current.applicationContext
    return remember(context) { AndroidGalaxyFonts(context) }
}

/** hermes-next-android's HermesFonts: the packages named `com.monotype.android.font.*` and the font in their assets. */
private class AndroidGalaxyFonts(private val context: Context) : Appearance3Galaxy {
    private val previews = mutableMapOf<String, FontFamily?>()

    override suspend fun installed(): List<Appearance3GalaxyChoice> = withContext(Dispatchers.IO) {
        val manager = context.packageManager
        @Suppress("DEPRECATION")
        val apps = runCatching { manager.getInstalledApplications(0) }.getOrDefault(emptyList())
        apps
            .filter { it.packageName.startsWith(APPEARANCE3_GALAXY_PREFIX) }
            .map { info ->
                val label = runCatching { manager.getApplicationLabel(info).toString() }.getOrNull()?.takeIf { it.isNotBlank() } ?: appearance3GalaxyLabel(info.packageName)
                Appearance3GalaxyChoice(info.packageName, label)
            }
            .sortedBy { it.label.lowercase() }
    }

    override suspend fun preview(pkg: String): FontFamily? = withContext(Dispatchers.IO) {
        previews.getOrPut(pkg) {
            runCatching {
                val assets = context.createPackageContext(pkg, 0).assets
                val name = fontAsset(assets) ?: return@runCatching null
                FontFamily(Typeface.createFromAsset(assets, "fonts/$name"))
            }.getOrNull()
        }
    }

    override suspend fun copy(pkg: String): Boolean = withContext(Dispatchers.IO) {
        val target = galaxyFile(context, pkg)
        val staged = File(target.path + ".new")
        try {
            val assets = context.createPackageContext(pkg, 0).assets
            val name = fontAsset(assets) ?: return@withContext false
            target.parentFile?.mkdirs()
            assets.open("fonts/$name").use { input -> staged.outputStream().use { input.copyTo(it) } }
            // A file the system can't read as a font is no use: leave the current one.
            if (Typeface.createFromFile(staged) == Typeface.DEFAULT) {
                staged.delete()
                return@withContext false
            }
            staged.renameTo(target) || run { staged.delete(); false }
        } catch (_: Exception) {
            staged.delete()
            false
        }
    }

    private fun fontAsset(assets: android.content.res.AssetManager): String? =
        assets.list("fonts").orEmpty().firstOrNull { it.endsWith(".ttf", true) || it.endsWith(".otf", true) }
}

@Composable
internal actual fun Appearance3PhoneRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val context = LocalContext.current
    // The permission granted in the system's page shows once Settings is back.
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    val on = settings.appearance3Device.petOverlay
    Divider()
    SwitchRow(
        title = stringResource(Res.string.a3_pet_overlay),
        detail = stringResource(Res.string.a3_pet_overlay_detail),
        checked = on,
        onCheckedChange = { wanted ->
            onUpdate { it.copy(appearance3Device = it.appearance3Device.copy(petOverlay = wanted)) }
            // Asked for only now, when it's turned on.
            if (wanted && !OverlayPermission.granted(context)) OverlayPermission.ask(context)
        },
        icon = Lucide.PawPrint,
    )
    val granted = remember(resumed, on) { OverlayPermission.granted(context) }
    if (on && !granted) {
        NavRow(
            title = stringResource(Res.string.a3_overlay_permission),
            detail = stringResource(Res.string.a3_overlay_permission_detail),
            icon = Lucide.Layers,
            onClick = { OverlayPermission.ask(context) },
        )
    }
    Divider()
    NavRow(
        title = stringResource(Res.string.a3_wallpaper),
        detail = stringResource(Res.string.a3_wallpaper_detail),
        icon = Lucide.Wallpaper,
        onClick = { openWallpaperPicker(context) },
    )
}

/** The system's live wallpaper preview with Kyllene's set in it; the wallpaper list where that isn't offered. */
private fun openWallpaperPicker(context: Context) {
    val component = ComponentName(context.packageName, APPEARANCE3_WALLPAPER_SERVICE)
    val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
        .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(direct)
    } catch (_: ActivityNotFoundException) {
        runCatching { context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** The app's live wallpaper service (androidApp's appearance3/Appearance3WallpaperService.kt). */
private const val APPEARANCE3_WALLPAPER_SERVICE = "dev.hermeskotlin.android.appearance3.Appearance3WallpaperService"

internal actual fun appearance3SquarePicture(image: ByteArray): ByteArray? = runCatching {
    val bitmap = decodeUpright(image, BOT_PHOTO_EDGE * 2) ?: return null
    val (left, top, side) = centreSquare(bitmap.width, bitmap.height)
    val square = Bitmap.createScaledBitmap(Bitmap.createBitmap(bitmap, left, top, side, side), BOT_PHOTO_EDGE, BOT_PHOTO_EDGE, true)
    ByteArrayOutputStream().also { square.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}.getOrNull()
