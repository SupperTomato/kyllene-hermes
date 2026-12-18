package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.models.PickerModel
import dev.hermeskotlin.designsystem.HermesTheme
import dev.hermeskotlin.ui.preview.PageSamples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ModelPriceLayoutTest {
    @Test
    fun showsTheFullPriceAtPhoneWidth() {
        val provider = PageSamples.modelCatalog.providers.single { it.slug == "openrouter" }
        val model = provider.models.single { it.id == "z-ai/glm-5.3-flash" }
        val price = assertNotNull(model.price)
        for (fontScale in listOf(1f, 1.3f)) {
            runSkikoComposeUiTest(size = Size(360f, 880f), density = Density(1f, fontScale)) {
                setContent {
                    HermesTheme {
                        Box(Modifier.padding(horizontal = 12.dp)) {
                            ModelRow(
                                row = PickerModel("GLM 5.3 Flash", listOf(model)),
                                selection = ModelSelection(model.id, model.provider, model),
                                starred = true,
                                providerNames = mapOf(model.provider to "OpenRouter"),
                                showId = false,
                                onClick = {},
                                onPickVariant = {},
                                onToggleStar = {},
                            )
                        }
                    }
                }
                val layouts = mutableListOf<TextLayoutResult>()
                onNodeWithText(price, useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                val lines = 0 until layout.lineCount
                assertFalse(
                    lines.any(layout::isLineEllipsized),
                    "Price clipped at font scale $fontScale: ${layout.size}, ${layout.layoutInput.constraints}",
                )
                assertEquals(price.length, layout.getLineEnd(lines.last, visibleEnd = true))
                // Line bounds can land between pixels while Compose rounds the measured size.
                assertTrue(lines.all { layout.getLineRight(it) <= layout.size.width + 1f })
            }
        }
    }
}
