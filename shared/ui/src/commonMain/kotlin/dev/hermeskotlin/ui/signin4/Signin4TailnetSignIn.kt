package dev.hermeskotlin.ui.signin4

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.connect.LunaFirstRunSteps
import dev.hermeskotlin.ui.connect.LunaOnboardingHeading
import dev.hermeskotlin.ui.connect.LunaOnboardingNotice
import androidx.compose.foundation.layout.Spacer
import com.composables.icons.lucide.Clock
import dev.hermeskotlin.ui.connect.LunaOnboardingPage
import dev.hermeskotlin.ui.connect.LunaTryView
import org.koin.compose.getKoin
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Status
import dev.hermeskotlin.designsystem.components.StatusDot
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.textMuted
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.components.ScreenHeader
import dev.hermeskotlin.ui.components.ScreenScaffold
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import dev.hermeskotlin.ui.signin.SignInMethods
import dev.hermeskotlin.ui.signin.SignInUiState
import dev.hermeskotlin.ui.signin.signInErrorText
import dev.hermeskotlin.ui.signin.OrDivider
import com.composables.icons.lucide.Network

/**
 * The sign-in screen's tailnet way in: a button when the gateway lists the tailnet-identity sign-in, which signs in as
 * the device's tailnet identity with no password; on a tailnet address whose gateway doesn't, a line saying what the
 * gateway is missing for it. Nothing at all otherwise.
 */
@Composable
internal fun Signin4TailnetSignIn(methods: SignInMethods, state: SignInUiState, onSignIn: () -> Unit) {
    if (methods.tailnet) {
        if (methods.password || methods.browser) OrDivider()
        Button(
            text = stringResource(Res.string.port4_signin4_tailnet_button),
            onClick = onSignIn,
            enabled = !state.signingIn,
            leadingIcon = Lucide.Network,
            variant = if (methods.password || methods.sessionToken) ButtonVariant.Secondary else ButtonVariant.Primary,
            size = ButtonSize.Large,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(Res.string.port4_signin4_tailnet_detail),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        // With the password beside it the password field shows the error; alone, it shows here.
        if (!methods.password && !methods.browser) {
            state.error?.let { Text(signInErrorText(it), style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.padding(horizontal = 12.dp)) }
        }
    } else if (methods.tailnetMissing) {
        Text(
            stringResource(Res.string.port4_signin4_tailnet_missing),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textTertiary],
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}
