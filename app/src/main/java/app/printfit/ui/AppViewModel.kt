package app.printfit.ui

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.printfit.layout.Dim
import app.printfit.layout.LayoutSettings
import app.printfit.layout.Layouter
import app.printfit.pdf.ExportItem
import app.printfit.pdf.ExportOptions
import app.printfit.pdf.Est
import app.printfit.pdf.Exporter
import app.printfit.pdf.SizeEstimate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Crop as fractions (0..1) of the rotated+flipped picture, measured from its top-left. */
data class Crop(val l: Float = 0f, val t: Float = 0f, val r: Float = 1f, val b: Float = 1f) {
    val w: Float get() = r - l
    val h: Float get() = b - t
    val isFull: Boolean get() = l <= 0f && t <= 0f && r >= 1f && b >= 1f
    fun cw() = Crop(1f - b, l, 1f - t, r)
    fun ccw() = Crop(t, 1f - r, b, 1f - l)
    fun flipH() = Crop(1f - r, t, 1f - l, b)
    fun flipV() = Crop(l, 1f - b, r, 1f - t)
}

data class Item(
    val id: Long,
    val uri: Uri,
    val rawW: Int,
    val rawH: Int,
    val exifRot: Int,
    val thumb: Bitmap,
    val userRot: Int = 0,
    /** SHA-256 of the file bytes; identical files share a hash even if renamed. */
    val hash: String = "",
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val crop: Crop = Crop(),
    /** Per-image print size (longest side, mm) used by tight pack; null = use the global size. */
    val sizeMm: Float? = null,
    /** File size in bytes and whether it is a JPEG (used for the PDF size estimate). */
    val bytes: Long = 0L,
    val jpeg: Boolean = false,
) {
    val totalRot: Int get() = (exifRot + userRot) % 360
    private val rotW: Float get() = if (totalRot % 180 == 0) rawW.toFloat() else rawH.toFloat()
    private val rotH: Float get() = if (totalRot % 180 == 0) rawH.toFloat() else rawW.toFloat()

    fun toEst() = Est(rawW, rawH, totalRot, crop.l, crop.t, crop.r, crop.b, jpeg, bytes)

    /** Size the layout engine sees: rotated picture, then cropped. */
    val dim: Dim get() = Dim(rotW * crop.w, rotH * crop.h, sizeMm)
}

class Saved(val uri: Uri, val name: String, val autoShare: Boolean)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    var items by mutableStateOf(listOf<Item>())
        private set
    var settings by mutableStateOf(LayoutSettings())
    var exportOpts by mutableStateOf(ExportOptions())
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    /** Last saved PDF (Documents/PrintFit). autoShare = open the share sheet once. */
    var saved by mutableStateOf<Saved?>(null)
        private set

    private var nextId = 1L

    private val prefs = app.getSharedPreferences("printfit", android.content.Context.MODE_PRIVATE)

    /** Step of the mm steppers (1, 2 or 5), kept between launches. */
    var stepMm by mutableStateOf(prefs.getFloat("stepMm", 5f))
        private set

    fun changeStepMm(v: Float) {
        stepMm = v
        prefs.edit().putFloat("stepMm", v).apply()
    }

    /** Whether to suggest landscape when it needs fewer pages ("Don't ask again" turns this off for good). */
    var askLandscape by mutableStateOf(prefs.getBoolean("askLandscape", true))
        private set

    fun changeAskLandscape(on: Boolean) {
        askLandscape = on
        prefs.edit().putBoolean("askLandscape", on).apply()
    }

    /** True while files are being read, so the UI waits for the whole batch before suggesting anything. */
    var importing by mutableStateOf(false)
        private set

    // ---------------------------------------------------------------- import

    /** Duplicates found during the last import, waiting for the user's Skip / Add anyway choice. */
    var pendingDups by mutableStateOf(listOf<Item>())
        private set

    fun addUris(uris: List<Uri>) {
        importing = true
        viewModelScope.launch(Dispatchers.Default) {
            var failed = 0
            val seen = items.map { it.hash }.toHashSet()
            val dups = ArrayList<Item>()
            for (u in uris) {
                val it = load(u)
                when {
                    it == null -> failed++
                    it.hash.isNotEmpty() && !seen.add(it.hash) -> dups.add(it)
                    else -> withContext(Dispatchers.Main) { items = items + it }
                }
            }
            if (dups.isNotEmpty()) withContext(Dispatchers.Main) { pendingDups = pendingDups + dups }
            if (failed > 0) message = "$failed file(s) could not be read"
            withContext(Dispatchers.Main) { importing = false }
        }
    }

    fun resolveDups(addAnyway: Boolean) {
        if (addAnyway) items = items + pendingDups
        pendingDups = emptyList()
    }

    private class FileInfo(val hash: String, val bytes: Long, val jpeg: Boolean)

    /** One pass over the file: SHA-256, byte count, and a JPEG magic-number check. */
    private fun fileInfo(uri: Uri): FileInfo = try {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        var total = 0L
        var jpeg = false
        getApplication<Application>().contentResolver.openInputStream(uri)?.use { s ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                if (total == 0L && n >= 3) jpeg = buf[0] == 0xFF.toByte() && buf[1] == 0xD8.toByte() && buf[2] == 0xFF.toByte()
                md.update(buf, 0, n)
                total += n
            }
        }
        FileInfo(md.digest().joinToString("") { "%02x".format(it) }, total, jpeg)
    } catch (e: Exception) { FileInfo("", 0L, false) }

    private fun sizeOf(uri: Uri): Long = try {
        getApplication<Application>().contentResolver
            .query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)
            ?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L
    } catch (e: Exception) { 0L }

    private fun load(uri: Uri): Item? = try {
        val cr = getApplication<Application>().contentResolver
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, b) }
        if (b.outWidth <= 0 || b.outHeight <= 0) null else {
            val exif = cr.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
            val rot = when (exif) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
            var sample = 1
            while (maxOf(b.outWidth, b.outHeight) / (sample * 2) >= 480) sample *= 2
            val o = BitmapFactory.Options().apply { inSampleSize = sample }
            val thumb = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            if (thumb == null) null else {
                val fi = fileInfo(uri)
                Item(nextId++, uri, b.outWidth, b.outHeight, rot, thumb, hash = fi.hash, bytes = fi.bytes, jpeg = fi.jpeg)
            }
        }
    } catch (e: Exception) {
        null
    }

    // ------------------------------------------------------------------ edits

    private fun update(id: Long, f: (Item) -> Item) { items = items.map { if (it.id == id) f(it) else it } }

    /** Rotate the picture 90 degrees clockwise as seen on screen. */
    fun rotate(id: Long) = update(id) {
        // Flips are applied after rotation, so with exactly one flip active a visual cw turn is a ccw base turn.
        val ccw = it.flipH != it.flipV
        it.copy(userRot = (it.userRot + if (ccw) 270 else 90) % 360, crop = if (ccw) it.crop.ccw() else it.crop.cw())
    }
    fun flipH(id: Long) = update(id) { it.copy(flipH = !it.flipH, crop = it.crop.flipH()) }
    fun flipV(id: Long) = update(id) { it.copy(flipV = !it.flipV, crop = it.crop.flipV()) }
    fun setCrop(id: Long, c: Crop) = update(id) { it.copy(crop = c) }
    fun setSize(id: Long, mm: Float?) = update(id) { it.copy(sizeMm = mm) }
    fun remove(id: Long) { items = items.filter { it.id != id } }
    fun clear() { items = emptyList() }

    private val displayCache = HashMap<String, Bitmap>()

    /** Thumbnail with rotation and flips applied (no crop): what the user sees and crops. */
    fun display(it: Item): Bitmap {
        val key = "${it.id}_${it.totalRot}_${it.flipH}_${it.flipV}"
        return displayCache.getOrPut(key) {
            if (it.totalRot == 0 && !it.flipH && !it.flipV) it.thumb else {
                val m = Matrix()
                m.postRotate(it.totalRot.toFloat())
                m.postScale(if (it.flipH) -1f else 1f, if (it.flipV) -1f else 1f)
                Bitmap.createBitmap(it.thumb, 0, 0, it.thumb.width, it.thumb.height, m, true)
            }
        }
    }

    // ------------------------------------------------------------------ export

    /** Writes the PDF to Documents/PrintFit (visible in Files / Gallery apps), optionally opening the share sheet. */
    fun save(share: Boolean) {
        val snapshot = items
        if (snapshot.isEmpty()) return
        val dims = snapshot.map { it.dim }
        val s = Layouter.resolve(dims, settings) // fixes automatic orientation, same as the preview
        val opts = exportOpts
        val placements = Layouter.layout(dims, s)
        val exportItems = snapshot.map { i ->
            ExportItem(i.uri, i.rawW, i.rawH, i.totalRot, i.flipH, i.flipV, i.crop.l, i.crop.t, i.crop.r, i.crop.b)
        }
        progress = 0 to snapshot.size
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val app = getApplication<Application>()
                val cr = app.contentResolver
                val name = "PrintFit_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".pdf"
                val report = { d: Int, t: Int -> progress = d to t }
                val uri: Uri
                if (Build.VERSION.SDK_INT >= 29) {
                    val v = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/PrintFit")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val u = cr.insert(MediaStore.Files.getContentUri("external"), v) ?: error("Cannot create file")
                    try {
                        (cr.openOutputStream(u) ?: error("Cannot open output")).use {
                            Exporter.export(cr, exportItems, placements, s, opts, it, report)
                        }
                    } catch (e: Throwable) {
                        cr.delete(u, null, null)
                        throw e
                    }
                    cr.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                    uri = u
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "PrintFit")
                    dir.mkdirs()
                    val f = File(dir, name)
                    f.outputStream().use { Exporter.export(cr, exportItems, placements, s, opts, it, report) }
                    MediaScannerConnection.scanFile(app, arrayOf(f.path), arrayOf("application/pdf"), null)
                    uri = FileProvider.getUriForFile(app, app.packageName + ".files", f)
                }
                saved = Saved(uri, name, share)
                val size = sizeOf(uri)
                message = "Saved to Documents/PrintFit/$name" + if (size > 0) " · ${SizeEstimate.format(size)}" else ""
            } catch (e: Throwable) {
                message = "Export failed: ${e.message}"
            } finally {
                progress = null
            }
        }
    }

    /** Call after the share sheet has been opened so it is not opened again on recomposition. */
    fun shareConsumed() { saved = saved?.let { Saved(it.uri, it.name, false) } }
}
