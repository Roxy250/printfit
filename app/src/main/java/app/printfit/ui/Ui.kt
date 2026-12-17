package app.printfit.ui

import android.graphics.Paint
import android.graphics.RectF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.KeyboardOptions
import app.printfit.layout.LayoutSettings
import app.printfit.layout.Layouter
import app.printfit.layout.Mode
import app.printfit.layout.PageSize
import app.printfit.pdf.Reencode
import kotlin.math.roundToInt
import androidx.compose.foundation.isSystemInDarkTheme

private val Dark = darkColorScheme(
    primary = Color.White, onPrimary = Color.Black,
    background = Color.Black, onBackground = Color.White,
    surface = Color(0xFF0E0E0E), onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1C), onSurfaceVariant = Color(0xFFBDBDBD),
    outline = Color(0xFF5A5A5A), secondaryContainer = Color(0xFF2A2A2A), onSecondaryContainer = Color.White,
)
private val Light = lightColorScheme(
    primary = Color.Black, onPrimary = Color.White,
    background = Color.White, onBackground = Color.Black,
    surface = Color(0xFFF7F7F7), onSurface = Color.Black,
    surfaceVariant = Color(0xFFE8E8E8), onSurfaceVariant = Color(0xFF444444),
    outline = Color(0xFF8A8A8A), secondaryContainer = Color(0xFFDADADA), onSecondaryContainer = Color.Black,
)

@Composable
fun PrintFitTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrintFitApp(vm: AppViewModel) {
    val s = vm.settings
    val items = vm.items
    val placements = remember(items, s) { Layouter.layout(items.map { it.dim }, s) }
    val pages = Layouter.pageCount(placements)
    var pageIdx by remember { mutableIntStateOf(0) }
    if (pageIdx >= pages) pageIdx = maxOf(0, pages - 1)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.addUris(it) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) vm.export(uri)
    }

    val dupIds = remember(items) {
        val seen = HashSet<String>()
        items.filter { it.hash.isNotEmpty() && !seen.add(it.hash) }.map { it.id }.toSet()
    }
    if (vm.pendingDups.isNotEmpty()) {
        val n = vm.pendingDups.size
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { vm.resolveDups(false) },
            title = { Text("Duplicate images") },
            text = { Text(if (n == 1) "1 image is identical to one already added." else "$n images are identical to ones already added.") },
            confirmButton = { TextButton(onClick = { vm.resolveDups(true) }) { Text("Add anyway") } },
            dismissButton = { TextButton(onClick = { vm.resolveDups(false) }) { Text("Skip") } },
        )
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("PrintFit", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Button(
                    enabled = items.isNotEmpty() && vm.progress == null,
                    onClick = { saver.launch("PrintFit.pdf") },
                    shape = RoundedCornerShape(10.dp),
                ) { Text("Export PDF") }
            }

            vm.progress?.let { (d, t) ->
                LinearProgressIndicator(progress = { if (t == 0) 0f else d / t.toFloat() }, modifier = Modifier.fillMaxWidth())
            }
            vm.message?.let { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { vm.message = null }) { Text("OK") }
                }
            }

            // ---- Preview
            if (items.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(s.pageW / s.pageH).clip(RoundedCornerShape(12.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                        .clickable { picker.launch(arrayOf("image/*")) },
                    contentAlignment = Alignment.Center,
                ) { Text("Tap to add images", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                Preview(vm, placements, pageIdx, s)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = pageIdx > 0, onClick = { pageIdx-- }) { Text("‹ Prev") }
                    Text(
                        "Page ${pageIdx + 1} / $pages  ·  ${items.size} images  ·  ${(Layouter.fill(placements, s) * 100).roundToInt()}% filled",
                        Modifier.weight(1f), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(enabled = pageIdx < pages - 1, onClick = { pageIdx++ }) { Text("Next ›") }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { picker.launch(arrayOf("image/*")) }, shape = RoundedCornerShape(10.dp)) { Text("+ Add images") }
                if (items.isNotEmpty()) OutlinedButton(onClick = { vm.clear() }, shape = RoundedCornerShape(10.dp)) { Text("Clear") }
            }

            if (items.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(items, key = { it.id }) { it ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                it.thumb.asImageBitmap(), null,
                                Modifier.size(72.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                                contentScale = ContentScale.Fit,
                            )
                            if (it.id in dupIds) Text("duplicate", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row {
                                TextButton(onClick = { vm.rotate(it.id) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp), modifier = Modifier.height(32.dp)) { Text("⟳") }
                                TextButton(onClick = { vm.remove(it.id) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp), modifier = Modifier.height(32.dp)) { Text("✕") }
                            }
                        }
                    }
                }
            }

            // ---- Paper
            Section("Paper")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in PageSize.presets) Chip(p.name, s.page.name == p.name) { vm.settings = s.copy(page = p) }
                Chip("Custom", s.page.name == "Custom") {
                    if (s.page.name != "Custom") vm.settings = s.copy(page = PageSize("Custom", s.page.wMm, s.page.hMm))
                }
            }
            if (s.page.name == "Custom") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MmField("Width mm", s.page.wMm, Modifier.weight(1f)) { vm.settings = s.copy(page = s.page.copy(wMm = it)) }
                    MmField("Height mm", s.page.hMm, Modifier.weight(1f)) { vm.settings = s.copy(page = s.page.copy(hMm = it)) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("Portrait", !s.landscape) { vm.settings = s.copy(landscape = false) }
                Chip("Landscape", s.landscape) { vm.settings = s.copy(landscape = true) }
                Chip("Borderless-safe", s.marginMm <= 2f && s.gapMm <= 1f) { vm.settings = s.copy(marginMm = 2f, gapMm = 1f) }
            }
            LabeledSlider("Margin", s.marginMm, 0f..30f, "mm") { vm.settings = s.copy(marginMm = it) }
            LabeledSlider("Gap", s.gapMm, 0f..20f, "mm") { vm.settings = s.copy(gapMm = it) }

            // ---- Layout
            Section("Layout")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("Tight pack", s.mode == Mode.SHELF) { vm.settings = s.copy(mode = Mode.SHELF) }
                Chip("Grid", s.mode == Mode.GRID) { vm.settings = s.copy(mode = Mode.GRID) }
            }
            if (s.mode == Mode.SHELF) {
                LabeledSlider("Image size (longest side)", s.shelfSizeMm, 20f..250f, "mm") { vm.settings = s.copy(shelfSizeMm = it) }
                ToggleRow("Reorder for tighter fit", s.reorder) { vm.settings = s.copy(reorder = it) }
            } else {
                LabeledSlider("Columns", s.cols.toFloat(), 1f..6f, "", steps = 4) { vm.settings = s.copy(cols = it.roundToInt()) }
                LabeledSlider("Rows", s.rows.toFloat(), 1f..8f, "", steps = 6) { vm.settings = s.copy(rows = it.roundToInt()) }
            }
            ToggleRow("Auto-rotate to fit", s.autoRotate) { vm.settings = s.copy(autoRotate = it) }

            // ---- Export quality
            Section("PDF quality")
            Text("Plain JPEGs are embedded untouched. Resolution cap applies only when an image exceeds it.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((label, dpi) in listOf("Original" to 0, "150 dpi" to 150, "300 dpi" to 300, "600 dpi" to 600))
                    Chip(label, vm.exportOpts.dpiCap == dpi) { vm.exportOpts = vm.exportOpts.copy(dpiCap = dpi) }
            }
            Text("When re-encoding is needed:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (r in Reencode.values()) Chip(r.label, vm.exportOpts.reencode == r) { vm.exportOpts = vm.exportOpts.copy(reencode = r) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Preview(vm: AppViewModel, placements: List<app.printfit.layout.Placement>, pageIdx: Int, s: LayoutSettings) {
    val cs = MaterialTheme.colorScheme
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }
    val items = vm.items
    Box(Modifier.fillMaxWidth().background(cs.surfaceVariant, RoundedCornerShape(12.dp)).padding(12.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(s.pageW / s.pageH).border(1.dp, cs.outline)) {
            val k = size.width / s.pageW
            drawRect(Color.White)
            drawIntoCanvas { cv ->
                val c = cv.nativeCanvas
                for (pl in placements) {
                    if (pl.page != pageIdx) continue
                    val it = items.getOrNull(pl.index) ?: continue
                    val rot = (it.totalRot + pl.packRot) % 360
                    c.save()
                    c.translate((pl.x + pl.w / 2) * k, (pl.y + pl.h / 2) * k)
                    c.rotate(rot.toFloat())
                    val dw = (if (rot % 180 == 0) pl.w else pl.h) * k
                    val dh = (if (rot % 180 == 0) pl.h else pl.w) * k
                    c.drawBitmap(it.thumb, null, RectF(-dw / 2, -dh / 2, dw / 2, dh / 2), paint)
                    c.restore()
                }
            }
        }
    }
}

@Composable
private fun Section(t: String) {
    Text(t, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

@Composable
private fun ToggleRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, onChange)
    }
}

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, unit: String, steps: Int = 0, onChange: (Float) -> Unit) {
    Column {
        Row {
            Text(label, Modifier.weight(1f), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                (if (steps > 0 || unit.isEmpty()) value.roundToInt().toString() else value.roundToInt().toString()) + if (unit.isEmpty()) "" else " $unit",
                fontSize = 13.sp,
            )
        }
        Slider(value, { onChange(if (steps > 0) it else Math.round(it).toFloat()) }, valueRange = range, steps = steps)
    }
}

@Composable
private fun MmField(label: String, value: Float, modifier: Modifier, onValid: (Float) -> Unit) {
    var text by remember { mutableStateOf(value.roundToInt().toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t
            t.toFloatOrNull()?.takeIf { it in 50f..2000f }?.let(onValid)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
