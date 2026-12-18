package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.CopyableOnDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * About's credit: Luna is built on the MIT-licensed app named in [Res.string.luna_credit_based_on], whose licence
 * asks every copy to carry its notice. A tap shows the notice in full, as the repository's LICENSE has it.
 */
@Composable
internal fun LunaUpstreamCredit() {
    val credit = stringResource(Res.string.luna_credit_based_on)
    var open by rememberSaveable { mutableStateOf(false) }
    val toggle = stringResource(if (open) Res.string.luna_credit_hide_licence else Res.string.luna_credit_show_licence)
    if (!settingShown(credit, toggle, LUNA_UPSTREAM_LICENCE)) return
    Column(
        Modifier.fillMaxWidth().handCursor().clickable { open = !open }.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(credit, style = Theme[typography][body], color = Theme[colors][text])
        Text(toggle, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
    }
    if (open) {
        CopyableOnDesktop {
            Text(
                LUNA_UPSTREAM_LICENCE,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
            )
        }
    }
}

/** The upstream app's licence notice, word for word from the repository's LICENSE (MIT). */
internal const val LUNA_UPSTREAM_LICENCE =
    "MIT License\n" +
    "\n" +
    "Copyright (c) 2026 Giton22\n" +
    "\n" +
    "Permission is hereby granted, free of charge, to any person obtaining a copy\n" +
    "of this software and associated documentation files (the \"Software\"), to deal\n" +
    "in the Software without restriction, including without limitation the rights\n" +
    "to use, copy, modify, merge, publish, distribute, sublicense, and/or sell\n" +
    "copies of the Software, and to permit persons to whom the Software is\n" +
    "furnished to do so, subject to the following conditions:\n" +
    "\n" +
    "The above copyright notice and this permission notice shall be included in all\n" +
    "copies or substantial portions of the Software.\n" +
    "\n" +
    "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR\n" +
    "IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,\n" +
    "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE\n" +
    "AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER\n" +
    "LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,\n" +
    "OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE\n" +
    "SOFTWARE."
