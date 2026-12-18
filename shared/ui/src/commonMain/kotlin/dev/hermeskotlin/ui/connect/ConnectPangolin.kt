package dev.hermeskotlin.ui.connect

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/*
 * "Behind Pangolin?" on the connect page (endpoints4), ported from upstream PR #714 (MIT): a Pangolin resource
 * access token per address, saved before the test so the test, the sign-in and the chat all go through Pangolin.
 */

/** The Pangolin resource access token fields, and whether one is saved for this address already. */
internal class PangolinToken(
    val tokenId: TextFieldState,
    val tokenSecret: TextFieldState,
    val saved: Boolean,
    val onForget: () -> Unit,
)

/**
 * The "Behind Pangolin?" help row under Cloudflare Access's, opened by itself when Pangolin turned the test down, the
 * token typed is half filled, or one is saved for the address.
 */
@Composable
internal fun ConnectPangolinRow(pangolin: PangolinToken, result: ProbeResult?, error: AccessTokenProblem?, onTest: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(result, error, pangolin.saved) {
        if (result is ProbeResult.PangolinAccessBlocked || error != null || pangolin.saved) open = true
    }
    LunaOnboardingDivider()
    LunaOnboardingRow(Lucide.KeyRound, LunaOnbTint.key, stringResource(Res.string.port4_endpoints4_pangolin_behind), onClick = { open = !open }, expanded = open)
    if (open) LunaOnboardingOpened { PangolinTokenFields(pangolin, error, onTest) }
}

/** A Pangolin resource access token, sent with every request to this gateway's address. */
@Composable
internal fun PangolinTokenFields(pangolin: PangolinToken, error: AccessTokenProblem?, onTest: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PangolinHint(stringResource(Res.string.port4_endpoints4_pangolin_hint))
        if (pangolin.saved) {
            // The saved token as one block of its own, set apart from the help over it and the fields under it.
            // The status on its own line, the way to keep it under it, and Forget token at the block's end.
            Column(
                Modifier.fillMaxWidth()
                    .background(Theme[colors][well], RoundedCornerShape(Theme[radii][radiusMedium]))
                    .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StatusDot(Status.Ok, stringResource(Res.string.port4_endpoints4_pangolin_saved), Modifier.padding(end = 8.dp))
                PangolinHint(stringResource(Res.string.connect_access_keep), Modifier.padding(start = 16.dp, end = 8.dp))
                Button(
                    text = stringResource(Res.string.port4_polish9_pangolin_forget),
                    onClick = pangolin.onForget,
                    // A button, not a link, but quieter than the field's error under it.
                    variant = ButtonVariant.Outline,
                    size = ButtonSize.Small,
                    modifier = Modifier.align(Alignment.End).heightIn(min = MinTouchTarget),
                )
            }
        }
        val halfFilled = error?.let { stringResource(Res.string.port4_endpoints4_pangolin_half_filled) }
        // Half filled: the message goes on the field that's still empty.
        val secretEmpty = pangolin.tokenSecret.text.isBlank() && pangolin.tokenId.text.isNotBlank()
        TextField(
            state = pangolin.tokenId,
            label = stringResource(Res.string.port4_endpoints4_pangolin_token_id),
            error = halfFilled.takeUnless { secretEmpty },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
        )
        TextField(
            state = pangolin.tokenSecret,
            label = stringResource(Res.string.port4_endpoints4_pangolin_token_secret),
            password = true,
            error = halfFilled.takeIf { secretEmpty },
            supportingText = stringResource(if (isDesktop) Res.string.connect_client_secret_detail_desktop else Res.string.connect_client_secret_detail),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            onKeyboardAction = { onTest() },
        )
    }
}

@Composable
private fun PangolinHint(message: String, modifier: Modifier = Modifier) {
    Text(message, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = modifier)
}
