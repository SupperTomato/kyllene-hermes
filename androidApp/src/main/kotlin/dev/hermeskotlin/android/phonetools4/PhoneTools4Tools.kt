package dev.hermeskotlin.android.phonetools4

import android.content.Context
import dev.hermeskotlin.android.phone.PhoneConfirmations
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.PhoneToolsBridge
import dev.hermeskotlin.core.phonetools4.AgentBoardStore
import dev.hermeskotlin.core.phonetools4.AgentBoardText
import dev.hermeskotlin.core.phonetools4.THEFT_TOOLS
import dev.hermeskotlin.core.phonetools4.toJson
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.koin.core.context.GlobalContext

/**
 * phonetools4's phone tools on Android, called from Tools3Runner with one line: `phone_board` writes the agent's widget
 * board; the anti-theft tools go to [AntiTheftTools]. Each is off until its switch is on (checked before this runs).
 */
internal class PhoneTools4Tools(private val context: Context, private val confirmations: PhoneConfirmations) {
    private val koin get() = GlobalContext.get()

    suspend fun run(tool: PhoneTool, args: JsonObject): JsonElement = when (tool) {
        PhoneTool.Board -> board(args)
        in THEFT_TOOLS -> AntiTheftTools(context, confirmations, koin).run(tool, args)
        else -> throw PhoneToolException(PhoneToolsBridge.UNKNOWN_TOOL)
    }

    /** Writes, adds to, clears or reads the board; the widget draws it at once and while Luna is closed. */
    private suspend fun board(args: JsonObject): JsonElement {
        val request = AgentBoardText.parse(args)
        val board = koin.get<AgentBoardStore>().apply(request, null)
        runCatching { AgentBoardWidgets.draw(context.applicationContext, koin) }
        return board.toJson(widgetPlaced = AgentBoardWidgets.ids(context).isNotEmpty())
    }
}
