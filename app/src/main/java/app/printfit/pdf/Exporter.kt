package app.printfit.pdf

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import app.printfit.layout.LayoutSettings
import app.printfit.layout.Layouter
import app.printfit.layout.Placement
import java.io.BufferedOutputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** How pixels are stored when an image has to be re-encoded (resized to the DPI cap or not a plain JPEG). */
enum class Reencode(val label: String, val jpegQuality: Int) {
    JPEG95("JPEG 95", 95), JPEG80("JPEG 80", 80), LOSSLESS("Lossless", 0)
}

/** dpiCap = 0 means "original pixels": nothing is ever downsampled. */
data class ExportOptions(val dpiCap: Int = 0, val reencode: Reencode = Reencode.JPEG95)

/** Source image for export. [totalRot] = EXIF + user rotation, clockwise degrees. */
class ExportItem(val uri: Uri, val rawW: Int, val rawH: Int, val totalRot: Int)

object Exporter {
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
        var done = 0
        for (p in 0 until pages) {
            val draws = ArrayList<PdfWriter.Draw>()
            for (pl in byPage[p].orEmpty()) {
                val it = items[pl.index]
                val rot = (it.totalRot + pl.packRot) % 360
                val imgId = embed(cr, pdf, it, pl, rot, opts)
                // Box in pt; displayed w/h of the placement, y flipped to PDF origin (bottom-left).
                val w = pl.w * PdfWriter.MM_TO_PT
                val h = pl.h * PdfWriter.MM_TO_PT
                val x = pl.x * PdfWriter.MM_TO_PT
                val y = phPt - (pl.y * PdfWriter.MM_TO_PT) - h
                draws.add(PdfWriter.matrix(x, y, w, h, rot, imgId))
                onProgress(++done, placements.size)
            }
            pdf.page(pwPt, phPt, draws)
        }
        pdf.finish()
    }

    private fun embed(cr: ContentResolver, pdf: PdfWriter, it: ExportItem, pl: Placement, rot: Int, o: ExportOptions): Int {
        // Raw pixel width maps to the placed width unless the total rotation is 90/270.
        val quarter = rot % 180 != 0
        val placedWAlongRawW = if (quarter) pl.h else pl.w
        val effDpi = it.rawW / (placedWAlongRawW / 25.4f)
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
