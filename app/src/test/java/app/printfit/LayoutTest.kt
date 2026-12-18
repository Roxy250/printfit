package app.printfit

import app.printfit.layout.Dim
import app.printfit.layout.LayoutSettings
import app.printfit.layout.Layouter
import app.printfit.layout.Mode
import app.printfit.pdf.Est
import app.printfit.pdf.ExportOptions
import app.printfit.pdf.JpegInfo
import app.printfit.pdf.SizeEstimate
import app.printfit.layout.Placement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    private val dims = List(10) { Dim(85.6f, 54f) } + List(4) { Dim(30f, 40f) }

    @Test fun shelfStaysInBoundsAndDoesNotOverlap() {
        val s = LayoutSettings(shelfSizeMm = 85.6f)
        val p = Layouter.layout(dims, s)
        assertEquals(dims.size, p.size)
        for (a in p) {
            assertTrue(a.x >= s.marginMm - 0.01f && a.x + a.w <= s.pageW - s.marginMm + 0.01f)
            assertTrue(a.y >= s.marginMm - 0.01f && a.y + a.h <= s.pageH - s.marginMm + 0.01f)
        }
        for (a in p) for (b in p) if (a.index < b.index && a.page == b.page) {
            val overlap = a.x < b.x + b.w - 0.01f && b.x < a.x + a.w - 0.01f &&
                a.y < b.y + b.h - 0.01f && b.y < a.y + a.h - 0.01f
            assertTrue("overlap $a $b", !overlap)
        }
    }

    @Test fun gridFillsSlotsPerPage() {
        val p = Layouter.layout(dims, LayoutSettings(mode = Mode.GRID, cols = 2, rows = 4))
        assertEquals(2, Layouter.pageCount(p))
    }

    @Test fun perImageSizeOverridesGlobal() {
        val p = Layouter.layout(listOf(Dim(100f, 50f, 40f)), LayoutSettings(shelfSizeMm = 120f, reorder = false))
        assertEquals(40f, p[0].w, 0.01f)
    }

    @Test fun resolveKeepsFixedOrientationWhenAutoIsOff() {
        val s = LayoutSettings(autoOrientation = false, landscape = true)
        assertEquals(true, Layouter.resolve(dims, s).landscape)
    }

    @Test fun resolvePicksFewerPages() {
        // Wide strips at full page width: landscape pages hold more of them per page than portrait.
        val wide = List(6) { Dim(280f, 40f) }
        val s = LayoutSettings(shelfSizeMm = 280f, marginMm = 5f, gapMm = 2f, autoOrientation = true)
        val r = Layouter.resolve(wide, s)
        val pages = Layouter.pageCount(Layouter.layout(wide, r))
        assertTrue(pages <= Layouter.pageCount(Layouter.layout(wide, s.copy(landscape = false))))
    }

    @Test fun sizeIsExactForUntouchedJpegAndEstimatedOtherwise() {
        val pl = listOf(Placement(0, 0, 10f, 10f, 100f, 75f, 0))
        val jpeg = Est(2000, 1500, 0, 0f, 0f, 1f, 1f, true, 1_000_000L)
        val png = Est(2000, 1500, 0, 0f, 0f, 1f, 1f, false, 5_000_000L)
        val a = SizeEstimate.estimate(listOf(jpeg), pl, ExportOptions())
        assertTrue(a.exact && a.bytes >= 1_000_000L)
        assertTrue(!SizeEstimate.estimate(listOf(png), pl, ExportOptions()).exact)
        // A DPI cap below the image's effective dpi forces a re-encode, so the JPEG is no longer exact.
        assertTrue(!SizeEstimate.estimate(listOf(jpeg), pl, ExportOptions(dpiCap = 150)).exact)
    }

    @Test fun portraitIsTheDefault() {
        val d = LayoutSettings()
        assertEquals(false, d.landscape)
        assertEquals(false, d.autoOrientation)
        assertEquals(false, Layouter.resolve(dims, d).landscape)
    }

    @Test fun defaultMarginIsFiveMm() {
        assertEquals(5f, LayoutSettings().marginMm, 0.001f)
    }

    @Test fun rejectsNonJpeg() { assertNull(JpegInfo.parse(byteArrayOf(1, 2, 3, 4, 5))) }
}
