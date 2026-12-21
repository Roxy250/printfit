package app.printfit

import app.printfit.layout.CutMarks
import app.printfit.layout.Dim
import app.printfit.layout.FileNames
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
import java.time.LocalDateTime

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

    @Test fun fixedSizeGivesEveryImageTheExactCell() {
        val s = LayoutSettings(mode = Mode.FIXED, fixedW = 35f, fixedH = 45f, gapMm = 3f)
        val p = Layouter.layout(List(20) { Dim(10f, 10f) }, s)
        assertTrue(p.all { Math.abs(it.w - 35f) < 0.001f && Math.abs(it.h - 45f) < 0.001f })
        // A4 with 5 mm margins and a 3 mm gap fits 5 x 6 cells of 35 x 45 mm.
        assertEquals(1, Layouter.pageCount(p.take(30)))
        assertEquals(2, Layouter.pageCount(Layouter.layout(List(31) { Dim(10f, 10f) }, s)))
        for (a in p) assertTrue(a.x >= s.marginMm - 0.01f && a.x + a.w <= s.pageW - s.marginMm + 0.01f)
    }

    @Test fun cutMarksForceAtLeastThreeMmGap() {
        val s = LayoutSettings(gapMm = 1f, cutMarks = true)
        assertEquals(3f, s.effGap, 0.001f)
        assertEquals(1f, LayoutSettings(gapMm = 1f).effGap, 0.001f)
        val seg = CutMarks.segments(Placement(0, 0, 10f, 10f, 20f, 30f, 0))
        assertEquals(8, seg.size)
        // The top-left horizontal mark starts left of the image corner and never touches the image.
        assertTrue(seg.any { it[0] < 10f && it[2] < 10f && it[1] == 10f })
    }

    @Test fun fileNameTemplate() {
        val t = LocalDateTime.of(2026, 12, 20, 23, 10, 45)
        assertEquals("PrintFit_2026-12-20_231045.pdf", FileNames.build(FileNames.DEFAULT, t, 6, 1, "A4"))
        assertEquals("Photos 6 on A4 x1.pdf", FileNames.build("Photos {n} on {paper} x{pages}", t, 6, 1, "A4"))
        assertEquals("a_b.pdf", FileNames.build("a/b.pdf", t, 1, 1, "A4"))
        assertEquals("PrintFit_2026-12-20_231045.pdf", FileNames.build("   ", t, 1, 1, "A4"))
    }

    @Test fun copiesOfOnePictureAreCountedOnce() {
        val e = Est(1000, 1000, 0, 0f, 0f, 1f, 1f, true, 500_000L, key = 7L)
        val placements = List(4) { Placement(it, 0, 10f, 10f, 40f, 40f, 0) }
        val r = SizeEstimate.estimate(List(4) { e }, placements, ExportOptions())
        assertTrue(r.bytes < 600_000L)
    }
}
