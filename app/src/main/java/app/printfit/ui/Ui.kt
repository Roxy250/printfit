package app.printfit.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import app.printfit.layout.CutMarks
import app.printfit.layout.FileNames
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import app.printfit.layout.LayoutSettings
import app.printfit.layout.Layouter
import app.printfit.layout.Mode
import app.printfit.layout.PageNumber
import app.printfit.layout.PageSize
import app.printfit.layout.Placement
import app.printfit.pdf.Reencode
import app.printfit.pdf.SizeEstimate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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

private fun shareIntent(uri: Uri): Intent =
    Intent.createChooser(
        Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },
        "Share PDF",
    )

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrintFitApp(vm: AppViewModel) {
    val ctx: Context = LocalContext.current
    val s = vm.settings
    val items = vm.items
    // One entry per printed copy (and centre-cropped in Fixed size mode): what the layout, preview and PDF all use.
    val shown = remember(items, s) { expandItems(items, s) }
    val dims = remember(shown) { shown.map { it.dim } }
    val rs = remember(dims, s) { Layouter.resolve(dims, s) }
    val placements = remember(dims, rs) { Layouter.layout(dims, rs) }
    val pages = Layouter.pageCount(placements)
    var pageIdx by remember { mutableIntStateOf(0) }
    if (pageIdx >= pages) pageIdx = maxOf(0, pages - 1)
    var editingId by remember { mutableStateOf<Long?>(null) }
    var pendingShare by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var showTemplates by remember { mutableStateOf(false) }
    var dragId by remember { mutableStateOf<Long?>(null) }
    val haptic = LocalHapticFeedback.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.addUris(it) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.save(pendingShare) else vm.message = "Storage permission is needed to save into Documents/PrintFit"
    }
    fun trySave(share: Boolean) {
        val needsPermission = Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingShare = share
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else vm.save(share)
    }

    // Open the share sheet once after "Save & share".
    val saved = vm.saved
    LaunchedEffect(saved) {
        if (saved != null && saved.autoShare) {
            ctx.startActivity(shareIntent(saved.uri))
            vm.shareConsumed()
        }
    }

    // Open Android's print dialog once the PDF for printing is ready.
    val job = vm.printJob
    LaunchedEffect(job) {
        if (job != null) {
            try { startPrint(ctx, job.file, job.name) } catch (e: Exception) { vm.message = "Cannot open printing: ${e.message}" }
            vm.printConsumed()
        }
    }

    // Portrait is the default. After a batch of images is added, offer landscape if it needs fewer pages.
    var suggest by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var lastCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(items.size, vm.importing) {
        if (items.isEmpty()) {
            lastCount = 0
        } else if (!vm.importing && items.size > lastCount) {
            lastCount = items.size
            if (vm.askLandscape && !s.landscape) {
                val p = Layouter.pageCount(Layouter.layout(dims, s.copy(landscape = false)))
                val l = Layouter.pageCount(Layouter.layout(dims, s.copy(landscape = true)))
                if (l < p) suggest = p to l
            }
        }
    }
    suggest?.let { (p, l) ->
        AlertDialog(
            onDismissRequest = { suggest = null },
            title = { Text("Switch to landscape?") },
            text = {
                Column {
                    Text("Landscape needs $l page${if (l > 1) "s" else ""} instead of $p.")
                    TextButton(onClick = { vm.changeAskLandscape(false); suggest = null }) { Text("Don't ask again") }
                }
            },
            confirmButton = { TextButton(onClick = { vm.settings = s.copy(landscape = true, autoOrientation = false); suggest = null }) { Text("Landscape") } },
            dismissButton = { TextButton(onClick = { suggest = null }) { Text("Keep portrait") } },
        )
    }

    val dupIds = remember(items) {
        val seen = HashSet<String>()
        items.filter { it.hash.isNotEmpty() && !seen.add(it.hash) }.map { it.id }.toSet()
    }
    if (vm.pendingDups.isNotEmpty()) {
        val n = vm.pendingDups.size
        AlertDialog(
            onDismissRequest = { vm.resolveDups(false) },
            title = { Text("Duplicate images") },
            text = { Text(if (n == 1) "1 image is identical to one already added." else "$n images are identical to ones already added.") },
            confirmButton = { TextButton(onClick = { vm.resolveDups(true) }) { Text("Add anyway") } },
            dismissButton = { TextButton(onClick = { vm.resolveDups(false) }) { Text("Skip") } },
        )
    }

    val editing = items.firstOrNull { it.id == editingId }
    if (editingId != null && editing == null) editingId = null
    if (editing != null) ItemEditor(vm, editing, s.mode == Mode.SHELF) { editingId = null }
    if (showSettings) SettingsSheet(vm) { showSettings = false }
    if (showTemplates) TemplatesSheet(vm) { showTemplates = false }

    val subtle = MaterialTheme.colorScheme.onSurfaceVariant
    val version = remember {
        @Suppress("DEPRECATION")
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
    }
    val est = remember(shown, placements, vm.exportOpts) {
        SizeEstimate.estimate(shown.map { it.toEst() }, placements, vm.exportOpts)
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
      Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
        // Title row: shows the status message (saved / error) in place of the title while there is one.
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            val m = vm.message
            if (m == null) {
                Text("PrintFit", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            } else {
                Text(m, Modifier.weight(1f), fontSize = 12.sp, color = subtle, maxLines = 2)
                if (vm.saved != null && m.startsWith("Saved")) {
                    TextButton(onClick = { ctx.startActivity(shareIntent(vm.saved!!.uri)) }) { Text("Share") }
                }
                TextButton(onClick = { vm.message = null }) { Text("OK") }
            }
        }
        vm.progress?.let { (d, t) ->
            LinearProgressIndicator(progress = { if (t == 0) 0f else d / t.toFloat() }, modifier = Modifier.fillMaxWidth().height(3.dp))
        }

        // Everything below the pinned title scrolls together, as in v0.2.2: big preview first, tabs right under it.
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
        // ---- Preview + slim page counter
        Preview(vm, shown, placements, pageIdx, pages, rs, empty = items.isEmpty()) { picker.launch(arrayOf("image/*")) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "‹", Modifier.clickable(enabled = pageIdx > 0) { pageIdx-- }.padding(horizontal = 8.dp, vertical = 2.dp),
                fontSize = 18.sp, color = if (pageIdx > 0) MaterialTheme.colorScheme.onBackground else subtle.copy(alpha = 0.3f),
            )
            val info = if (items.isEmpty()) "No images yet · ${rs.page.name} · v$version"
            else "Page ${pageIdx + 1}/$pages · ${shown.size} images · ${(Layouter.fill(placements, rs) * 100).roundToInt()}% filled · " +
                "${SizeEstimate.format(est)} · ${rs.page.name} · v$version"
            // One line on any phone: the text shrinks a little (never below 8.5 sp) instead of wrapping.
            BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val size = (maxWidth.value / (info.length * 0.52f)).coerceIn(8.5f, 11f)
                Text(info, fontSize = size.sp, color = subtle, maxLines = 1, softWrap = false, textAlign = TextAlign.Center)
            }
            Text(
                "›", Modifier.clickable(enabled = pageIdx < pages - 1) { pageIdx++ }.padding(horizontal = 8.dp, vertical = 2.dp),
                fontSize = 18.sp, color = if (pageIdx < pages - 1) MaterialTheme.colorScheme.onBackground else subtle.copy(alpha = 0.3f),
            )
        }

        TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
            for ((i, name) in listOf("Images", "Layout", "Save").withIndex())
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(name) })
        }

        // Tab content
        Column(
            Modifier.padding(top = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (tab) {
                0 -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { picker.launch(arrayOf("image/*")) }, shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) { Text("+ Add images") }
                        OutlinedButton(
                            onClick = { showTemplates = true }, shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) { Text("Templates") }
                        OutlinedButton(
                            onClick = { showSettings = true }, shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) { Text("Settings") }
                    }
                    if (items.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Tap an image to edit it · press and hold, then drag to reorder", Modifier.weight(1f), fontSize = 12.sp, color = subtle)
                            TextButton(
                                onClick = { vm.clear() }, modifier = Modifier.height(32.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            ) { Text("Clear all", fontSize = 13.sp) }
                        }
                        if (items.size > 1 && s.mode == Mode.SHELF && s.reorder)
                            Text("Tight pack reorders images to save paper. Turn that off in Settings to keep your order.", fontSize = 11.sp, color = subtle)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(items, key = { it.id }) { item ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    val stepPx = with(LocalDensity.current) { 80.dp.toPx() } // thumbnail 72 dp + 8 dp gap
                                    Image(
                                        vm.display(item).asImageBitmap(), null,
                                        Modifier.size(72.dp).alpha(if (dragId == item.id) 0.55f else 1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .clickable { editingId = item.id }
                                            .pointerInput(item.id) {
                                                var acc = 0f
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = { acc = 0f; dragId = item.id; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                                    onDragEnd = { dragId = null },
                                                    onDragCancel = { dragId = null },
                                                    onDrag = { change, d ->
                                                        change.consume()
                                                        acc += d.x
                                                        while (acc > stepPx) { vm.moveBy(item.id, 1); acc -= stepPx }
                                                        while (acc < -stepPx) { vm.moveBy(item.id, -1); acc += stepPx }
                                                    },
                                                )
                                            },
                                        contentScale = ContentScale.Fit,
                                    )
                                    val tag = buildList {
                                        if (item.id in dupIds) add("duplicate")
                                        if (!item.crop.isFull) add("cropped")
                                        if (item.copies > 1) add("×${item.copies}")
                                    }.joinToString(" · ")
                                    if (tag.isNotEmpty()) Text(tag, fontSize = 10.sp, color = subtle)
                                }
                            }
                        }
                    }
                }

                1 -> {
                    // Two toggle buttons; each shows the current choice and a tap switches to the other one.
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                vm.settings = s.copy(mode = when (s.mode) { Mode.SHELF -> Mode.GRID; Mode.GRID -> Mode.FIXED; Mode.FIXED -> Mode.SHELF })
                            },
                            shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 16.dp),
                        ) { Text(when (s.mode) { Mode.SHELF -> "Tight pack ⇄"; Mode.GRID -> "Grid ⇄"; Mode.FIXED -> "Fixed size ⇄" }) }
                        OutlinedButton(
                            onClick = { vm.settings = s.copy(landscape = !s.landscape, autoOrientation = false) },
                            shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 16.dp),
                        ) { Text(if (s.landscape) "Landscape ⇄" else "Portrait ⇄") }
                    }
                    val minGap = if (s.cutMarks) CutMarks.MIN_GAP_MM else 0f
                    if (s.mode == Mode.FIXED) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for ((label, wh) in FIXED_PRESETS)
                                Chip(label, abs(s.fixedW - wh.first) < 0.05f && abs(s.fixedH - wh.second) < 0.05f) {
                                    vm.settings = s.copy(fixedW = wh.first, fixedH = wh.second)
                                }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CStep("Width", s.fixedW, 10f, 400f, vm.stepMm, " mm", Modifier.weight(1f)) { vm.settings = s.copy(fixedW = it) }
                            CStep("Height", s.fixedH, 10f, 400f, vm.stepMm, " mm", Modifier.weight(1f)) { vm.settings = s.copy(fixedH = it) }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (s.mode == Mode.SHELF) {
                                CStep("Image size", s.shelfSizeMm, 20f, 250f, vm.stepMm, " mm", Modifier.weight(1f)) { vm.settings = s.copy(shelfSizeMm = it) }
                                CStep("Gap", s.gapMm.coerceAtLeast(minGap), minGap, 20f, vm.stepMm, " mm", Modifier.weight(1f)) { vm.settings = s.copy(gapMm = it) }
                            } else {
                                CStep("Columns", s.cols.toFloat(), 1f, 6f, 1f, "", Modifier.weight(1f)) { vm.settings = s.copy(cols = it.roundToInt()) }
                                CStep("Rows", s.rows.toFloat(), 1f, 8f, 1f, "", Modifier.weight(1f)) { vm.settings = s.copy(rows = it.roundToInt()) }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CStep("Margin", s.marginMm, PageNumber.MIN_MARGIN_MM, 30f, vm.stepMm, " mm", Modifier.weight(1f)) { vm.settings = s.copy(marginMm = it) }
                        if (s.mode != Mode.SHELF) CStep("Gap", s.gapMm.coerceAtLeast(minGap), minGap, 20f, vm.stepMm, " mm", Modifier.weight(1f)) { vm.settings = s.copy(gapMm = it) }
                        else Spacer(Modifier.weight(1f))
                    }
                    ToggleRow("Corner cut marks", s.cutMarks) {
                        vm.settings = s.copy(cutMarks = it, gapMm = if (it) s.gapMm.coerceAtLeast(CutMarks.MIN_GAP_MM) else s.gapMm)
                    }
                    if (s.mode == Mode.FIXED)
                        Text("Each image is centre-cropped to the exact size. Crop an image first to choose which part is kept.", fontSize = 12.sp, color = subtle)
                }

                else -> {
                    Text("PDFs are saved in Documents/PrintFit on your phone.", fontSize = 12.sp, color = subtle)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = items.isNotEmpty() && vm.progress == null,
                            onClick = { trySave(false) }, shape = RoundedCornerShape(10.dp),
                        ) { Text("Save PDF") }
                        OutlinedButton(
                            enabled = items.isNotEmpty() && vm.progress == null,
                            onClick = { trySave(true) }, shape = RoundedCornerShape(10.dp),
                        ) { Text("Save & share") }
                        OutlinedButton(
                            enabled = items.isNotEmpty() && vm.progress == null,
                            onClick = { vm.print() }, shape = RoundedCornerShape(10.dp),
                        ) { Text("Print") }
                    }
                    if (items.isNotEmpty()) Text("In the print dialog choose Actual size / 100% so the size stays exact.", fontSize = 12.sp, color = subtle)
                }
            }
        }
        } // end of scrolling column
      }
    }
}

// ------------------------------------------------------------------ bottom sheets

/** Common print-shop sizes for Fixed size mode: label to (width, height) in mm. */
private val FIXED_PRESETS = listOf(
    "Passport 35×45" to (35f to 45f),
    "2×2 in" to (51f to 51f),
    "Stamp 20×25" to (20f to 25f),
    "ID card" to (85.6f to 54f),
    "9×13" to (90f to 130f),
    "10×15" to (100f to 150f),
    "13×18" to (130f to 180f),
)

private fun describe(s: LayoutSettings): String {
    val mode = when (s.mode) { Mode.SHELF -> "Tight pack"; Mode.GRID -> "Grid ${s.cols}×${s.rows}"; Mode.FIXED -> "${fmt(s.fixedW)}×${fmt(s.fixedH)} mm" }
    return "${s.page.name} ${if (s.landscape) "landscape" else "portrait"} · $mode · margin ${fmt(s.marginMm)} · gap ${fmt(s.gapMm)}" +
        if (s.cutMarks) " · marks" else ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TemplatesSheet(vm: AppViewModel, onClose: () -> Unit) {
    val subtle = MaterialTheme.colorScheme.onSurfaceVariant
    var name by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Templates", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text("Save the current paper, mode, size, margin, gap and marks, and bring them back in one tap.", fontSize = 12.sp, color = subtle)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text("Template name") }, modifier = Modifier.weight(1f),
                )
                Button(
                    enabled = name.isNotBlank(), shape = RoundedCornerShape(10.dp),
                    onClick = { vm.saveTemplate(name); name = "" },
                ) { Text("Save") }
            }
            Text(describe(vm.settings), fontSize = 12.sp, color = subtle)
            if (vm.templates.isEmpty()) {
                Text("No templates yet.", fontSize = 13.sp, color = subtle, modifier = Modifier.padding(top = 8.dp))
            }
            for (t in vm.templates) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { vm.applyTemplate(t); onClose() }.padding(vertical = 6.dp)) {
                        Text(t.name, fontSize = 15.sp)
                        Text(describe(t.settings), fontSize = 12.sp, color = subtle)
                    }
                    TextButton(onClick = { vm.deleteTemplate(t.name) }) { Text("Delete") }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(vm: AppViewModel, onClose: () -> Unit) {
    val s = vm.settings
    val subtle = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Settings", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)

            Text("Paper size", fontSize = 13.sp, color = subtle)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in PageSize.presets) Chip(p.name, s.page.name == p.name) { vm.settings = s.copy(page = p) }
                Chip("Custom", s.page.name == "Custom") {
                    if (s.page.name != "Custom") vm.settings = s.copy(page = PageSize("Custom", s.page.wMm, s.page.hMm))
                }
            }
            if (s.page.name == "Custom") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumField("Width mm", s.page.wMm, 50f, 2000f, Modifier.weight(1f)) { vm.settings = s.copy(page = s.page.copy(wMm = it)) }
                    NumField("Height mm", s.page.hMm, 50f, 2000f, Modifier.weight(1f)) { vm.settings = s.copy(page = s.page.copy(hMm = it)) }
                }
            } else {
                Text("${fmt(s.page.wMm)} × ${fmt(s.page.hMm)} mm", fontSize = 12.sp, color = subtle)
            }

            Text("Step size of the − / + buttons (hold to repeat)", fontSize = 13.sp, color = subtle, modifier = Modifier.padding(top = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (v in listOf(1f, 2f, 5f)) Chip("${v.roundToInt()} mm", vm.stepMm == v) { vm.changeStepMm(v) }
            }

            Text("File name of saved PDFs", fontSize = 13.sp, color = subtle, modifier = Modifier.padding(top = 6.dp))
            var tpl by remember { mutableStateOf(vm.fileTemplate) }
            OutlinedTextField(
                value = tpl, onValueChange = { tpl = it; vm.changeFileTemplate(it) }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Use {date} {time} {n} (images) {pages} {paper}", fontSize = 11.sp) },
            )
            Text(
                "Example: " + FileNames.build(tpl, java.time.LocalDateTime.now(), 6, 1, s.page.name),
                fontSize = 12.sp, color = subtle,
            )

            ToggleRow("Auto-rotate images to fit", s.autoRotate) { vm.settings = s.copy(autoRotate = it) }
            ToggleRow("Reorder for tighter fit (Tight pack only)", s.reorder) { vm.settings = s.copy(reorder = it) }
            ToggleRow("Tiny page numbers on the PDF", s.pageNumbers) { vm.settings = s.copy(pageNumbers = it) }
            ToggleRow("Suggest landscape when it saves pages", vm.askLandscape) { vm.changeAskLandscape(it) }

            Text("PDF resolution cap (plain JPEGs stay untouched)", fontSize = 13.sp, color = subtle, modifier = Modifier.padding(top = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((label, dpi) in listOf("Original" to 0, "150 dpi" to 150, "300 dpi" to 300, "600 dpi" to 600))
                    Chip(label, vm.exportOpts.dpiCap == dpi) { vm.exportOpts = vm.exportOpts.copy(dpiCap = dpi) }
            }
            Text("When re-encoding is needed", fontSize = 13.sp, color = subtle)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (r in Reencode.values()) Chip(r.label, vm.exportOpts.reencode == r) { vm.exportOpts = vm.exportOpts.copy(reencode = r) }
            }
        }
    }
}

// ------------------------------------------------------------------ preview

@Composable
private fun Preview(
    vm: AppViewModel, items: List<Item>, placements: List<Placement>, pageIdx: Int, pages: Int, s: LayoutSettings,
    empty: Boolean, onEmptyClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }
    val numPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF808080.toInt(); textAlign = Paint.Align.CENTER } }
    val markPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt(); style = Paint.Style.STROKE } }
    Box(
        Modifier.fillMaxWidth().background(cs.surfaceVariant, RoundedCornerShape(12.dp)).padding(8.dp)
            .then(if (empty) Modifier.clickable { onEmptyClick() } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(s.pageW / s.pageH).border(1.dp, cs.outline)) {
            val k = size.width / s.pageW
            drawRect(Color.White)
            drawIntoCanvas { cv ->
                val c = cv.nativeCanvas
                for (pl in placements) {
                    if (pl.page != pageIdx) continue
                    val item = items.getOrNull(pl.index) ?: continue
                    val bmp = vm.display(item)
                    val cr = item.crop
                    val src = Rect(
                        (cr.l * bmp.width).roundToInt(), (cr.t * bmp.height).roundToInt(),
                        (cr.r * bmp.width).roundToInt(), (cr.b * bmp.height).roundToInt(),
                    )
                    // Box before the pack rotation.
                    val pre = pl.packRot % 180 != 0
                    val bw = (if (pre) pl.h else pl.w) * k
                    val bh = (if (pre) pl.w else pl.h) * k
                    c.save()
                    c.translate((pl.x + pl.w / 2) * k, (pl.y + pl.h / 2) * k)
                    c.rotate(pl.packRot.toFloat())
                    c.drawBitmap(bmp, src, RectF(-bw / 2, -bh / 2, bw / 2, bh / 2), paint)
                    c.restore()
                }
                if (s.cutMarks) {
                    markPaint.strokeWidth = maxOf(1f, 0.106f * k) // about 0.3 pt, like the PDF
                    for (pl in placements) {
                        if (pl.page != pageIdx) continue
                        for (sg in CutMarks.segments(pl)) c.drawLine(sg[0] * k, sg[1] * k, sg[2] * k, sg[3] * k, markPaint)
                    }
                }
                if (s.showPageNumbers && !empty) {
                    numPaint.textSize = PageNumber.SIZE_PT * 25.4f / 72f * k
                    c.drawText("${pageIdx + 1} / $pages", size.width / 2f, (s.pageH - PageNumber.BASELINE_FROM_BOTTOM_MM) * k, numPaint)
                }
            }
        }
        if (empty) Text("Tap to add images", color = Color.Gray)
    }
}

// ------------------------------------------------------------------ editor

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemEditor(vm: AppViewModel, item: Item, shelfMode: Boolean, onClose: () -> Unit) {
    val bmp = vm.display(item)
    val ar = bmp.width / bmp.height.toFloat()
    var aspect by remember(item.id) { mutableStateOf<Float?>(null) }
    var inches by remember(item.id) { mutableStateOf(false) }
    var sizeText by remember(item.id) {
        mutableStateOf(item.sizeMm?.let { it.roundToInt().toString() } ?: "")
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Edit image", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { vm.remove(item.id); onClose() }) { Text("Remove") }
                    Button(onClick = onClose, shape = RoundedCornerShape(10.dp)) { Text("Done") }
                }

                // Canvas takes up to 48% of the screen height (less on short screens) so the tools stay in view.
                val screenH = LocalConfiguration.current.screenHeightDp
                val maxH = minOf(screenH * 0.48f, screenH - 410f).coerceAtLeast(150f).dp
                // 24 dp extra inset on each side (40 dp from the screen edge in total) keeps the crop handles out of the
                // edge zone where gesture navigation turns a swipe into "Back".
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                    val w = minOf(maxWidth, maxH * ar)
                    CropCanvas(Modifier.width(w), bmp, item.crop, aspect, ar) { vm.setCrop(item.id, it) }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Sizes scroll sideways if they do not fit; Reset stays pinned at the end of the same row.
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("Free", aspect == null) { aspect = null }
                        for ((label, w, h) in listOf(Triple("1:1", 1f, 1f), Triple("4:3", 4f, 3f), Triple("3:2", 3f, 2f), Triple("16:9", 16f, 9f), Triple("A4", 297f, 210f))) {
                            // Match the picture's orientation (landscape picture -> landscape crop).
                            val a = if (ar >= 1f) max(w / h, h / w) else min(w / h, h / w)
                            Chip(label, aspect != null && abs(aspect!! - a) < 0.001f) {
                                aspect = a
                                vm.setCrop(item.id, fitAspect(a, ar))
                            }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Chip("Reset", false) { aspect = null; vm.setCrop(item.id, Crop()) }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.rotate(item.id) }, shape = RoundedCornerShape(10.dp)) { Text("⟳ Rotate") }
                    OutlinedButton(onClick = { vm.flipH(item.id) }, shape = RoundedCornerShape(10.dp)) { Text("↔ Flip") }
                    OutlinedButton(onClick = { vm.flipV(item.id) }, shape = RoundedCornerShape(10.dp)) { Text("↕ Flip") }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = sizeText,
                        onValueChange = { t ->
                            sizeText = t
                            val v = t.toFloatOrNull()
                            if (t.isBlank()) vm.setSize(item.id, null)
                            else if (v != null && v > 0f) vm.setSize(item.id, if (inches) v * 25.4f else v)
                        },
                        label = { Text(if (inches) "Print size, longest side (in)" else "Print size, longest side (mm)") },
                        placeholder = { Text("Auto") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    Chip("mm", !inches) {
                        if (inches) { inches = false; sizeText = item.sizeMm?.let { fmt(it) } ?: "" }
                    }
                    Chip("in", inches) {
                        if (!inches) { inches = true; sizeText = item.sizeMm?.let { fmt(it / 25.4f) } ?: "" }
                    }
                }
                Text(
                    if (shelfMode) "Leave empty to use the global size." else "Used in Tight pack mode only (Grid and Fixed size fit images to cells).",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                    CStep("Copies", item.copies.toFloat(), 1f, 99f, 1f, "", Modifier.width(170.dp)) { vm.setCopies(item.id, it.roundToInt()) }
                    OutlinedButton(onClick = { vm.fillPage(item.id) }, shape = RoundedCornerShape(10.dp)) { Text("Fill a page") }
                }
            }
        }
    }
}

private fun fmt(v: Float): String = if (abs(v - v.roundToInt()) < 0.05f) v.roundToInt().toString() else "%.1f".format(java.util.Locale.US, v)

/** Largest centred crop with pixel aspect [a] (w/h) inside a picture with aspect [ar]. */
private fun fitAspect(a: Float, ar: Float): Crop {
    val w: Float
    val h: Float
    if (ar >= a) { h = 1f; w = a / ar } else { w = 1f; h = ar / a }
    return Crop((1f - w) / 2f, (1f - h) / 2f, (1f + w) / 2f, (1f + h) / 2f)
}

private const val MIN_CROP = 0.05f

private fun hitTest(c: Crop, x: Float, y: Float, tolX: Float, tolY: Float): Int {
    val corners = listOf(1 to Offset(c.l, c.t), 2 to Offset(c.r, c.t), 3 to Offset(c.l, c.b), 4 to Offset(c.r, c.b))
    var best = 0
    var bestD = 1f
    for ((m, p) in corners) {
        val d = max(abs(p.x - x) / tolX, abs(p.y - y) / tolY)
        if (d < bestD) { bestD = d; best = m }
    }
    if (best != 0) return best
    return if (x in c.l..c.r && y in c.t..c.b) 5 else 0
}

/** [mode]: 1..4 = corners TL TR BL BR, 5 = move. [aspect] = pixel w/h or null, [ar] = picture w/h. */
private fun dragCrop(c: Crop, mode: Int, dx: Float, dy: Float, aspect: Float?, ar: Float): Crop {
    if (mode == 5) {
        val nl = (c.l + dx).coerceIn(0f, 1f - c.w)
        val nt = (c.t + dy).coerceIn(0f, 1f - c.h)
        return Crop(nl, nt, nl + c.w, nt + c.h)
    }
    if (mode !in 1..4) return c
    val sx = if (mode == 1 || mode == 3) -1f else 1f
    val sy = if (mode == 1 || mode == 2) -1f else 1f
    val ax = if (sx < 0) c.r else c.l // anchor = opposite corner
    val ay = if (sy < 0) c.b else c.t
    val mx = (if (sx < 0) c.l else c.r) + dx
    val my = (if (sy < 0) c.t else c.b) + dy
    val maxW = if (sx > 0) 1f - ax else ax
    val maxH = if (sy > 0) 1f - ay else ay
    var w = ((mx - ax) * sx).coerceIn(MIN_CROP, maxW)
    var h = ((my - ay) * sy).coerceIn(MIN_CROP, maxH)
    if (aspect != null) {
        h = w * ar / aspect
        if (h > maxH) { h = maxH; w = h * aspect / ar }
        if (w > maxW) { w = maxW; h = w * ar / aspect }
    }
    val x2 = ax + sx * w
    val y2 = ay + sy * h
    return Crop(min(ax, x2), min(ay, y2), max(ax, x2), max(ay, y2))
}

@Composable
private fun CropCanvas(modifier: Modifier, bmp: Bitmap, crop: Crop, aspect: Float?, ar: Float, onCrop: (Crop) -> Unit) {
    val cropNow by rememberUpdatedState(crop)
    val aspectNow by rememberUpdatedState(aspect)
    val onCropNow by rememberUpdatedState(onCrop)
    val image = remember(bmp) { bmp.asImageBitmap() }
    Canvas(
        modifier.aspectRatio(ar).clip(RoundedCornerShape(6.dp))
            .pointerInput(Unit) {
                var mode = 0
                detectDragGestures(
                    onDragStart = { p ->
                        val tol = 32.dp.toPx() // generous touch area around each handle
                        mode = hitTest(cropNow, p.x / size.width, p.y / size.height, tol / size.width, tol / size.height)
                    },
                    onDrag = { change, d ->
                        change.consume()
                        onCropNow(dragCrop(cropNow, mode, d.x / size.width, d.y / size.height, aspectNow, ar))
                    },
                )
            },
    ) {
        drawImage(image, dstSize = androidx.compose.ui.unit.IntSize(size.width.roundToInt(), size.height.roundToInt()))
        val c = crop
        val l = c.l * size.width; val t = c.t * size.height
        val r = c.r * size.width; val b = c.b * size.height
        val shade = Color.Black.copy(alpha = 0.6f)
        drawRect(shade, Offset(0f, 0f), Size(size.width, t))
        drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
        drawRect(shade, Offset(0f, t), Size(l, b - t))
        drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
        drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
        val hs = 11.dp.toPx()
        for (p in listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)))
            drawRect(Color.White, Offset(p.x - hs, p.y - hs), Size(hs * 2, hs * 2))
    }
}

// ------------------------------------------------------------------ small pieces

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

/** Compact stepper: small label on top, "- value +" below, so two fit side by side on a phone. */
@Composable
private fun CStep(label: String, value: Float, lo: Float, hi: Float, step: Float, unit: String, modifier: Modifier, onChange: (Float) -> Unit) {
    Column(modifier) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton("−", enabled = value > lo) { onChange((value - step).coerceAtLeast(lo)) }
            Text("${fmt(value)}$unit", Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 14.sp)
            StepButton("+", enabled = value < hi) { onChange((value + step).coerceAtMost(hi)) }
        }
    }
}

/**
 * Tap = one step. Hold = keeps stepping: first slowly, then faster the longer it is held.
 * [onStep] is re-read on every step, so it always works from the latest value.
 */
@Composable
private fun StepButton(t: String, enabled: Boolean, onStep: () -> Unit) {
    val stepNow by rememberUpdatedState(onStep)
    val enabledNow by rememberUpdatedState(enabled)
    val haptic = LocalHapticFeedback.current
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
            .border(1.dp, cs.outline.copy(alpha = if (enabled) 1f else 0.4f), RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    if (!enabledNow) return@detectTapGestures
                    stepNow(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    coroutineScope {
                        val repeater = launch {
                            delay(450)
                            var n = 0
                            while (isActive && enabledNow) {
                                stepNow(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                n++
                                delay(if (n < 6) 200L else if (n < 16) 100L else 50L)
                            }
                        }
                        tryAwaitRelease()
                        repeater.cancel()
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) { Text(t, fontSize = 18.sp, color = cs.onBackground.copy(alpha = if (enabled) 1f else 0.4f)) }
}

@Composable
private fun NumField(label: String, value: Float, lo: Float, hi: Float, modifier: Modifier, onValid: (Float) -> Unit) {
    var text by remember { mutableStateOf(value.roundToInt().toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t
            t.toFloatOrNull()?.takeIf { it in lo..hi }?.let(onValid)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
