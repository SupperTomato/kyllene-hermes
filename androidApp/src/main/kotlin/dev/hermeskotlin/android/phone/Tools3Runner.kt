package dev.hermeskotlin.android.phone

import android.content.Context
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.PhoneToolsBridge
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The round-3 phone tools on Android, called from [AndroidPhoneTools] for the tools it doesn't run itself. Each checks
 * its own permission and asks through [confirmations] as the older tools do.
 */
internal class Tools3Runner(
    private val context: Context,
    private val confirmations: PhoneConfirmations,
    private val uploads: PhoneToolUploads?,
) {
    private val media = Tools3Media(context)
    private val speak = Tools3Speak(context)
    private val intent = Tools3Intent(context, confirmations)

    suspend fun run(tool: PhoneTool, args: JsonObject, session: String): JsonElement = when (tool) {
        PhoneTool.Media -> media.run(args)
        PhoneTool.Speak -> speak.run(args)
        PhoneTool.Intent -> intent.run(args)
        else -> throw PhoneToolException(PhoneToolsBridge.UNKNOWN_TOOL)
    }
}
