package dev.hermeskotlin.ui.files

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.hermeskotlin.ui.chat.decodeImageBitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FilesMarkupTest {

    @Test
    fun aPictureSitsCentredAndWholeInItsBox() {
        assertEquals(Rect(0f, 25f, 100f, 75f), filesFittedRect(Size(200f, 100f), Size(100f, 100f)))
        assertEquals(Rect(25f, 0f, 75f, 100f), filesFittedRect(Size(50f, 100f), Size(100f, 100f)))
        assertEquals(Rect.Zero, filesFittedRect(Size(0f, 10f), Size(100f, 100f)))
    }

    @Test
    fun touchesAreKeptAsFractionsOfThePicture() {
        val rect = Rect(0f, 25f, 100f, 75f)
        assertEquals(Offset(0.5f, 0.5f), filesToPicture(Offset(50f, 50f), rect))
        // Off the picture: held to its edge.
        assertEquals(Offset(1f, 0f), filesToPicture(Offset(150f, 0f), rect))
    }

    // Inside a UI test, as the app always is by the time anything is drawn: Compose's graphics are registered then.
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun strokesAreFlattenedIntoThePictureThatIsSent() = runComposeUiTest {
        setContent {}
        val white = ImageBitmap(40, 40).also { Canvas(it).drawRect(Rect(0f, 0f, 40f, 40f), Paint().apply { color = Color.White }) }
        val stroke = FilesStroke(Color(0xFFFF0000), 0.1f, listOf(Offset(0f, 0.5f), Offset(1f, 0.5f)))
        val flat = filesFlatten(white, listOf(stroke))
        assertEquals(40, flat.width)
        val pixels = IntArray(40 * 40)
        flat.readPixels(pixels)
        val middle = pixels[20 * 40 + 20]
        assertEquals(Color(0xFFFF0000).toArgb(), middle)
        assertEquals(Color.White.toArgb(), pixels[2 * 40 + 20])

        val jpeg = filesEncodeJpeg(flat, 90)
        assertTrue(jpeg.size > 100)
        assertNotNull(decodeImageBitmap(jpeg, 100))
        assertNotNull(decodeImageBitmap(filesEncodePng(flat), 100))
    }
}
