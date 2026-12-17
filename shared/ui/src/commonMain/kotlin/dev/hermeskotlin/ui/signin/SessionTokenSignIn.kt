package dev.hermeskotlin.ui.signin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Sign-in with the gateway's deployment session token (`HERMES_DASHBOARD_SESSION_TOKEN`), as Hermes Desktop's
 * "Session token" connection. [alone]: it is the only way in, so the field shows straight away; beside a password or
 * the browser it waits behind a button. A token handed over by a setup link opens it too.
 */
@Composable
internal fun SessionTokenSignIn(
    token: TextFieldState,
    state: SignInUiState,
    alone: Boolean,
    error: String?,
    onSignIn: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val shown = alone || open || token.text.isNotEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!shown) {
            Button(
                text = stringResource(Res.string.port2_connect_token_use),
                onClick = { open = true },
                variant = ButtonVariant.Ghost,
                leadingIcon = Lucide.KeyRound,
                enabled = !state.signingIn,
                modifier = Modifier.fillMaxWidth(),
            )
            return@Column
        }
        TextField(
            state = token,
            label = stringResource(Res.string.port2_connect_token_label),
            supportingText = stringResource(Res.string.port2_connect_token_help),
            password = true,
            enabled = !state.signingIn,
            error = error,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go),
            onKeyboardAction = { onSignIn() },
        )
        Button(
            text = stringResource(if (state.signingIn && !state.waitingForBrowser) Res.string.signin_signing_in else Res.string.port2_connect_token_sign_in),
            onClick = onSignIn,
            loading = state.signingIn && !state.waitingForBrowser,
            enabled = !state.waitingForBrowser,
            variant = if (alone) ButtonVariant.Primary else ButtonVariant.Secondary,
            size = ButtonSize.Large,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
