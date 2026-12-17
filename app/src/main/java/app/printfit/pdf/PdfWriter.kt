package app.printfit.pdf

import java.io.OutputStream
import java.util.Locale

/**
 * Minimal streaming PDF 1.4 writer. Objects are written as they are produced; stream lengths
 * are indirect objects so big image streams never have to be buffered just to learn their size.
 * Pure JVM, no Android deps.
 */
class PdfWriter(output: OutputStream) {
    private val out = Counting(output)
    private val offsets = ArrayList<Long>() // index = object number - 1
    private val pageIds = ArrayList<Int>()
    private val catalogId: Int
    private val pagesId: Int

    private class Counting(val o: OutputStream) : OutputStream() {
        var count = 0L
        override fun write(b: Int) { o.write(b); count++ }
        override fun write(b: ByteArray, off: Int, len: Int) { o.write(b, off, len); count += len }
        override fun flush() = o.flush()
    }

    init {
        raw("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n")
        catalogId = reserve()
        pagesId = reserve()
    }

    private fun raw(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))

    private fun reserve(): Int { offsets.add(-1L); return offsets.size }

    private fun begin(id: Int) {
        offsets[id - 1] = out.count
        raw("$id 0 obj\n")
    }

    private fun end() = raw("endobj\n")

    /** Writes a stream object; [body] writes the (already filtered) stream bytes. Returns object id. */
    fun stream(dictEntries: String, body: (OutputStream) -> Unit): Int {
        val id = reserve()
        val lenId = reserve()
        begin(id)
        raw("<< $dictEntries /Length $lenId 0 R >>\nstream\n")
        val start = out.count
        body(out)
        val len = out.count - start
        raw("\nendstream\n")
        end()
        begin(lenId)
        raw("$len\n")
        end()
        return id
    }

    /** Image XObject. [filter] e.g. "/DCTDecode" or "/FlateDecode". */
    fun image(width: Int, height: Int, colorSpace: String, filter: String, body: (OutputStream) -> Unit): Int =
        stream(
            "/Type /XObject /Subtype /Image /Width $width /Height $height " +
                "/ColorSpace /$colorSpace /BitsPerComponent 8 /Filter $filter",
            body,
        )

    class Draw(val imageId: Int, val a: Float, val b: Float, val c: Float, val d: Float, val e: Float, val f: Float)

    fun page(widthPt: Float, heightPt: Float, draws: List<Draw>) {
        val sb = StringBuilder()
        for ((i, d) in draws.withIndex()) {
            sb.append("q ${n(d.a)} ${n(d.b)} ${n(d.c)} ${n(d.d)} ${n(d.e)} ${n(d.f)} cm /Im$i Do Q\n")
        }
        val bytes = sb.toString().toByteArray(Charsets.ISO_8859_1)
        val contentId = stream("") { it.write(bytes) }
        val id = reserve()
        begin(id)
        val xo = draws.withIndex().joinToString(" ") { (i, d) -> "/Im$i ${d.imageId} 0 R" }
        raw(
            "<< /Type /Page /Parent $pagesId 0 R /MediaBox [0 0 ${n(widthPt)} ${n(heightPt)}] " +
                "/Resources << /XObject << $xo >> >> /Contents $contentId 0 R >>\n",
        )
        end()
        pageIds.add(id)
    }

    fun finish() {
        begin(catalogId)
        raw("<< /Type /Catalog /Pages $pagesId 0 R >>\n")
        end()
        begin(pagesId)
        raw("<< /Type /Pages /Count ${pageIds.size} /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] >>\n")
        end()
        val xrefPos = out.count
        raw("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (o in offsets) raw(String.format(Locale.US, "%010d 00000 n \n", o))
        raw("trailer\n<< /Size ${offsets.size + 1} /Root $catalogId 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        out.flush()
    }

    private fun n(v: Float): String = String.format(Locale.US, "%.4f", v).trimEnd('0').trimEnd('.')
        .ifEmpty { "0" }

    companion object {
        const val MM_TO_PT = 72f / 25.4f

        /**
         * Matrix placing the unit-square image into a box (x, y = bottom-left, w x h = displayed box in pt)
         * rotated clockwise by [rot] degrees (0/90/180/270).
         */
        fun matrix(x: Float, y: Float, w: Float, h: Float, rot: Int, imageId: Int): Draw = when (((rot % 360) + 360) % 360) {
            90 -> Draw(imageId, 0f, -h, w, 0f, x, y + h)
            180 -> Draw(imageId, -w, 0f, 0f, -h, x + w, y + h)
            270 -> Draw(imageId, 0f, h, -w, 0f, x + w, y)
            else -> Draw(imageId, w, 0f, 0f, h, x, y)
        }
    }
}

/** Reads width/height/component count from a JPEG without decoding it. Returns null if not a usable JPEG. */
object JpegInfo {
    class Info(val width: Int, val height: Int, val components: Int)

    fun parse(b: ByteArray): Info? {
        if (b.size < 4 || b[0] != 0xFF.toByte() || b[1] != 0xD8.toByte()) return null
        var i = 2
        while (i + 4 <= b.size) {
            if (b[i] != 0xFF.toByte()) { i++; continue }
            val m = b[i + 1].toInt() and 0xFF
            if (m == 0xFF) { i++; continue }
            if (m == 0xD8 || m == 0x01 || m in 0xD0..0xD7) { i += 2; continue }
            if (m == 0xD9 || m == 0xDA) return null // end / scan reached before any frame header
            val len = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
            val isSof = m in 0xC0..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC
            if (isSof) {
                if (i + 10 > b.size) return null
                // Only baseline (C0), extended (C1), progressive (C2) are decodable by PDF DCTDecode.
                if (m > 0xC2) return null
                val h = ((b[i + 5].toInt() and 0xFF) shl 8) or (b[i + 6].toInt() and 0xFF)
                val w = ((b[i + 7].toInt() and 0xFF) shl 8) or (b[i + 8].toInt() and 0xFF)
                val c = b[i + 9].toInt() and 0xFF
                return if (w > 0 && h > 0 && (c == 1 || c == 3)) Info(w, h, c) else null
            }
            i += 2 + len
        }
        return null
    }
}
