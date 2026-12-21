package app.printfit.pdf

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import app.printfit.layout.CutMarks
import app.printfit.layout.LayoutSettings
import app.printfit.layout.Layouter
import app.printfit.layout.PageNumber
import app.printfit.layout.Placement
import java.io.BufferedOutputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How pixels are stored when an image has to be re-encoded (resized to the DPI cap or not a plain JPEG). */
enum class Reencode(val label: String, val jpegQuality: Int) {
    JPEG95("JPEG 95", 95), JPEG80("JPEG 80", 80), LOSSLESS("Lossless", 0)
}

/** dpiCap = 0 means "original pixels": nothing is ever downsampled. */
data class ExportOptions(val dpiCap: Int = 0, val reencode: Reencode = Reencode.JPEG95)

/**
 * Source image for export. [totalRot] = EXIF + user rotation (clockwise degrees), then flips,
 * then crop (fractions of the rotated+flipped picture, from its top-left).
 */
class ExportItem(
    val uri: Uri, val rawW: Int, val rawH: Int, val totalRot: Int,
    val flipH: Boolean = false, val flipV: Boolean = false,
    val cl: Float = 0f, val ct: Float = 0f, val cr: Float = 1f, val cb: Float = 1f,
)

object Exporter {
    /** Pixels per inch of the raw image width once placed (accounts for crop and rotation). */
    fun effectiveDpi(rawW: Int, totalRot: Int, cl: Float, ct: Float, cr: Float, cb: Float, pl: Placement): Float {
        val pre = pl.packRot % 180 != 0
        val bw = if (pre) pl.h else pl.w // box before the pack rotation (mm)
        val bh = if (pre) pl.w else pl.h
        val fw = bw / (cr - cl) // whole (uncropped) picture in mm
        val fh = bh / (cb - ct)
        val across = if (totalRot % 180 == 0) fw else fh // mm covered by the raw image width
        return rawW / (across / 25.4f)
    }

    /**
     * Writes a PDF with each page at true physical size (1 PDF pt = 1/72 in, MediaBox = paper size).
     * Plain JPEGs are embedded byte-for-byte (DCTDecode) unless the DPI cap forces a downsample.
     */
    fun export(
        cr: ContentResolver,
        items: List<ExportItem>,
        placements: List<Placement>,
        settings: LayoutSettings,
        opts: ExportOptions,
        output: OutputStream,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ) {
        val pdf = PdfWriter(BufferedOutputStream(output, 64 * 1024))
        val pages = Layouter.pageCount(placements)
        val pwPt = settings.pageW * PdfWriter.MM_TO_PT
        val phPt = settings.pageH * PdfWriter.MM_TO_PT
        val byPage = placements.groupBy { it.page }
        // Copies of one picture share a single embedded image (the file is read and stored once).
        val embedded = HashMap<String, Int>()
        var done = 0
        for (p in 0 until pages) {
            val draws = ArrayList<PdfWriter.Draw>()
            for (pl in byPage[p].orEmpty()) {
                val it = items[pl.index]
                val effDpi = effectiveDpi(it.rawW, it.totalRot, it.cl, it.ct, it.cr, it.cb, pl)
                val down = opts.dpiCap > 0 && effDpi > opts.dpiCap * 1.05f
                val imgId = embedded.getOrPut("${it.uri}|${if (down) effDpi.roundToInt().toString() else "raw"}") {
                    embed(cr, pdf, it, effDpi, opts)
                }
                val w = pl.w * PdfWriter.MM_TO_PT
                val h = pl.h * PdfWriter.MM_TO_PT
                val x = pl.x * PdfWriter.MM_TO_PT
                val y = phPt - (pl.y * PdfWriter.MM_TO_PT) - h
                val ops = PdfWriter.drawOps(x, y, w, h, it.totalRot, it.flipH, it.flipV, pl.packRot, it.cl, it.ct, it.cr, it.cb)
                draws.add(PdfWriter.Draw(imgId, ops))
                onProgress(++done, placements.size)
            }
            val label = if (settings.showPageNumbers) "${p + 1} / $pages" else null
            pdf.page(
                pwPt, phPt, draws, label, PageNumber.SIZE_PT, PageNumber.BASELINE_FROM_BOTTOM_MM * PdfWriter.MM_TO_PT,
                if (settings.cutMarks) markOps(byPage[p].orEmpty(), phPt) else "",
            )
        }
        pdf.finish()
    }

    private fun f(v: Float): String = String.format(java.util.Locale.US, "%.3f", v)

    /** Hairline black corner marks for every placement on a page (PDF origin is bottom-left). */
    private fun markOps(pls: List<Placement>, phPt: Float): String {
        val sb = StringBuilder("q 0 G 0.3 w\n")
        for (pl in pls) for (sg in CutMarks.segments(pl)) {
            sb.append("${f(sg[0] * PdfWriter.MM_TO_PT)} ${f(phPt - sg[1] * PdfWriter.MM_TO_PT)} m ")
            sb.append("${f(sg[2] * PdfWriter.MM_TO_PT)} ${f(phPt - sg[3] * PdfWriter.MM_TO_PT)} l S\n")
        }
        return sb.append("Q\n").toString()
    }

    private fun embed(cr: ContentResolver, pdf: PdfWriter, it: ExportItem, effDpi: Float, o: ExportOptions): Int {
        val needsDownsample = o.dpiCap > 0 && effDpi > o.dpiCap * 1.05f

        if (!needsDownsample) {
            val bytes = cr.openInputStream(it.uri)?.use { s -> s.readBytes() }
            val info = bytes?.let { b -> JpegInfo.parse(b) }
            if (bytes != null && info != null) {
                val cs = if (info.components == 1) "DeviceGray" else "DeviceRGB"
                return pdf.image(info.width, info.height, cs, "/DCTDecode") { out -> out.write(bytes) }
            }
        }
        return reencode(cr, pdf, it, effDpi, o)
    }

    private fun reencode(cr: ContentResolver, pdf: PdfWriter, it: ExportItem, effDpi: Float, o: ExportOptions): Int {
        val scale = if (o.dpiCap > 0 && effDpi > o.dpiCap) o.dpiCap / effDpi else 1f
        val tw = max(1, ceil(it.rawW * scale).toInt())
        val th = max(1, ceil(it.rawH * scale).toInt())

        // Decode with the largest power-of-two subsample that still keeps >= target pixels.
        var sample = 1
        while (it.rawW / (sample * 2) >= tw && it.rawH / (sample * 2) >= th) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val src = cr.openInputStream(it.uri)?.use { s -> BitmapFactory.decodeStream(s, null, opts) }
            ?: error("Cannot decode image")

        // Flatten onto white (PDF image has no alpha) at target size.
        val flat = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val c = Canvas(flat)
        c.drawColor(Color.WHITE)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        c.drawBitmap(src, Rect(0, 0, src.width, src.height), Rect(0, 0, tw, th), paint)
        if (src !== flat) src.recycle()

        val id = if (o.reencode == Reencode.LOSSLESS) {
            pdf.image(tw, th, "DeviceRGB", "/FlateDecode") { out -> writeFlateRgb(flat, out) }
        } else {
            pdf.image(tw, th, "DeviceRGB", "/DCTDecode") { out ->
                flat.compress(Bitmap.CompressFormat.JPEG, o.reencode.jpegQuality, out)
            }
        }
        flat.recycle()
        return id
    }

    private fun writeFlateRgb(bm: Bitmap, out: OutputStream) {
        val d = DeflaterOutputStream(NoClose(out), Deflater(6))
        val w = bm.width
        val px = IntArray(w)
        val row = ByteArray(w * 3)
        for (y in 0 until bm.height) {
            bm.getPixels(px, 0, w, 0, y, w, 1)
            var j = 0
            for (p in px) {
                row[j++] = (p shr 16).toByte(); row[j++] = (p shr 8).toByte(); row[j++] = p.toByte()
            }
            d.write(row)
        }
        d.finish()
    }

    private class NoClose(val o: OutputStream) : OutputStream() {
        override fun write(b: Int) = o.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = o.write(b, off, len)
        override fun flush() = o.flush()
        override fun close() {}
    }
}
