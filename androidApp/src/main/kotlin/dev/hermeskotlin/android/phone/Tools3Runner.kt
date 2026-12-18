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
    private val photos = Tools3Photos(context, confirmations, uploads)
    private val callLog = Tools3CallLog(context, confirmations)
    private val compose = Tools3Compose(context, confirmations)
    private val wifi = Tools3Wifi(context)
    private val screen = Tools3ScreenRecord(context, confirmations, uploads)

    suspend fun run(tool: PhoneTool, args: JsonObject, session: String): JsonElement = when (tool) {
        PhoneTool.Media -> media.run(args)
        PhoneTool.Speak -> speak.run(args)
        PhoneTool.Intent -> intent.run(args)
        PhoneTool.Photos -> photos.run(args)
        PhoneTool.CallLog -> callLog.run(args)
        PhoneTool.Compose -> compose.run(args)
        PhoneTool.Wifi -> wifi.run(args)
        PhoneTool.ScreenRecord -> screen.run(args)
        // Hermes changing the app's own settings, each one asked (entry3/Entry3SettingsTool.kt).
        PhoneTool.LunaSettings -> dev.hermeskotlin.android.entry3.Entry3SettingsTool(context, confirmations).run(args)
        // Round 4: texts, notifications, watch rules and a code's reveal (messages4/Messages4Tools.kt).
        PhoneTool.Messages, PhoneTool.Notifications, PhoneTool.Watch, PhoneTool.OtpReveal ->
            dev.hermeskotlin.android.messages4.Messages4Tools(context, confirmations).run(tool, args, session)
        // Round 4: screen control, each session asked (phonecontrol4/PhoneControl4Android.kt).
        PhoneTool.Control -> dev.hermeskotlin.android.phonecontrol4.PhoneControl4Tool(context, confirmations, uploads).run(args, session)
        // Round 4, phonetools4: the agent's board and the anti-theft tools (phonetools4/PhoneTools4Tools.kt).
        PhoneTool.Board, PhoneTool.TheftPhotos, PhoneTool.TheftLocation, PhoneTool.TheftAudio, PhoneTool.TheftLock, PhoneTool.TheftResponse ->
            dev.hermeskotlin.android.phonetools4.PhoneTools4Tools(context, confirmations).run(tool, args)
        else -> throw PhoneToolException(PhoneToolsBridge.UNKNOWN_TOOL)
    }
}
