package dev.hermeskotlin.ui.appearance3

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Egg
import com.composables.icons.lucide.ImagePlus
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.appearance3.Appearance3Generation
import dev.hermeskotlin.core.pet.PetChoice
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.bots.rememberBotPhotoPicker
import dev.hermeskotlin.ui.chat.rememberImageBitmap
import dev.hermeskotlin.ui.pet.PetController
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * `/pet` › Generate a new pet (Desktop's pet generator): describe it, optionally with a reference photo, watch four
 * drafts come in, pick one and name it, hatch it into the animated pet, then adopt or discard it. Each paid step says
 * where it goes and how many pictures it makes before the user taps it.
 */
@Composable
fun Appearance3PetGenerateSheet(visible: Boolean, controller: PetController, onDismiss: () -> Unit, onAdopted: (String) -> Unit) {
    val generation = remember { KoinPlatform.getKoinOrNull()?.getOrNull<Appearance3Generation>() } ?: return
    val scope = rememberCoroutineScope()
    val maker = remember(controller) {
        Appearance3PetMaker(Appearance3GatewayPets(generation), scope, adopt = { slug ->
            controller.adopt(PetChoice(slug, slug, installed = true, spritesheetUrl = "", generated = true)).also(onAdopted)
        })
    }
    LaunchedEffect(visible) { if (visible) maker.check() }
    DisposableEffect(maker) { onDispose { maker.close() } }
    val state = maker.state.collectAsStateWithLifecycle().value
    val providerLabel = state.status?.providers?.firstOrNull { it.name == state.provider }?.label
        ?: state.status?.defaultProvider?.label ?: stringResource(Res.string.a3_pet_provider_default)
    BottomSheet(visible = visible, onDismiss = { maker.close(); onDismiss() }) {
        SheetHeader(stringResource(Res.string.a3_pet_title), stringResource(Res.string.a3_pet_detail))
        Column(
            Modifier.fillMaxWidth().heightIn(max = 620.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (val step = state.step) {
                Appearance3PetStep.Checking -> Centered { Spinner() }
                Appearance3PetStep.Unavailable -> Note(stringResource(Res.string.a3_pet_unavailable))
                Appearance3PetStep.Describe -> Describe(maker, state, providerLabel)
                is Appearance3PetStep.Drafting -> {
                    Note(stringResource(Res.string.a3_pet_drafting, providerLabel))
                    DraftGrid(step.drafts, picked = null, onPick = null)
                    Button(stringResource(Res.string.a3_pet_stop), onClick = maker::stop, variant = ButtonVariant.Secondary)
                }
                is Appearance3PetStep.Picking -> Picking(maker, step, providerLabel)
                is Appearance3PetStep.Hatching -> {
                    Draft(step.draft)
                    val progress = step.progress
                    Note(
                        if (progress == null) stringResource(Res.string.a3_pet_hatching, providerLabel)
                        else stringResource(Res.string.a3_pet_hatching_row, progress.state ?: "…", progress.done, progress.total),
                    )
                    Button(stringResource(Res.string.a3_pet_stop), onClick = maker::stop, variant = ButtonVariant.Secondary)
                }
                is Appearance3PetStep.Hatched -> {
                    Draft(step.draft)
                    Text(stringResource(Res.string.a3_pet_hatched, step.pet.displayName), style = Theme[typography][body], color = Theme[colors][textColor])
                    step.pet.warnings.forEach { Note(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(stringResource(Res.string.a3_pet_adopt), onClick = maker::adoptHatched, leadingIcon = Lucide.Egg)
                        Button(stringResource(Res.string.a3_pet_discard), onClick = maker::discard, variant = ButtonVariant.Ghost)
                    }
                }
                is Appearance3PetStep.Adopted -> {
                    Text(stringResource(Res.string.a3_pet_adopted, step.name), style = Theme[typography][body], color = Theme[colors][textColor])
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(stringResource(Res.string.a3_pet_done), onClick = { maker.close(); onDismiss() })
                        Button(stringResource(Res.string.a3_pet_another), onClick = maker::restart, variant = ButtonVariant.Ghost)
                    }
                }
            }
            state.error?.let { Note(it, error = true) }
        }
    }
}

@Composable
private fun Describe(maker: Appearance3PetMaker, state: Appearance3PetMakerState, providerLabel: String) {
    val prompt = rememberTextFieldState(state.prompt)
    LaunchedEffect(prompt) { snapshotFlow { prompt.text.toString() }.collect(maker::setPrompt) }
    var photoProblem by remember { mutableStateOf<String?>(null) }
    val pickPhoto = rememberBotPhotoPicker(onPicked = { maker.setReference(it); photoProblem = null }, onError = { photoProblem = it })
    TextField(state = prompt, label = stringResource(Res.string.a3_pet_prompt), placeholder = stringResource(Res.string.a3_pet_prompt_hint), singleLine = false, maxLines = 4)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        state.reference?.let { ref ->
            rememberImageBitmap(ref, maxEdge = 128)?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))) }
        }
        Button(
            stringResource(if (state.reference == null) Res.string.a3_pet_reference else Res.string.a3_pet_reference_change),
            onClick = pickPhoto,
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            leadingIcon = Lucide.ImagePlus,
        )
        if (state.reference != null) Button(stringResource(Res.string.common_remove), onClick = { maker.setReference(null) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
    }
    photoProblem?.let { Note(it, error = true) }
    val providers = state.status?.providers.orEmpty()
    if (providers.size > 1) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            providers.forEach { p ->
                Chip(p.label, selected = (state.provider ?: state.status?.defaultProvider?.name) == p.name, onClick = { maker.setProvider(p.name) })
            }
        }
    }
    Note(stringResource(Res.string.a3_pet_cost_drafts, providerLabel, Appearance3Generation.PET_DRAFTS))
    Button(
        stringResource(Res.string.a3_pet_generate),
        onClick = maker::generate,
        enabled = state.prompt.isNotBlank() || state.reference != null,
        leadingIcon = Lucide.Sparkles,
    )
}

@Composable
private fun Picking(maker: Appearance3PetMaker, step: Appearance3PetStep.Picking, providerLabel: String) {
    Note(stringResource(Res.string.a3_pet_pick))
    DraftGrid(step.drafts, step.picked, onPick = maker::pick)
    val name = rememberTextFieldState()
    var typed by remember { mutableStateOf("") }
    LaunchedEffect(name) { snapshotFlow { name.text.toString() }.collect { typed = it } }
    TextField(state = name, label = stringResource(Res.string.a3_pet_name))
    Note(stringResource(Res.string.a3_pet_cost_hatch, providerLabel, Appearance3Generation.HATCH_ROWS, Appearance3Generation.HATCH_MAX_IMAGES))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(stringResource(Res.string.a3_pet_hatch), onClick = { maker.hatch(typed) }, enabled = step.picked != null && typed.isNotBlank(), leadingIcon = Lucide.Egg)
        Button(stringResource(Res.string.a3_pet_start_over), onClick = maker::restart, variant = ButtonVariant.Ghost)
    }
}

/** Four slots, filled as drafts land; with [onPick], the picked one is ringed. */
@Composable
private fun DraftGrid(drafts: Map<Int, ByteArray>, picked: Int?, onPick: ((Int) -> Unit)?) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in 0 until 2) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (col in 0 until 2) {
                    val index = row * 2 + col
                    val image = drafts[index]
                    val isPicked = picked == index
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(shape)
                            .background(Theme[colors][surface2], shape)
                            .border(if (isPicked) 2.dp else 1.dp, Theme[colors][if (isPicked) accentText else stroke], shape)
                            .then(if (onPick != null && image != null) Modifier.handCursor().clickable { onPick(index) } else Modifier)
                            .semantics { selected = isPicked },
                        contentAlignment = Alignment.Center,
                    ) {
                        val bitmap = image?.let { rememberImageBitmap(it, maxEdge = 384) }
                        if (bitmap != null) Image(bitmap, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth()) else if (onPick == null) Spinner()
                    }
                }
            }
        }
    }
}

@Composable
private fun Draft(image: ByteArray?) {
    val bitmap = image?.let { rememberImageBitmap(it, maxEdge = 384) } ?: return
    Image(bitmap, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(160.dp).clip(RoundedCornerShape(Theme[radii][radiusMedium])))
}

@Composable
private fun Centered(content: @Composable () -> Unit) = Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { content() }

@Composable
private fun Note(words: String, error: Boolean = false) {
    Text(words, style = Theme[typography][bodySmall], color = Theme[colors][if (error) danger else textTertiary])
}
