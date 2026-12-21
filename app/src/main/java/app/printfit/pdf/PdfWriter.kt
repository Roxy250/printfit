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

    /** One image on a page. [ops] = PDF operators (cm / clip / cm) emitted between "q" and "/ImN Do". */
    class Draw(val imageId: Int, val ops: String)

    private var fontId = 0

    private fun font(): Int {
        if (fontId == 0) {
            fontId = reserve()
            begin(fontId)
            raw("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>\n")
            end()
        }
        return fontId
    }

    /**
     * [label] = tiny centred page number (grey Helvetica) with its baseline [labelBaselinePt] above the bottom edge.
     */
    fun page(
        widthPt: Float, heightPt: Float, draws: List<Draw>,
        label: String? = null, labelSizePt: Float = 6f, labelBaselinePt: Float = 10f,
        marks: String = "",
    ) {
        val sb = StringBuilder()
        for ((i, d) in draws.withIndex()) {
            sb.append("q ${d.ops} /Im$i Do Q\n")
        }
        sb.append(marks)
        if (label != null) {
            val x = (widthPt - helveticaWidth(label) * labelSizePt) / 2f
            sb.append("BT /F1 ${n(labelSizePt)} Tf 0.5 g ${n(x)} ${n(labelBaselinePt)} Td ($label) Tj ET\n")
        }
        val bytes = sb.toString().toByteArray(Charsets.ISO_8859_1)
        val contentId = stream("") { it.write(bytes) }
        val fid = if (label != null) font() else 0 // must be written before the page object starts
        val id = reserve()
        begin(id)
        val xo = draws.withIndex().joinToString(" ") { (i, d) -> "/Im$i ${d.imageId} 0 R" }
        val fontRes = if (label != null) " /Font << /F1 $fid 0 R >>" else ""
        raw(
            "<< /Type /Page /Parent $pagesId 0 R /MediaBox [0 0 ${n(widthPt)} ${n(heightPt)}] " +
                "/Resources << /XObject << $xo >>$fontRes >> /Contents $contentId 0 R >>\n",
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

    companion object {
        const val MM_TO_PT = 72f / 25.4f

        /** Width of [s] in em for Helvetica digits, space and slash (all a page number needs). */
        fun helveticaWidth(s: String): Float = s.sumOf { ch -> if (ch == ' ' || ch == '/') 0.278 else 0.556 }.toFloat()

        private fun n(v: Float): String = String.format(Locale.US, "%.4f", v).trimEnd('0').trimEnd('.')
            .ifEmpty { "0" }.let { if (it == "-0") "0" else it }

        /**
         * Operators that place an image into the final box (x, y = bottom-left, w x h, all in pt).
         * Order of edits on the picture: rotate [rot1] clockwise -> flip -> crop -> [packRot] clockwise
         * (packRot is 0 or 90, added by the layout engine). Crop is a fraction rect in the
         * rotated+flipped picture, measured from its top-left. Crop is a PDF clip, so JPEG bytes stay untouched.
         */
        fun drawOps(
            x: Float, y: Float, w: Float, h: Float,
            rot1: Int, flipH: Boolean, flipV: Boolean, packRot: Int,
            cl: Float, ct: Float, cr: Float, cb: Float,
        ): String {
            val pre = packRot % 180 != 0
            val bw = if (pre) h else w // box before the pack rotation
            val bh = if (pre) w else h
            val sb = StringBuilder()
            if (!pre) sb.append("1 0 0 1 ${n(x)} ${n(y)} cm ") else sb.append("0 -1 1 0 ${n(x)} ${n(y + bw)} cm ")
            sb.append("0 0 ${n(bw)} ${n(bh)} re W n ")

            val fw = bw / (cr - cl) // size of the whole (uncropped) picture
            val fh = bh / (cb - ct)
            val x0 = -cl * fw
            val y0 = -(1f - cb) * fh

            // Affine on the unit square: X = a*u + c*v + e, Y = b*u + d*v + f.
            var a = 1f; var b = 0f; var c = 0f; var d = 1f; var e = 0f; var f = 0f
            fun op(p: Float, q: Float, r: Float, s: Float, t: Float, k: Float) {
                val na = p * a + q * b; val nc = p * c + q * d; val ne = p * e + q * f + r
                val nb = s * a + t * b; val nd = s * c + t * d; val nf = s * e + t * f + k
                a = na; b = nb; c = nc; d = nd; e = ne; f = nf
            }
            when (((rot1 % 360) + 360) % 360) {
                90 -> op(0f, 1f, 0f, -1f, 0f, 1f)
                180 -> op(-1f, 0f, 1f, 0f, -1f, 1f)
                270 -> op(0f, -1f, 1f, 1f, 0f, 0f)
            }
            if (flipH) op(-1f, 0f, 1f, 0f, 1f, 0f)
            if (flipV) op(1f, 0f, 0f, 0f, -1f, 1f)
            sb.append("${n(a * fw)} ${n(b * fh)} ${n(c * fw)} ${n(d * fh)} ${n(x0 + e * fw)} ${n(y0 + f * fh)} cm")
            return sb.toString()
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
