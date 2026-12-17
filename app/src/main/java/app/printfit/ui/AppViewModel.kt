package app.printfit.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.printfit.layout.Dim
import app.printfit.layout.LayoutSettings
import app.printfit.layout.Layouter
import app.printfit.pdf.ExportItem
import app.printfit.pdf.ExportOptions
import app.printfit.pdf.Exporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
) {
    val totalRot: Int get() = (exifRot + userRot) % 360
    val dim: Dim get() = if (totalRot % 180 == 0) Dim(rawW.toFloat(), rawH.toFloat()) else Dim(rawH.toFloat(), rawW.toFloat())
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    var items by mutableStateOf(listOf<Item>())
        private set
    var settings by mutableStateOf(LayoutSettings())
    var exportOpts by mutableStateOf(ExportOptions())
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    private var nextId = 1L

    /** Duplicates found during the last import, waiting for the user's Skip / Add anyway choice. */
    var pendingDups by mutableStateOf(listOf<Item>())
        private set

    fun addUris(uris: List<Uri>) {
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
        }
    }

    fun resolveDups(addAnyway: Boolean) {
        if (addAnyway) items = items + pendingDups
        pendingDups = emptyList()
    }

    private fun sha256(uri: Uri): String = try {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        getApplication<Application>().contentResolver.openInputStream(uri)?.use { s ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (e: Exception) { "" }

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
            while (maxOf(b.outWidth, b.outHeight) / (sample * 2) >= 360) sample *= 2
            val o = BitmapFactory.Options().apply { inSampleSize = sample }
            val thumb = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            if (thumb == null) null else Item(nextId++, uri, b.outWidth, b.outHeight, rot, thumb, hash = sha256(uri))
        }
    } catch (e: Exception) {
        null
    }

    fun rotate(id: Long) { items = items.map { if (it.id == id) it.copy(userRot = (it.userRot + 90) % 360) else it } }
    fun remove(id: Long) { items = items.filter { it.id != id } }
    fun clear() { items = emptyList() }

    fun export(target: Uri) {
        val snapshot = items
        val s = settings
        val opts = exportOpts
        val placements = Layouter.layout(snapshot.map { it.dim }, s)
        progress = 0 to snapshot.size
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cr = getApplication<Application>().contentResolver
                val out = cr.openOutputStream(target, "w") ?: error("Cannot open output")
                out.use {
                    Exporter.export(
                        cr,
                        snapshot.map { i -> ExportItem(i.uri, i.rawW, i.rawH, i.totalRot) },
                        placements, s, opts, it,
                    ) { d, t -> progress = d to t }
                }
                message = "PDF saved"
            } catch (e: Throwable) {
                message = "Export failed: ${e.message}"
            } finally {
                progress = null
            }
        }
    }
}
