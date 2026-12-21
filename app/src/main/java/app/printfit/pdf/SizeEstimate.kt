package app.printfit.pdf

import app.printfit.layout.Layouter
import app.printfit.layout.Placement
import java.util.Locale
import kotlin.math.max

/** What the size estimate needs to know about one image. */
class Est(
    val rawW: Int, val rawH: Int, val totalRot: Int,
    val cl: Float, val ct: Float, val cr: Float, val cb: Float,
    val jpeg: Boolean, val bytes: Long,
    /** Identifies the picture; copies of it are counted once. 0 = unknown, always counted. */
    val key: Long = 0L,
)

/**
 * Estimated PDF size. Untouched JPEGs are embedded byte-for-byte, so their share is exact;
 * anything that must be re-encoded (PNG, WebP, DPI cap) is estimated from its pixel count.
 */
object SizeEstimate {
    class Result(val bytes: Long, val exact: Boolean)

    fun estimate(items: List<Est>, placements: List<Placement>, o: ExportOptions): Result {
        var total = 2_000L * max(1, Layouter.pageCount(placements)) + 1_000L
        var exact = true
        val seen = HashSet<Pair<Long, Boolean>>()
        for (pl in placements) {
            val e = items.getOrNull(pl.index) ?: continue
            val dpi = Exporter.effectiveDpi(e.rawW, e.totalRot, e.cl, e.ct, e.cr, e.cb, pl)
            val down = o.dpiCap > 0 && dpi > o.dpiCap * 1.05f
            if (e.key != 0L && !seen.add(e.key to down)) continue
            if (e.jpeg && !down) {
                total += e.bytes
            } else {
                exact = false
                val scale = if (o.dpiCap > 0 && dpi > o.dpiCap) o.dpiCap / dpi else 1f
                val px = e.rawW.toDouble() * e.rawH * scale * scale
                val bytesPerPx = when (o.reencode) { Reencode.JPEG95 -> 0.6; Reencode.JPEG80 -> 0.3; Reencode.LOSSLESS -> 1.8 }
                total += (px * bytesPerPx).toLong()
            }
        }
        return Result(total, exact)
    }

    fun format(bytes: Long): String = when {
        bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
        else -> String.format(Locale.US, "%d KB", max(1L, bytes / 1000))
    }

    fun format(r: Result): String = (if (r.exact) "" else "≈") + format(r.bytes)
}
