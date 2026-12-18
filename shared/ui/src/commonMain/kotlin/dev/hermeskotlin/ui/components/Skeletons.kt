package dev.hermeskotlin.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Skeleton
import dev.hermeskotlin.designsystem.components.glass
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * A page of numbers on its way, as Insights lays them out: a headline figure, three glass tiles, a chart card and a
 * few bars, at the card edge (12dp).
 */
@Composable
fun ReportSkeleton() {
    val loading = stringResource(Res.string.app_loading)
    val card = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp).semantics(mergeDescendants = true) { contentDescription = loading },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Skeleton(Modifier.width(96.dp).height(12.dp), CircleShape)
            Skeleton(Modifier.width(168.dp).height(32.dp), RoundedCornerShape(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) {
                Column(
                    Modifier.weight(1f).glass(card).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Skeleton(Modifier.fillMaxWidth(0.6f).height(10.dp), CircleShape)
                    Skeleton(Modifier.fillMaxWidth(0.8f).height(20.dp), RoundedCornerShape(8.dp))
                }
            }
        }
        Box(Modifier.fillMaxWidth().glass(card).padding(16.dp)) {
            Skeleton(Modifier.fillMaxWidth().height(148.dp), RoundedCornerShape(12.dp))
        }
        Column(Modifier.fillMaxWidth().glass(card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf(0.4f, 0.28f, 0.18f).forEach { width ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Skeleton(Modifier.fillMaxWidth(width).height(12.dp), CircleShape)
                    Skeleton(Modifier.fillMaxWidth().height(6.dp), CircleShape)
                }
            }
        }
    }
}

/**
 * A list on its way, drawn as the list will be: [rows] stand-in rows in one glass card at the card edge, each a round
 * mark, a title and a quieter line, with dividers inset to the text.
 */
@Composable
fun ListSkeleton(rows: Int = 6) {
    val loading = stringResource(Res.string.app_loading)
    Column(
        Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp).semantics(mergeDescendants = true) { contentDescription = loading },
    ) {
        Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(Theme[radii][radiusLarge]))) {
            repeat(rows) { i ->
                if (i > 0) Box(Modifier.padding(start = 62.dp).fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
                Row(
                    Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Skeleton(Modifier.size(38.dp), CircleShape)
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Skeleton(Modifier.fillMaxWidth(LINE_WIDTHS[i % LINE_WIDTHS.size]).height(12.dp), CircleShape)
                        Skeleton(Modifier.fillMaxWidth(LINE_WIDTHS[(i + 3) % LINE_WIDTHS.size] * 0.8f).height(9.dp), CircleShape)
                    }
                }
            }
        }
    }
}

private val LINE_WIDTHS = listOf(0.7f, 0.5f, 0.85f, 0.6f, 0.4f, 0.75f)
