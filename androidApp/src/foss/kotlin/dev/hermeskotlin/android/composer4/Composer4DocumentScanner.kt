package dev.hermeskotlin.android.composer4

import android.app.Activity

/**
 * No Google document scanner in the `foss` build (it is Play services): + › Scan document takes the pages with the
 * camera instead, and Luna makes the PDF (shared/ui Composer4Scan.android.kt).
 */
@Suppress("UNUSED_PARAMETER")
fun installComposer4DocumentScanner(activity: Activity) = Unit
