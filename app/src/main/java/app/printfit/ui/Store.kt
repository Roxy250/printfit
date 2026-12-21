package app.printfit.ui

import app.printfit.layout.LayoutSettings
import app.printfit.layout.Mode
import app.printfit.layout.PageNumber
import app.printfit.layout.PageSize
import app.printfit.pdf.ExportOptions
import app.printfit.pdf.Reencode
import org.json.JSONArray
import org.json.JSONObject

/** A named set of layout settings the user saved to reuse (e.g. "Passport photos"). */
data class Template(val name: String, val settings: LayoutSettings)

/** Saving settings and templates as small JSON strings in SharedPreferences. Never throws: bad data falls back to defaults. */
object Store {
    fun toJson(s: LayoutSettings): JSONObject = JSONObject().apply {
        put("pn", s.page.name); put("pw", s.page.wMm.toDouble()); put("ph", s.page.hMm.toDouble())
        put("land", s.landscape); put("margin", s.marginMm.toDouble()); put("gap", s.gapMm.toDouble())
        put("mode", s.mode.name); put("cols", s.cols); put("rows", s.rows)
        put("shelf", s.shelfSizeMm.toDouble()); put("rot", s.autoRotate); put("reorder", s.reorder)
        put("pnum", s.pageNumbers); put("marks", s.cutMarks)
        put("fw", s.fixedW.toDouble()); put("fh", s.fixedH.toDouble())
    }

    fun fromJson(o: JSONObject): LayoutSettings {
        val d = LayoutSettings()
        return LayoutSettings(
            page = PageSize(o.optString("pn", d.page.name), o.optDouble("pw", d.page.wMm.toDouble()).toFloat(), o.optDouble("ph", d.page.hMm.toDouble()).toFloat()),
            landscape = o.optBoolean("land", d.landscape),
            marginMm = o.optDouble("margin", d.marginMm.toDouble()).toFloat().coerceAtLeast(PageNumber.MIN_MARGIN_MM),
            gapMm = o.optDouble("gap", d.gapMm.toDouble()).toFloat().coerceAtLeast(0f),
            mode = runCatching { Mode.valueOf(o.optString("mode", d.mode.name)) }.getOrDefault(d.mode),
            cols = o.optInt("cols", d.cols).coerceIn(1, 6),
            rows = o.optInt("rows", d.rows).coerceIn(1, 8),
            shelfSizeMm = o.optDouble("shelf", d.shelfSizeMm.toDouble()).toFloat().coerceIn(20f, 250f),
            autoRotate = o.optBoolean("rot", d.autoRotate),
            reorder = o.optBoolean("reorder", d.reorder),
            pageNumbers = o.optBoolean("pnum", d.pageNumbers),
            cutMarks = o.optBoolean("marks", d.cutMarks),
            fixedW = o.optDouble("fw", d.fixedW.toDouble()).toFloat().coerceIn(10f, 400f),
            fixedH = o.optDouble("fh", d.fixedH.toDouble()).toFloat().coerceIn(10f, 400f),
        )
    }

    fun loadSettings(json: String?): LayoutSettings =
        if (json == null) LayoutSettings() else try { fromJson(JSONObject(json)) } catch (e: Exception) { LayoutSettings() }

    fun templatesToJson(list: List<Template>): String =
        JSONArray().apply { for (t in list) put(JSONObject().put("name", t.name).put("s", toJson(t.settings))) }.toString()

    fun loadTemplates(json: String?): List<Template> = try {
        if (json == null) emptyList() else {
            val a = JSONArray(json)
            (0 until a.length()).map { i -> a.getJSONObject(i).let { Template(it.getString("name"), fromJson(it.getJSONObject("s"))) } }
        }
    } catch (e: Exception) { emptyList() }

    fun loadExport(dpi: Int, re: String?): ExportOptions =
        ExportOptions(dpi.takeIf { it in listOf(0, 150, 300, 600) } ?: 0, runCatching { Reencode.valueOf(re ?: "") }.getOrDefault(Reencode.JPEG95))
}
