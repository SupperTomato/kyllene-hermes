package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.plugins.PluginsApi
import dev.hermeskotlin.designsystem.HermesTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class MagpieTabVisibilityTest {
    @Test
    fun returningToUsageRevealsTheLastSelectedTab() = withPage {
        onNodeWithText("Requests").performScrollTo().performClick().assertIsSelected()
        onNodeWithText("Accounts").performClick()
        assertSelectedChipVisible("Quotas")
        onNodeWithText("Usage").performClick()
        assertSelectedChipVisible("Requests")

        val chipRow = onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
        repeat(2) { chipRow.performTouchInput { swipeRight() } }
        mainClock.advanceTimeBy(1_000)
        onNodeWithText("Overview").assertIsDisplayed()
        onNodeWithText("Requests").assertIsSelected().assertIsNotDisplayed()
    }

    @Test
    fun selectingAnOffscreenTabRevealsItsChip() = withPage { viewModel ->
        onNodeWithText("Requests").assertIsNotDisplayed()
        runOnIdle { viewModel.select(MagpieTab.Requests) }
        assertSelectedChipVisible("Requests")
        onNodeWithText("Gateway").performClick()
        onNodeWithText("Playground").assertIsNotDisplayed()
        runOnIdle { viewModel.select(MagpieTab.Playground) }
        assertSelectedChipVisible("Playground")
    }

    private fun ComposeUiTest.assertSelectedChipVisible(label: String) {
        val chip = onNodeWithText(label).assertIsSelected().getUnclippedBoundsInRoot()
        val phone = onNodeWithTag("phone").getUnclippedBoundsInRoot()
        assertTrue(
            chip.left >= phone.left + 10.dp && chip.right <= phone.right - 10.dp,
            "Selected $label chip ($chip) should be fully inside the phone viewport ($phone)",
        )
    }

    private fun withPage(test: ComposeUiTest.(MagpieViewModel) -> Unit) {
        val client = HttpClient(MockEngine { error("Navigation must not make a gateway request") })
        try {
            val model = MagpieViewModel(MagpieApi(client, PluginsApi(client)))
            runComposeUiTest {
                setContent {
                    HermesTheme(ColorScheme.Dark) {
                        Box(Modifier.size(360.dp, 800.dp).testTag("phone")) {
                            MagpieView(
                                state = model.state.collectAsState().value,
                                onBack = {},
                                onSelect = model::select,
                                onSelectGroup = model::selectGroup,
                                onRefresh = {},
                                content = {},
                            )
                        }
                    }
                }
                test(model)
            }
        } finally {
            client.close()
        }
    }
}
