package app.printfit.layout

import kotlin.math.max
import kotlin.math.min

/** Pure Kotlin (no Android deps) so it can be unit tested on the JVM. All lengths in mm. */

data class PageSize(val name: String, val wMm: Float, val hMm: Float) {
    companion object {
        val presets = listOf(
            PageSize("A4", 210f, 297f),
            PageSize("A3", 297f, 420f),
            PageSize("A5", 148f, 210f),
            PageSize("B4", 250f, 353f),
            PageSize("B5", 176f, 250f),
            PageSize("Letter", 215.9f, 279.4f),
            PageSize("Legal", 215.9f, 355.6f),
            PageSize("Indian Legal", 216f, 343f),
            PageSize("Foolscap", 203.2f, 330.2f),
        )
    }
}

enum class Mode { GRID, SHELF, FIXED }

/** Where the tiny page number goes (shared by the app preview and the PDF). */
object PageNumber {
    const val SIZE_PT = 6f
    const val BASELINE_FROM_BOTTOM_MM = 3.5f
    const val MIN_MARGIN_MM = 5f
}

data class LayoutSettings(
    val page: PageSize = PageSize.presets[0],
    val landscape: Boolean = false,
    val marginMm: Float = PageNumber.MIN_MARGIN_MM,
    val gapMm: Float = 3f,
    val mode: Mode = Mode.SHELF,
    val cols: Int = 2,
    val rows: Int = 3,
    /** SHELF mode: longest side of every image in mm. */
    val shelfSizeMm: Float = 80f,
    val autoRotate: Boolean = true,
    val reorder: Boolean = true,
    /** Portrait is the default. true = lay out both orientations and keep the one with fewer pages (not exposed in the UI). */
    val autoOrientation: Boolean = false,
    val pageNumbers: Boolean = true,
    /** Small crop marks outside every image corner, to cut along. */
    val cutMarks: Boolean = false,
    /** FIXED mode: every image is centre-cropped to this exact size (mm), e.g. passport 35 x 45. */
    val fixedW: Float = 35f,
    val fixedH: Float = 45f,
) {
    /** The gap actually used: corner marks need at least [CutMarks.MIN_GAP_MM] between images. */
    val effGap: Float get() = if (cutMarks) max(gapMm, CutMarks.MIN_GAP_MM) else gapMm

    /** Tiny page numbers need a bottom margin to sit in; skipped for near-zero margins. */
    val showPageNumbers: Boolean get() = pageNumbers && marginMm >= PageNumber.MIN_MARGIN_MM

    val pageW: Float get() = if (landscape) page.hMm else page.wMm
    val pageH: Float get() = if (landscape) page.wMm else page.hMm
}

/** Crop-mark geometry shared by the app preview and the PDF. Two short lines per corner, never touching the image. */
object CutMarks {
    const val OFFSET_MM = 0.6f
    const val LEN_MM = 2f
    const val MIN_GAP_MM = 3f

    /** 8 segments (x1, y1, x2, y2) in mm, origin top-left, for one placement. */
    fun segments(p: Placement): List<FloatArray> {
        val out = ArrayList<FloatArray>(8)
        for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) {
            val cx = if (sx < 0) p.x else p.x + p.w
            val cy = if (sy < 0) p.y else p.y + p.h
            out.add(floatArrayOf(cx + sx * OFFSET_MM, cy, cx + sx * (OFFSET_MM + LEN_MM), cy))
            out.add(floatArrayOf(cx, cy + sy * OFFSET_MM, cx, cy + sy * (OFFSET_MM + LEN_MM)))
        }
        return out
    }
}

/** An item as the layout sees it: displayed size (after user/EXIF rotation), only the aspect matters. */
data class Dim(val w: Float, val h: Float, val sizeMm: Float? = null)

/** Position on a page, mm, origin top-left. packRot = 0 or 90 (extra clockwise rotation added by the packer). */
data class Placement(
    val index: Int,
    val page: Int,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val packRot: Int,
)

object Layouter {
    private const val EPS = 0.01f

    fun layout(dims: List<Dim>, s: LayoutSettings): List<Placement> {
        if (dims.isEmpty()) return emptyList()
        val uw = max(1f, s.pageW - 2 * s.marginMm)
        val uh = max(1f, s.pageH - 2 * s.marginMm)
        return when (s.mode) {
            Mode.GRID -> grid(dims, s, uw, uh)
            Mode.SHELF -> shelf(dims, s, uw, uh)
            Mode.FIXED -> fixed(dims, s, uw, uh)
        }
    }

    /** Every image gets a cell of exactly fixedW x fixedH mm (shrunk only if it cannot fit the page); the block is centred. */
    private fun fixed(dims: List<Dim>, s: LayoutSettings, uw: Float, uh: Float): List<Placement> {
        val gap = s.effGap
        val k = min(1f, min(uw / max(1f, s.fixedW), uh / max(1f, s.fixedH)))
        val cw = s.fixedW * k
        val ch = s.fixedH * k
        val cols = max(1, ((uw + gap + EPS) / (cw + gap)).toInt())
        val rows = max(1, ((uh + gap + EPS) / (ch + gap)).toInt())
        val perPage = cols * rows
        val x0 = s.marginMm + (uw - (cols * cw + (cols - 1) * gap)) / 2f
        val y0 = s.marginMm + (uh - (rows * ch + (rows - 1) * gap)) / 2f
        return dims.indices.map { i ->
            val slot = i % perPage
            Placement(i, i / perPage, x0 + (slot % cols) * (cw + gap), y0 + (slot / cols) * (ch + gap), cw, ch, 0)
        }
    }

    private fun grid(dims: List<Dim>, s: LayoutSettings, uw: Float, uh: Float): List<Placement> {
        val cols = max(1, s.cols)
        val rows = max(1, s.rows)
        val cw = (uw - s.effGap * (cols - 1)) / cols
        val ch = (uh - s.effGap * (rows - 1)) / rows
        val perPage = cols * rows
        return dims.mapIndexed { i, d ->
            val page = i / perPage
            val slot = i % perPage
            val c = slot % cols
            val r = slot / cols
            var rot = 0
            var w = d.w
            var h = d.h
            if (s.autoRotate) {
                val a = min(cw / d.w, ch / d.h)
                val b = min(cw / d.h, ch / d.w)
                if (b > a * 1.001f) { rot = 90; w = d.h; h = d.w }
            }
            val sc = min(cw / w, ch / h)
            val pw = w * sc
            val ph = h * sc
            val cellX = s.marginMm + c * (cw + s.effGap)
            val cellY = s.marginMm + r * (ch + s.effGap)
            Placement(i, page, cellX + (cw - pw) / 2, cellY + (ch - ph) / 2, pw, ph, rot)
        }
    }

    private class Shelf(val page: Int, val y: Float, val h: Float) { var used = 0f }
    private class Sized(val index: Int, val w: Float, val h: Float, val rot: Int)

    /** First-fit-decreasing-height shelf packing across as few pages as possible. */
    private fun shelf(dims: List<Dim>, s: LayoutSettings, uw: Float, uh: Float): List<Placement> {
        val sized = dims.mapIndexed { i, d ->
            var w = d.w
            var h = d.h
            var rot = 0
            if (s.autoRotate && h > w) { w = d.h; h = d.w; rot = 90 }
            val sc0 = (d.sizeMm ?: s.shelfSizeMm) / max(w, h)
            w *= sc0; h *= sc0
            val clamp = min(1f, min(uw / w, uh / h))
            Sized(i, w * clamp, h * clamp, rot)
        }
        val order = if (s.reorder) sized.sortedByDescending { it.h } else sized

        val shelves = ArrayList<Shelf>()
        val pageY = ArrayList<Float>() // next free y (relative to margin) per page; 0 = empty
        val out = arrayOfNulls<Placement>(dims.size)

        for (it in order) {
            var shelf: Shelf? = null
            for (sh in shelves) {
                val need = (if (sh.used > 0f) s.effGap else 0f) + it.w
                if (it.h <= sh.h + EPS && sh.used + need <= uw + EPS) { shelf = sh; break }
            }
            if (shelf == null) {
                var page = -1
                for (p in pageY.indices) {
                    val y = pageY[p] + (if (pageY[p] > 0f) s.effGap else 0f)
                    if (y + it.h <= uh + EPS) { page = p; break }
                }
                if (page == -1) { pageY.add(0f); page = pageY.lastIndex }
                val y = pageY[page] + (if (pageY[page] > 0f) s.effGap else 0f)
                shelf = Shelf(page, y, it.h)
                pageY[page] = y + it.h
                shelves.add(shelf)
            }
            val x = shelf.used + (if (shelf.used > 0f) s.effGap else 0f)
            shelf.used = x + it.w
            out[it.index] = Placement(it.index, shelf.page, s.marginMm + x, s.marginMm + shelf.y, it.w, it.h, it.rot)
        }
        return out.map { it!! }
    }

    /**
     * Resolves automatic orientation: lays the images out on a portrait and a landscape page and keeps
     * the one with fewer pages (ties: higher fill, then portrait). Returns settings with a fixed orientation.
     */
    fun resolve(dims: List<Dim>, s: LayoutSettings): LayoutSettings {
        if (!s.autoOrientation || dims.isEmpty()) return s
        val portrait = s.copy(landscape = false)
        val landscape = s.copy(landscape = true)
        val pp = layout(dims, portrait)
        val pl = layout(dims, landscape)
        val pc = pageCount(pp)
        val lc = pageCount(pl)
        return when {
            lc < pc -> landscape
            lc > pc -> portrait
            fill(pl, landscape) > fill(pp, portrait) + 0.001f -> landscape
            else -> portrait
        }
    }

    fun pageCount(p: List<Placement>): Int = if (p.isEmpty()) 0 else p.maxOf { it.page } + 1

    /** Fraction of usable area covered by images, 0..1 (for a "paper used" readout). */
    fun fill(p: List<Placement>, s: LayoutSettings): Float {
        val pages = pageCount(p)
        if (pages == 0) return 0f
        val area = p.sumOf { (it.w * it.h).toDouble() }
        return (area / (pages * (s.pageW - 2 * s.marginMm) * (s.pageH - 2 * s.marginMm))).toFloat()
    }
}
