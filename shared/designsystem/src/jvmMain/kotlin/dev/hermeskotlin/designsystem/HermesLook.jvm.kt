package dev.hermeskotlin.designsystem

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.platform.FileFont
import java.io.File

// A variable font file is drawn at each weight through its `wght` axis. FileFont is the desktop's only loader that takes
// the variation settings; it is marked internal, so its use is opted into here alone (Compose is pinned in the catalogue).
@OptIn(InternalComposeUiApi::class)
actual fun hermesFontFamilyFromFiles(files: List<Pair<String, List<Int>>>): FontFamily =
    FontFamily(
        files.flatMap { (path, weights) ->
            weights.map { w ->
                val weight = lookWeight(w)
                FileFont(File(path), weight, FontStyle.Normal, FontVariation.Settings(weight, FontStyle.Normal))
            }
        },
    )
