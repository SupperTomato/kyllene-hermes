package dev.hermeskotlin.core.replycards

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.TurnOutcome

/**
 * A task (one prompt and the reply it got) as steps for the flow chart: the prompt, thinking, each tool call by kind
 * (browser, search, reading or writing files, running code, the terminal, a question, handing work out), and the
 * answer, each with its state. Built from what the chat already holds; nothing is asked of the gateway.
 */
object TaskFlow {
    enum class Kind { Prompt, Thinking, Browser, Search, ReadFile, WriteFile, Code, Terminal, Question, Delegate, Memory, Tool, Reply }

    enum class State { Running, Waiting, Queued, Done, Failed, Stopped }

    data class Step(val kind: Kind, val label: String, val detail: String, val state: State, val toolId: String? = null)

    fun kindOf(tool: String): Kind {
        val n = tool.lowercase()
        return when {
            n.startsWith("browser") || n == "web_extract" || n == "fetch" -> Kind.Browser
            "search" in n && "file" !in n -> Kind.Search
            n == "read_file" || n == "search_files" || n == "list_files" || n == "glob" || n == "grep" -> Kind.ReadFile
            TurnFileChanges.isFileTool(n) -> Kind.WriteFile
            n == "execute_code" || n == "python" || n == "run_code" || n == "code_interpreter" -> Kind.Code
            CliDelegation.isTerminalTool(n) || n == "process" -> Kind.Terminal
            n == "clarify" || n == "ask_user" || n == "question" -> Kind.Question
            n == "delegate_task" || n == "message_agent" -> Kind.Delegate
            "memory" in n -> Kind.Memory
            else -> Kind.Tool
        }
    }

    /**
     * The steps of [reply]'s task, asked by [prompt]. [waitingOnUser]: the agent's question card is open, so a running
     * call waits on the user. A turn that was stopped leaves its unfinished calls stopped.
     */
    fun steps(prompt: ChatMessage.User?, reply: ChatMessage.Assistant, waitingOnUser: Boolean = false): List<Step> {
        val out = ArrayList<Step>()
        if (prompt != null) out += Step(Kind.Prompt, prompt.text.lineSequence().firstOrNull()?.take(120).orEmpty(), "", State.Done)
        val stopped = reply.outcome == TurnOutcome.Interrupted || reply.outcome == TurnOutcome.Error
        if (reply.reasoning.isNotBlank()) {
            out += Step(Kind.Thinking, "", reply.reasoning.trim().lineSequence().firstOrNull()?.take(120).orEmpty(),
                if (reply.streaming && reply.tools.isEmpty() && reply.text.isBlank()) State.Running else State.Done)
        }
        reply.tools.take(300).forEach { tool ->
            val state = when {
                tool.failed -> State.Failed
                tool.running && stopped -> State.Stopped
                tool.running && !reply.streaming -> State.Stopped
                tool.running && waitingOnUser -> State.Waiting
                tool.running -> State.Running
                else -> State.Done
            }
            val detail = (tool.summary ?: tool.detail ?: tool.input).orEmpty().lineSequence().firstOrNull()?.trim()?.take(140).orEmpty()
            out += Step(kindOf(tool.name), tool.name, detail, state, tool.id)
        }
        val replyState = when {
            reply.outcome == TurnOutcome.Error -> State.Failed
            reply.outcome == TurnOutcome.Interrupted -> State.Stopped
            reply.streaming && reply.text.isNotBlank() && reply.tools.none { it.running } -> State.Running
            reply.streaming -> State.Queued
            else -> State.Done
        }
        out += Step(Kind.Reply, "", reply.text.trim().lineSequence().firstOrNull()?.take(120).orEmpty(), replyState)
        return out
    }

    /** The step to follow: the first running or waiting one, else the last. */
    fun current(steps: List<Step>): Int {
        val live = steps.indexOfFirst { it.state == State.Running || it.state == State.Waiting }
        return if (live >= 0) live else steps.lastIndex
    }
}
