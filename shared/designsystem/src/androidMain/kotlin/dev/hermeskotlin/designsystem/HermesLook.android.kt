package dev.hermeskotlin.designsystem

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import java.io.File

// A variable font file is drawn at each weight through its `wght` axis (Font(File, weight) sets the axis to the weight).
actual fun hermesFontFamilyFromFiles(files: List<Pair<String, List<Int>>>): FontFamily =
    FontFamily(files.flatMap { (path, weights) -> weights.map { Font(File(path), lookWeight(it)) } })
