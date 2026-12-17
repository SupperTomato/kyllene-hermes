package dev.hermeskotlin.android.connect

import android.app.Activity

/**
 * No in-app QR scanner in the `foss` build (Google's code scanner is Play services): the phone's own camera app opens
 * a gateway's setup link (`hermes://connect?…`) in Herald instead, and a link pasted into the address field works too.
 */
@Suppress("UNUSED_PARAMETER")
fun installConnectQrScanner(activity: Activity) = Unit
