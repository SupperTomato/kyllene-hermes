package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.ClipboardCopy
import com.composables.icons.lucide.FileCog
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Ruler
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.CliExecResult
import dev.hermeskotlin.core.admin.DoctorArea
import dev.hermeskotlin.core.admin.DoctorCheck
import dev.hermeskotlin.core.admin.DoctorOutput
import dev.hermeskotlin.core.admin.DoctorRemedy
import dev.hermeskotlin.core.admin.DoctorStatus
import dev.hermeskotlin.core.admin.GpuCard
import dev.hermeskotlin.core.admin.GpuTelemetry
import dev.hermeskotlin.core.admin.HostAwake
import dev.hermeskotlin.core.admin.HostExtrasApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** Prompt size, the support dump and config migration: more `hermes` upkeep, each followed as the others are. */
@Composable
internal fun MoreOperationsButtons(running: Boolean, busy: String?, confirm: AdminConfirmState, model: MaintenanceViewModel) {
    AdminButtons {
        Button(stringResource(Res.string.gwa3_ops_prompt_size), onClick = model::promptSize, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Ruler, enabled = !running && busy == null, loading = busy == "prompt-size")
        Button(stringResource(Res.string.gwa3_ops_dump), onClick = model::dump, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.FileText, enabled = !running && busy == null, loading = busy == "dump")
        val migrate = stringResource(Res.string.gwa3_ops_config_migrate)
        val ask = AdminAsk(migrate, stringResource(Res.string.gwa3_ops_config_migrate_detail), migrate, run = model::configMigrate)
        Button(migrate, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.FileCog, enabled = !running && busy == null, loading = busy == "config-migrate")
    }
    AdminHint(stringResource(Res.string.gwa3_ops_more_hint))
}
