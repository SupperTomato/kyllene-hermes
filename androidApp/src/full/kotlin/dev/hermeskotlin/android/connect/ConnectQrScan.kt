package dev.hermeskotlin.android.connect

import android.app.Activity
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import dev.hermeskotlin.ui.connect.ConnectQrScanners
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.lang.ref.WeakReference

/**
 * The connect screen's Scan a QR code, with Google's code scanner: Play services shows its own camera screen, so the
 * app needs no camera permission, and hands back the code's text. Held by the activity weakly: a recreated activity
 * sets its own.
 */
fun installConnectQrScanner(activity: Activity) {
    val host = WeakReference(activity)
    ConnectQrScanners.scanner = scan@{
        val current = host.get() ?: return@scan null
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        try {
            GmsBarcodeScanning.getClient(current, options).startScan().await().rawValue
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Cancelled, or the scanner module couldn't be fetched: the address can still be typed or searched for.
            null
        }
    }
}
