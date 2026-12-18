package dev.hermeskotlin.ui.preview

import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.chat.ToolActivity

/**
 * Invented chats for Luna's chat snapshots (the mockup's Kyoto chat and the states around it). Fixtures only: no real
 * people, hosts or chat content.
 */
internal object LunaChatSamples {
    const val MODEL = "claude-opus-5-5"
    const val AT = 1_773_000_000.0

    private val PROMPT = "Plan two easy days in Kyoto in March. We're coming from Osaka. Temples, and one great ramen place."
    private val PLAN = "Here's an easy-paced plan, with the temples early before the crowds:\n\n" +
        "- **Day 1**: Fushimi Inari at 8, Tōfuku-ji, Gion at dusk\n" +
        "- **Day 2**: Bamboo grove, Tenryū-ji, riverside tea\n" +
        "- **Ramen**: a small shop near Shijō, 10 min from Gion\n\n" +
        "> **Getting there:** the JR Special Rapid from Osaka takes about 30 minutes."
    private val SEARCHES = listOf(
        ToolActivity("t1", "web_search", detail = "Kyoto temples early morning", completed = true, durationSeconds = 4.2),
        ToolActivity("t2", "web_extract", detail = "fixture.example/kyoto-guide", completed = true, durationSeconds = 6.1),
        ToolActivity("t3", "web_extract", detail = "fixture.example/ramen", completed = true, durationSeconds = 3.7),
    )

    fun kyoto() = ChatState(
        storedSessionId = "chat", historyLoaded = true, model = MODEL,
        messages = listOf(
            ChatMessage.User("u1", PROMPT, timestamp = AT),
            ChatMessage.Assistant("a1", text = PLAN, tools = SEARCHES, timestamp = AT + 40),
        ),
    )

    fun working() = ChatState(
        storedSessionId = "chat", historyLoaded = true, model = MODEL, running = true,
        messages = kyoto().messages + listOf(
            ChatMessage.User("u2", "Could we swap Day 2 for Nara instead? We'd like to see the deer.", timestamp = AT + 120),
            ChatMessage.Assistant(
                "a2", text = "Nara is an easy swap: it's 45 minutes from Kyoto on the Kintetsu line, and the",
                tools = listOf(ToolActivity("t4", "web_search", detail = "Kyoto to Nara train time", running = true)),
                streaming = true,
            ),
        ),
    )

    fun cards() = ChatState(
        storedSessionId = "chat", historyLoaded = true, model = MODEL,
        messages = listOf(
            ChatMessage.User("u1", "Compare the two routes and give me the fare maths.", timestamp = AT),
            ChatMessage.Assistant(
                "a1", timestamp = AT + 30,
                text = "Two ways to get there:\n\n" +
                    "```mermaid\ngraph LR\n  Osaka --> Kyoto\n  Kyoto --> Nara\n  Osaka --> Nara\n```\n\n" +
                    "| Route | Time | Fare |\n|---|---|---|\n| JR Special Rapid | 30 min | ¥580 |\n| Kintetsu | 45 min | ¥760 |\n\n" +
                    "```kotlin\nval total = fares.sumOf { it.yen }\nprintln(\"Total: ¥${'$'}total\")\n```",
            ),
        ),
    )

    fun approval() = kyoto().let { base ->
        base.copy(
            running = true,
            messages = base.messages + ChatMessage.User("u2", "Clean up the old build before you start.", timestamp = AT + 90) +
                ChatMessage.Assistant("a2", tools = listOf(ToolActivity("t5", "terminal", detail = "rm -rf build/", running = true)), streaming = true),
            inputRequests = listOf(
                InputRequest.Approval(
                    "r1", command = "rm -rf build/", description = "Delete the build folder", toolName = "terminal",
                    choices = listOf(ApprovalChoice.Once, ApprovalChoice.Session, ApprovalChoice.Always, ApprovalChoice.Deny),
                ),
            ),
        )
    }

    fun botChat() = ChatState(
        storedSessionId = "bot", historyLoaded = true, model = MODEL,
        messages = listOf(
            ChatMessage.User("u1", "The pendant link drops after a minute. Can you find out why?", timestamp = AT),
            ChatMessage.Assistant(
                "a1", timestamp = AT + 50,
                tools = listOf(ToolActivity("t1", "read_file", detail = "notify/handler.kt", completed = true, durationSeconds = 0.4)),
                text = "The notify handler now keeps the link alive: it was closing the socket when the screen went off.",
            ),
        ),
    )
}
