package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.GeneratedImage
import dev.hermeskotlin.core.chat.MESSAGE_AGENT_TOOL
import dev.hermeskotlin.core.chat.ReplyBlock
import dev.hermeskotlin.core.chat.extractReplyMedia
import dev.hermeskotlin.core.chat.linkFileUris
import dev.hermeskotlin.core.chat.thoughtSeconds
import dev.hermeskotlin.designsystem.components.MarkdownText

/**
 * A reply in the order the model worked in: what it thought, what it said, the calls it then ran, and round again.
 * Calls with nothing said between them stay one pill, so only the loop's real breaks part it. [lastParagraph] is the
 * reply's growth modifier, for the last words only (the ones a finished reply can still gain).
 */
@Composable
internal fun ReplyOrderBlocks(
    blocks: List<ReplyBlock>,
    message: ChatMessage.Assistant,
    showReasoning: Boolean,
    showTools: Boolean,
    /** Pictures taken out of the text wherever they're repeated, as for the whole reply. */
    media: List<GeneratedImage>,
    source: CommentSource,
    selection: SelectionProbe,
    lastParagraph: Modifier,
) {
    val lastText = blocks.indexOfLast { it is ReplyBlock.Text }
    blocks.forEachIndexed { index, block ->
        when (block) {
            is ReplyBlock.Reasoning -> if (showReasoning) key("r$index") {
                Reasoning(
                    block.text,
                    message.streaming && index == blocks.lastIndex,
                    seconds = message.thoughtSeconds(block.start, block.start + block.text.length),
                )
            }
            is ReplyBlock.Tools -> {
                // Messages to other bots get their own line below the reply, so they aren't listed again here.
                val listed = block.tools.filter { it.name != MESSAGE_AGENT_TOOL }
                if (showTools && listed.isNotEmpty()) key("t${listed.first().id}") {
                    // While the turn runs its finished steps are listed as they land; once it ends they fold.
                    if (message.streaming) LiveSteps(listed, message.key) else Tools(listed, message.key)
                }
            }
            is ReplyBlock.Text -> key("s$index") {
                val shown = genUiShownText(block.text)
                val said = remember(shown, media) { extractReplyMedia(shown, media).first.trim() }
                if (said.isNotBlank()) {
                    // Not while it streams: the text and its blocks are still changing under the selection.
                    CommentableSelection(source.takeUnless { message.streaming }, selection) {
                        MarkdownText(
                            remember(said) { linkFileUris(said) },
                            modifier = if (index == lastText) lastParagraph else Modifier,
                            streaming = message.streaming && index == lastText,
                        )
                    }
                }
            }
        }
    }
}
