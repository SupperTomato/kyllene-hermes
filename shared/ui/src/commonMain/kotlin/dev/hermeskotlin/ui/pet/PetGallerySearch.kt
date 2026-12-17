package dev.hermeskotlin.ui.pet

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import dev.hermeskotlin.core.pet.PetChoice
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.port_pet_search
import org.jetbrains.compose.resources.stringResource

/** The pets whose name, or slug, holds [query]; every one for an empty query, in the gateway's order. */
internal fun List<PetChoice>.petGalleryMatching(query: String): List<PetChoice> {
    val needle = query.trim()
    if (needle.isEmpty()) return this
    return filter { pet -> pet.displayName.contains(needle, ignoreCase = true) || pet.slug.contains(needle, ignoreCase = true) }
}

/** The gallery's search box state, cleared as the sheet closes so the next `/pet` shows every pet again. */
@Composable
internal fun rememberPetGallerySearch(visible: Boolean): TextFieldState {
    val search = rememberTextFieldState()
    LaunchedEffect(visible) { if (!visible) search.setTextAndPlaceCursorAtEnd("") }
    return search
}

/** The search field above the Petdex grid: the gallery holds many pets, and the one wanted is often known by name. */
@Composable
internal fun PetGallerySearchField(search: TextFieldState) {
    val focus = LocalFocusManager.current
    TextField(
        state = search,
        placeholder = stringResource(Res.string.port_pet_search),
        leadingIcon = Lucide.Search,
        clearable = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        // The grid already shows the matches; Search puts the keyboard away to see them.
        onKeyboardAction = { focus.clearFocus() },
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
    )
}
