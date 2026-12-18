package dev.hermeskotlin.ui.composer4

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.chat.streamedSource
import dev.hermeskotlin.ui.chat.decodeUpright
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import java.io.File
import java.util.Calendar
import kotlin.random.Random

/** What Google's document scanner gave back. */
sealed interface Composer4ScanOutcome {
    /** The scan as one PDF, readable through [uri]. */
    data class Pdf(val uri: Uri) : Composer4ScanOutcome

    /** The user left the scanner without a scan. */
    data object Cancelled : Composer4ScanOutcome

    /** The scanner can't run here (its Play services module missing or failing): the camera takes the pages instead. */
    data object Unavailable : Composer4ScanOutcome
}

/**
 * Where the full build puts Google's document scanner (androidApp full `Composer4DocumentScanner.kt`, set by the activity
 * as it starts); null in the foss build, where Scan document takes the pages with the camera.
 */
object Composer4Scanners {
    @Volatile
    var scanner: (suspend () -> Composer4ScanOutcome)? = null
}

class Composer4DocumentScan internal constructor(private val begin: () -> Unit) {
    fun start() = begin()
}

/**
 * + › Scan document. With Google's scanner, its PDF is attached as it comes. Without it the camera takes a page at a
 * time into the app's cache, a dialog shows the pages with Add page, Attach as PDF and Discard, and Attach makes one PDF
 * of them ([composer4PagesPdf]). The pages are deleted once the PDF is made or the scan discarded; nothing leaves the
 * phone before the message is sent.
 */
@Composable
fun rememberComposer4DocumentScan(
    context: Context,
    onAttach: (OutgoingAttachment) -> Unit,
    onError: (String) -> Unit,
): Composer4DocumentScan {
    val scope = rememberCoroutineScope()
    val attach by rememberUpdatedState(onAttach)
    val failed by rememberUpdatedState(onError)
    // The page the camera is writing, and those taken: kept while the activity is recreated behind the camera.
    var shooting by rememberSaveable { mutableStateOf<String?>(null) }
    var taken by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var thumbs by remember { mutableStateOf<Map<String, ImageBitmap?>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }

    fun discard() {
        taken.orEmpty().forEach { File(it).delete() }
        taken = null
        thumbs = emptyMap()
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val path = shooting ?: return@rememberLauncherForActivityResult
        shooting = null
        val file = File(path)
        if (!saved || !file.exists() || file.length() == 0L) {
            file.delete()
            // Leaving the camera before the first page ends the scan; later, the pages so far stay.
            if (taken.isNullOrEmpty()) taken = null
            return@rememberLauncherForActivityResult
        }
        taken = taken.orEmpty() + path
        scope.launch {
            val thumb = withContext(Dispatchers.IO) { runCatching { decodeUpright(file.readBytes(), THUMB_EDGE)?.asImageBitmap() }.getOrNull() }
            thumbs = thumbs + (path to thumb)
        }
    }

    fun shoot() {
        val dir = scanDir(context)
        val file = File(dir, "page-${System.currentTimeMillis()}.jpg")
        shooting = file.absolutePath
        if (taken == null) taken = emptyList()
        try {
            camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.attachments", file))
        } catch (e: Exception) {
            shooting = null
            if (taken.isNullOrEmpty()) taken = null
            scope.launch { failed(getString(Res.string.android_attach_no_camera)) }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) shoot() else scope.launch { failed(getString(Res.string.composer4_scan_no_camera_permission)) }
    }

    fun cameraPage() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) shoot()
        else permission.launch(Manifest.permission.CAMERA)
    }

    fun start() {
        val google = Composer4Scanners.scanner
        if (google == null) {
            cameraPage()
            return
        }
        scope.launch {
            val outcome = try {
                google()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Composer4ScanOutcome.Unavailable
            }
            when (outcome) {
                is Composer4ScanOutcome.Pdf -> {
                    val read = withContext(Dispatchers.IO) { runCatching { pdfAttachment(context, outcome.uri) } }
                    read.onSuccess { attach(it) }.onFailure { failed(getString(Res.string.composer4_scan_failed)) }
                }
                Composer4ScanOutcome.Cancelled -> Unit
                Composer4ScanOutcome.Unavailable -> cameraPage()
            }
        }
    }

    Composer4ScanPagesDialog(
        pages = taken?.takeIf { it.isNotEmpty() }?.map { thumbs[it] },
        busy = busy,
        onAddPage = ::cameraPage,
        onAttach = {
            val pages = taken.orEmpty().map(::File)
            busy = true
            scope.launch {
                val made = withContext(Dispatchers.IO) { runCatching { pagesAttachment(context, pages) } }
                busy = false
                made.onSuccess {
                    discard()
                    attach(it)
                }.onFailure { failed(getString(Res.string.composer4_scan_failed)) }
            }
        },
        onDiscard = ::discard,
    )
    return remember { Composer4DocumentScan(::start) }
}

private fun scanDir(context: Context): File = File(context.cacheDir, SCAN_DIR).apply {
    mkdirs()
    // Pages and PDFs from an earlier day (a scan never sent) go now.
    listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > DAY_MS }?.forEach { it.delete() }
}

/** Now's scan name in local time. */
private fun scanName(): String {
    val now = Calendar.getInstance()
    return composer4ScanName(
        now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH),
        now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE),
    )
}

/** Google's PDF, copied into the cache, as one attachment. */
private fun pdfAttachment(context: Context, uri: Uri): OutgoingAttachment {
    val file = File(scanDir(context), "scan-${System.currentTimeMillis()}.pdf")
    val input = context.contentResolver.openInputStream(uri) ?: error("The scan can't be read.")
    input.use { from -> file.outputStream().use { from.copyTo(it) } }
    return asAttachment(file)
}

/** The camera's pages as one PDF ([composer4PagesPdf]), as one attachment; the pages are left to the caller. */
private fun pagesAttachment(context: Context, pages: List<File>): OutgoingAttachment {
    val file = File(scanDir(context), "scan-${System.currentTimeMillis()}.pdf")
    file.outputStream().use { out -> composer4PagesPdf(pages, out) }
    return asAttachment(file)
}

/** [file] as an attachment: read whole when it fits one socket message (then deleted), else read as it's sent. */
private fun asAttachment(file: File): OutgoingAttachment {
    val size = file.length()
    if (size > OutgoingAttachment.MAX_BYTES) {
        file.delete()
        error("The scan is too large.")
    }
    val id = "att-${Random.nextLong().toULong().toString(16)}"
    return if (size <= OutgoingAttachment.MAX_INLINE_BYTES) {
        val bytes = file.readBytes()
        file.delete()
        OutgoingAttachment(id, scanName(), "application/pdf", bytes)
    } else {
        OutgoingAttachment(id, scanName(), "application/pdf", ByteArray(0), source = streamedSource(size) { file.inputStream() })
    }
}

/**
 * Writes [pages] (photos, in order) as one PDF to [out]: each page upright, sampled down to [COMPOSER4_SCAN_PAGE_LONG_EDGE] px on its
 * long side (about 200 dpi on A4) and drawn on a white page of its own shape, at 72 points to the inch over 200 dpi.
 */
fun composer4PagesPdf(pages: List<File>, out: java.io.OutputStream) {
    require(pages.isNotEmpty()) { "No pages" }
    val pdf = PdfDocument()
    try {
        pages.forEachIndexed { index, page ->
            val bitmap = decodeUpright(page.readBytes(), COMPOSER4_SCAN_PAGE_LONG_EDGE) ?: error("Page ${index + 1} can't be read.")
            val (width, height) = composer4PdfPageSize(bitmap.width, bitmap.height)
            val sheet = pdf.startPage(PdfDocument.PageInfo.Builder(width, height, index + 1).create())
            drawPage(sheet.canvas, bitmap, width, height)
            pdf.finishPage(sheet)
            bitmap.recycle()
        }
        pdf.writeTo(out)
    } finally {
        pdf.close()
    }
}

private fun drawPage(canvas: Canvas, bitmap: Bitmap, width: Int, height: Int) {
    canvas.drawColor(Color.WHITE)
    canvas.drawBitmap(bitmap, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
}

private const val SCAN_DIR = "composer4-scans"
private const val DAY_MS = 24 * 60 * 60 * 1000L
private const val THUMB_EDGE = 240
