package dev.hermeskotlin.android.composer4

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import dev.hermeskotlin.ui.composer4.COMPOSER4_SCAN_MAX_PAGES
import dev.hermeskotlin.ui.composer4.Composer4ScanOutcome
import dev.hermeskotlin.ui.composer4.Composer4Scanners
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * + › Scan document with Google's document scanner (ML Kit, Play services): its own camera screen finds the page's
 * edges, straightens it and takes several pages, then hands back one PDF. The app needs no camera permission for it.
 * Held by the activity weakly: a recreated activity sets its own. Where the scanner's module can't be had, the composer
 * falls back to taking the pages with the camera ([Composer4ScanOutcome.Unavailable]).
 */
fun installComposer4DocumentScanner(activity: Activity) {
    val host = WeakReference(activity)
    Composer4Scanners.scanner = scan@{
        val current = host.get() as? ComponentActivity ?: return@scan Composer4ScanOutcome.Unavailable
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(false)
            .setPageLimit(COMPOSER4_SCAN_MAX_PAGES)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        val sender = try {
            GmsDocumentScanning.getClient(options).getStartScanIntent(current).await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@scan Composer4ScanOutcome.Unavailable
        }
        suspendCancellableCoroutine { done ->
            val key = "composer4-scan-${SCANS.incrementAndGet()}"
            val holder = arrayOfNulls<ActivityResultLauncher<IntentSenderRequest>>(1)
            val launcher = current.activityResultRegistry.register(key, ActivityResultContracts.StartIntentSenderForResult()) { result ->
                holder[0]?.unregister()
                val pdf = if (result.resultCode == Activity.RESULT_OK) {
                    GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pdf?.uri
                } else null
                if (done.isActive) done.resume(if (pdf != null) Composer4ScanOutcome.Pdf(pdf) else Composer4ScanOutcome.Cancelled)
            }
            holder[0] = launcher
            done.invokeOnCancellation { launcher.unregister() }
            try {
                launcher.launch(IntentSenderRequest.Builder(sender).build())
            } catch (_: Exception) {
                launcher.unregister()
                if (done.isActive) done.resume(Composer4ScanOutcome.Unavailable)
            }
        }
    }
}

private val SCANS = AtomicInteger()
