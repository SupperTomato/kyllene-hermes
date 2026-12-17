package dev.hermeskotlin.ui.appearance3

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.WandSparkles
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.appearance3.Appearance3Generation
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.chat.rememberImageBitmap
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** Where a generated bot picture stands in its dialog. */
private sealed interface PictureStep {
    data object Writing : PictureStep
    data object Making : PictureStep
    data class Made(val png: ByteArray) : PictureStep
    data class Failed(val message: String?) : PictureStep
}

/**
 * The bot editor's "Generate a picture" (renatosneves' BotAppearanceEditor): the gateway's `image.generate` draws one
 * square picture from what the user writes, on their tap, once; the dialog says which image model it goes to first.
 * The picture is cut to the bot picture's size like a picked photo and handed to [onPicture]; it is uploaded only
 * with the rest of the edit, after the upload is confirmed.
 */
@Composable
fun Appearance3BotPictureButton(enabled: Boolean, onPicture: (ByteArray) -> Unit) {
    val generation = remember { KoinPlatform.getKoinOrNull()?.getOrNull<Appearance3Generation>() } ?: return
    var open by remember { mutableStateOf(false) }
    Button(
        stringResource(Res.string.a3_botpic_generate),
        onClick = { open = true },
        enabled = enabled,
        variant = ButtonVariant.Ghost,
        size = ButtonSize.Small,
        leadingIcon = Lucide.WandSparkles,
    )
    if (open) PictureDialog(generation, onDismiss = { open = false }, onUse = { open = false; onPicture(it) })
}

@Composable
private fun PictureDialog(generation: Appearance3Generation, onDismiss: () -> Unit, onUse: (ByteArray) -> Unit) {
    val prompt = rememberTextFieldState()
    var typed by remember { mutableStateOf("") }
    LaunchedEffect(prompt) { snapshotFlow { prompt.text.toString() }.collect { typed = it } }
    var step by remember { mutableStateOf<PictureStep>(PictureStep.Writing) }
    // Free to ask: the config's image model and whether there's a backend at all; nothing is drawn.
    var model by remember { mutableStateOf<String?>(null) }
    var available by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(generation) {
        available = runCatching { generation.imageAvailable() }.getOrDefault(false)
        model = runCatching { generation.imageModel() }.getOrNull()
    }
    val scope = rememberCoroutineScope()
    val modelWords = model ?: stringResource(Res.string.a3_botpic_model_default)
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.a3_botpic_title),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            when (val now = step) {
                is PictureStep.Made -> Button(stringResource(Res.string.a3_botpic_use), onClick = { onUse(now.png) })
                else -> Button(
                    stringResource(Res.string.a3_botpic_make),
                    enabled = step !is PictureStep.Making && available == true && typed.isNotBlank(),
                    onClick = {
                        step = PictureStep.Making
                        scope.launch {
                            step = try {
                                val image = generation.generateImage(typed.trim())
                                withContext(Dispatchers.Default) { appearance3SquarePicture(image) }?.let { PictureStep.Made(it) } ?: PictureStep.Failed(null)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                PictureStep.Failed(e.message)
                            }
                        }
                    },
                )
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(state = prompt, label = stringResource(Res.string.a3_botpic_prompt), placeholder = stringResource(Res.string.a3_botpic_prompt_hint), singleLine = false, maxLines = 3)
            Text(
                if (available == false) stringResource(Res.string.a3_botpic_unavailable) else stringResource(Res.string.a3_botpic_cost, modelWords),
                style = Theme[typography][bodySmall],
                color = Theme[colors][if (available == false) danger else textTertiary],
            )
            when (val now = step) {
                PictureStep.Making -> Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { Spinner() }
                is PictureStep.Made -> rememberImageBitmap(now.png, maxEdge = 256)?.let {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(128.dp).clip(RoundedCornerShape(36.dp)))
                    }
                }
                is PictureStep.Failed -> Text(now.message ?: stringResource(Res.string.a3_botpic_failed), style = Theme[typography][bodySmall], color = Theme[colors][danger])
                PictureStep.Writing -> Unit
            }
        }
    }
}

/**
 * Asks before a new bot picture goes to the gateway: it becomes the bot's face on every client, Desktop's included. The
 * picture is a plain PNG made here, without the photo's location or any other metadata. Call the returned function
 * with what to do once the user agrees.
 */
@Composable
fun rememberAppearance3UploadConfirm(): ((() -> Unit) -> Unit) {
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    pending?.let { go ->
        Dialog(
            visible = true,
            onDismissRequest = { pending = null },
            title = stringResource(Res.string.a3_upload_title),
            message = stringResource(Res.string.a3_upload_detail),
            actions = {
                Button(stringResource(Res.string.common_cancel), onClick = { pending = null }, variant = ButtonVariant.Ghost)
                Button(stringResource(Res.string.a3_upload_go), onClick = { pending = null; go() })
            },
        )
    }
    return remember { { go: () -> Unit -> pending = go } }
}

/**
 * [image] cut to the square at its middle, at the bot picture's size, as a new PNG (no metadata of the original goes
 * with it); null when it can't be read.
 */
internal expect fun appearance3SquarePicture(image: ByteArray): ByteArray?
