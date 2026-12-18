package dev.hermeskotlin.ui.replycards

import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SquareStack
import dev.hermeskotlin.core.uicards4.UiFenceCards
import dev.hermeskotlin.designsystem.components.ReplyFenceRenderer
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

internal val UiFenceCardRenderer = ReplyFenceRenderer { fence ->
    if (fence.streaming || !UiFenceCards.claims(fence.language)) return@ReplyFenceRenderer null
    val card = UiFenceCards.parseOrNull(fence.code) ?: return@ReplyFenceRenderer null
    {
        FenceCardFrame(stringResource(Res.string.uicards4_title), Lucide.SquareStack, fence.code, fence.language, fence.style) {
            UiFenceCard(card)
        }
    }
}
