package dev.hermeskotlin.ui

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hermeskotlin.core.settings.AppMarkStore
import dev.hermeskotlin.ui.chat.rememberImageBitmap
import org.koin.compose.koinInject

/**
 * The user's own picture for the app's mark (the summit on an empty chat), or null to draw the summit itself. Kept
 * per device. Provided where the app is themed; previews and tests draw the summit.
 */
val LocalAppMarkPicture = staticCompositionLocalOf<ByteArray?> { null }

/** The store behind Settings' App mark row; null (no row) where the app isn't running, as in previews and tests. */
val LocalAppMarkStore = staticCompositionLocalOf<AppMarkStore?> { null }

/** The stored mark picture, for [LocalAppMarkPicture]. */
@Composable
fun rememberAppMarkPicture(store: AppMarkStore = koinInject()): ByteArray? =
    store.picture.collectAsStateWithLifecycle().value?.image

/**
 * Draws the chosen mark picture into [modifier] (already sized and clipped) and says true, or says false when there
 * is none (or it can't be decoded yet), for the caller to draw the summit.
 */
@Composable
internal fun ChosenAppMark(modifier: Modifier): Boolean {
    val bitmap = LocalAppMarkPicture.current?.let { rememberImageBitmap(it, maxEdge = 256) } ?: return false
    Image(bitmap, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    return true
}
