package dev.hermeskotlin.ui.sessions

import dev.hermeskotlin.designsystem.components.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.GevConfigIssue
import dev.hermeskotlin.core.admin.GevHostApi
import dev.hermeskotlin.core.admin.gevWorstFirst
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The gateway and profile the open Config page is for, so its issues banner reads theirs; null in previews. */
internal val LocalGevConfigTarget = staticCompositionLocalOf<GevConfigTarget?> { null }

internal data class GevConfigTarget(val url: GatewayUrl, val profile: String?)

/** The [GevConfigTarget] of a saved gateway's address; null when it can't be read as one. */
internal fun gevConfigTarget(url: String, profile: String?): GevConfigTarget? = GatewayUrl.parseOrNull(url)?.let { GevConfigTarget(it, profile) }

/**
 * At the top of the Config page: how many problems Hermes found in its config.yaml (`/api/config/issues`, the warnings
 * it prints at launch where no app sees them). Tapping it lists each with its severity, message and hint. Read once as
 * the page opens; nothing on a gateway without the route.
 */
@Composable
internal fun GevConfigIssuesBanner() {
    val target = LocalGevConfigTarget.current ?: return
    val api = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GevHostApi>() }.getOrNull() } ?: return
    var issues by remember(target) { mutableStateOf<List<GevConfigIssue>?>(null) }
    LaunchedEffect(target) {
        issues = (api.configIssues(target.url, target.profile) as? ApiResult.Success)?.value?.issues?.filter { it.message.isNotBlank() }?.gevWorstFirst()
    }
    val found = issues?.takeIf { it.isNotEmpty() } ?: return
    var open by remember { mutableStateOf(false) }
    val errors = found.count { it.error }
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Row(
        Modifier.fillMaxWidth()
            .padding(bottom = 10.dp)
            // Errors on the danger's soft fill; warnings on glass.
            .then(if (errors > 0) Modifier.background(Theme[colors][dangerSoft], shape) else Modifier.glass(shape))
            .clickable(role = Role.Button) { open = true }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UnstyledIcon(
            if (errors > 0) Lucide.CircleAlert else Lucide.TriangleAlert,
            contentDescription = null,
            tint = if (errors > 0) Theme[colors][danger] else Theme[colors][warning],
            modifier = Modifier.size(18.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Res.string.gev_config_issues_title, found.size), style = Theme[typography][body], color = Theme[colors][textColor])
            Text(found.first().message, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = 2)
        }
        UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
    }
    BottomSheet(visible = open, onDismiss = { open = false }) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(Res.string.gev_config_issues_sheet), style = Theme[typography][dev.hermeskotlin.designsystem.heading], color = Theme[colors][textColor])
            Text(stringResource(Res.string.gev_config_issues_sheet_detail), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            found.forEach { issue -> GevConfigIssueRow(issue) }
        }
    }
}

@Composable
private fun GevConfigIssueRow(issue: GevConfigIssue) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        UnstyledIcon(
            if (issue.error) Lucide.CircleAlert else Lucide.TriangleAlert,
            contentDescription = stringResource(if (issue.error) Res.string.gev_config_issue_error else Res.string.gev_config_issue_warning),
            tint = if (issue.error) Theme[colors][danger] else Theme[colors][warning],
            modifier = Modifier.padding(top = 2.dp).size(16.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(issue.message, style = Theme[typography][body], color = Theme[colors][textColor])
            issue.hint?.takeIf { it.isNotBlank() }?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
        }
    }
}
