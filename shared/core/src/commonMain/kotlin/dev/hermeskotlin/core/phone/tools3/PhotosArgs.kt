package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.PhoneToolException
import kotlinx.serialization.json.JsonObject

/** `phone_photos`: the newest [count] photos (only screenshots when [screenshots]), with [send] of them as previews. */
data class PhonePhotosRequest(val count: Int = 5, val screenshots: Boolean = false, val send: Int = 0)

fun parsePhotosArgs(args: JsonObject): PhonePhotosRequest {
    val count = args.tools3IntIn("count", 1..MAX_PHOTOS, 5)
    val send = args.tools3IntIn("send", 0..MAX_PHOTO_PREVIEWS, 0)
    if (send > count) throw PhoneToolException("send is at most count.")
    return PhonePhotosRequest(count, args.tools3Boolean("screenshots") ?: false, send)
}

const val MAX_PHOTOS = 20
const val MAX_PHOTO_PREVIEWS = 3

/** A preview's size: the longer side at most [max] pixels, never larger than the photo. */
fun photoPreviewSize(width: Int, height: Int, max: Int = PHOTO_PREVIEW_PX): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return 0 to 0
    val longer = maxOf(width, height)
    if (longer <= max) return width to height
    val scale = max.toDouble() / longer
    return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
}

const val PHOTO_PREVIEW_PX = 800
