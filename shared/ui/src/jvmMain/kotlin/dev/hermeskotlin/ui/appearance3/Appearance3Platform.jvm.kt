package dev.hermeskotlin.ui.appearance3

import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.bots.BOT_PHOTO_EDGE
import dev.hermeskotlin.ui.bots.centreSquare
import dev.hermeskotlin.ui.chat.decodeScaled
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect

// The desktop has no Galaxy fonts, no overlay windows and no live wallpaper.

@Composable
internal actual fun appearance3GalaxyFontFile(pkg: String): String? = null

@Composable
internal actual fun rememberAppearance3Galaxy(): Appearance3Galaxy? = null

@Composable
internal actual fun Appearance3PhoneRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) = Unit

internal actual fun appearance3SquarePicture(image: ByteArray): ByteArray? = runCatching {
    val source = decodeScaled(image, BOT_PHOTO_EDGE * 2) ?: return null
    source.use {
        val (left, top, side) = centreSquare(it.width, it.height)
        Image.makeFromBitmap(it).use { img ->
            Bitmap().use { square ->
                if (!square.allocN32Pixels(BOT_PHOTO_EDGE, BOT_PHOTO_EDGE)) return null
                Canvas(square).use { canvas ->
                    canvas.drawImageRect(
                        img,
                        Rect.makeXYWH(left.toFloat(), top.toFloat(), side.toFloat(), side.toFloat()),
                        Rect.makeWH(BOT_PHOTO_EDGE.toFloat(), BOT_PHOTO_EDGE.toFloat()),
                        FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR),
                        null,
                        true,
                    )
                }
                Image.makeFromBitmap(square).use { out -> out.encodeToData(EncodedImageFormat.PNG)?.bytes }
            }
        }
    }
}.getOrNull()
