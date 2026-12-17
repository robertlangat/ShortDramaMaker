package com.shortdramamaker.ai.feature.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shortdramamaker.ai.core.common.formatDuration
import com.shortdramamaker.ai.core.common.titleCaseFromSnake
import com.shortdramamaker.ai.core.designsystem.ErrorBanner
import com.shortdramamaker.ai.core.designsystem.GradientButton
import com.shortdramamaker.ai.core.designsystem.JobProgressPanel
import com.shortdramamaker.ai.core.designsystem.SdmColors
import com.shortdramamaker.ai.core.designsystem.SkeletonList
import com.shortdramamaker.ai.core.designsystem.StageView
import com.shortdramamaker.ai.core.media.VideoPlayer
import com.shortdramamaker.ai.core.model.Catalog

private val CROP_PRESETS = mapOf("Original" to null, "Centre square" to "square", "Zoom 80%" to "zoom")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(onBack: () -> Unit, onExport: (String) -> Unit, vm: EditorViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val job by vm.tracker.job.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    var fullscreen by remember { mutableStateOf(false) }
    var textDialog by remember { mutableStateOf(false) }
    val music = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::pickMusic) }
    val logo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::pickLogo) }
    LaunchedEffect(job?.status) { if (job?.status == "succeeded") onExport(vm.projectId) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Editor") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = {
                IconButton(onClick = vm::undo, enabled = ui.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                IconButton(onClick = vm::redo, enabled = ui.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                IconButton(onClick = { fullscreen = true }) { Icon(Icons.Outlined.Fullscreen, "Full-screen preview") }
            })
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (ui.loading) { SkeletonList(modifier = Modifier.padding(16.dp)); return@Column }
            ui.error?.let { ErrorBanner(it, modifier = Modifier.padding(16.dp)) }
            val clip = ui.timeline.clips.getOrNull(ui.selected)
            Box(Modifier.fillMaxWidth().height(260.dp).background(Color.Black), contentAlignment = Alignment.Center) {
                val url = clip?.previewUrl
                if (url != null) VideoPlayer(url, Modifier.fillMaxSize(), startPositionMs = (clip.trimStart * 1000).toLong())
                else Text("No preview for this clip yet", color = Color.White)
            }
            // timeline strip (widths proportional to duration)
            LazyRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(ui.timeline.clips, key = { _, c -> c.uid }) { i, c ->
                    Box(Modifier.width((c.duration * 18).dp.coerceAtLeast(48.dp)).height(56.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (i == ui.selected) SdmColors.ElectricPurple else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(if (i == ui.selected) 2.dp else 0.dp, SdmColors.Cyan, RoundedCornerShape(10.dp))
                        .clickable { vm.select(i) }.padding(6.dp)) {
                        Column {
                            Text(c.label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            Text(formatDuration(c.duration), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            Text("Total ${formatDuration(ui.timeline.totalDuration)} · ${ui.timeline.textOverlays.size} text overlays",
                style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 16.dp))
            PrimaryTabRow(selectedTabIndex = tab) {
                listOf("Clip", "Look", "Audio", "Text", "Export").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (clip != null) when (tab) {
                    0 -> {
                        Text("Trim ${"%.1f".format(clip.trimStart)}s → ${"%.1f".format(clip.trimStart + clip.duration * clip.speed)}s")
                        RangeSlider(value = clip.trimStart.toFloat()..(clip.trimStart + clip.duration).toFloat().coerceAtMost(clip.sourceDuration.toFloat()),
                            onValueChange = { r -> vm.trim(r.start.toDouble(), (r.endInclusive - r.start).toDouble()) },
                            valueRange = 0f..clip.sourceDuration.toFloat().coerceAtLeast(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(onClick = { vm.move(-1) }) { Icon(Icons.Outlined.ChevronLeft, "Move clip left") }
                            IconButton(onClick = { vm.move(1) }) { Icon(Icons.Outlined.ChevronRight, "Move clip right") }
                            IconButton(onClick = { vm.split(clip.duration / 2) }) { Icon(Icons.Outlined.ContentCut, "Split clip in half") }
                            IconButton(onClick = vm::duplicate) { Icon(Icons.Outlined.ContentCopy, "Duplicate clip") }
                            IconButton(onClick = { vm.editSelected { it.copy(rotate = (it.rotate + 90) % 360) } }) { Icon(Icons.Outlined.RotateRight, "Rotate clip") }
                            IconButton(onClick = vm::delete) { Icon(Icons.Outlined.Delete, "Delete clip") }
                        }
                        Text("Speed ${"%.2f".format(clip.speed)}×")
                        Slider(clip.speed.toFloat(), { v -> vm.editSelected { it.copy(speed = (v * 4).toInt() / 4.0) } }, valueRange = 0.5f..2f, steps = 5)
                        Text("Crop")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CROP_PRESETS.forEach { (label, preset) ->
                                FilterChip(selected = (clip.crop == null && preset == null) || (clip.crop?.get("preset_id") == preset.hashCode()),
                                    onClick = {
                                        vm.editSelected {
                                            it.copy(crop = when (preset) {
                                                "square" -> mapOf("w" to 720, "h" to 720, "x" to 0, "y" to 280, "preset_id" to preset.hashCode())
                                                "zoom" -> mapOf("w" to 576, "h" to 1024, "x" to 72, "y" to 128, "preset_id" to preset.hashCode())
                                                else -> null
                                            })
                                        }
                                    }, label = { Text(label) })
                            }
                        }
                    }
                    1 -> {
                        Text("Filter")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Catalog.filters.forEach { f -> FilterChip(clip.filter == f, { vm.editSelected { it.copy(filter = f) } }, label = { Text(f.titleCaseFromSnake()) }) }
                        }
                        Text("Brightness"); Slider(clip.brightness.toFloat(), { v -> vm.editSelected { it.copy(brightness = v.toDouble()) } }, valueRange = -0.3f..0.3f)
                        Text("Contrast"); Slider(clip.contrast.toFloat(), { v -> vm.editSelected { it.copy(contrast = v.toDouble()) } }, valueRange = 0.6f..1.6f)
                        Text("Saturation"); Slider(clip.saturation.toFloat(), { v -> vm.editSelected { it.copy(saturation = v.toDouble()) } }, valueRange = 0f..2f)
                        Text("Transition between clips")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Catalog.transitions.forEach { t -> FilterChip(ui.export.transition == t, { vm.setExport { it.copy(transition = t) } },
                                label = { Text(if (t == "fadeblack") "Fade to black" else t.titleCaseFromSnake()) }) }
                        }
                    }
                    2 -> {
                        Text("Clip sound ${(clip.volume * 100).toInt()}%"); Slider(clip.volume.toFloat(), { v -> vm.editSelected { it.copy(volume = v.toDouble()) } })
                        Text("Dialogue / voiceover ${(clip.dialogueVolume * 100).toInt()}%")
                        Slider(clip.dialogueVolume.toFloat(), { v -> vm.editSelected { it.copy(dialogueVolume = v.toDouble()) } }, valueRange = 0f..1.5f)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Background music", Modifier.weight(1f)); Switch(ui.export.backgroundMusic, { v -> vm.setExport { it.copy(backgroundMusic = v) } })
                        }
                        Text("Music volume ${(ui.export.musicVolume * 100).toInt()}%")
                        Slider(ui.export.musicVolume.toFloat(), { v -> vm.setExport { it.copy(musicVolume = v.toDouble()) } }, valueRange = 0f..0.6f)
                        OutlinedButton(onClick = { music.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (ui.timeline.musicKey != null) "Replace music track" else "Use my own music (you must own the rights)")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Sound effects", Modifier.weight(1f)); Switch(ui.export.soundEffects, { v -> vm.setExport { it.copy(soundEffects = v) } })
                        }
                    }
                    3 -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Animated subtitles", Modifier.weight(1f)); Switch(ui.export.subtitles, { v -> vm.setExport { it.copy(subtitles = v, burnSubtitles = v) } })
                        }
                        OutlinedButton(onClick = { textDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("Add text overlay") }
                        ui.timeline.textOverlays.forEachIndexed { i, o ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("“${o.text}” ${"%.1f".format(o.start)}–${"%.1f".format(o.end)}s", Modifier.weight(1f))
                                IconButton(onClick = { vm.removeText(i) }) { Icon(Icons.Outlined.Delete, "Remove text") }
                            }
                        }
                        OutlinedButton(onClick = { logo.launch(arrayOf("image/png", "image/jpeg")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (ui.timeline.logoKey != null) "Replace logo overlay" else "Add logo overlay")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("“AI-generated” label", Modifier.weight(1f)); Switch(ui.export.watermark, { v -> vm.setExport { it.copy(watermark = v) } })
                        }
                        Text("We recommend keeping the AI label on videos you publish.", style = MaterialTheme.typography.labelMedium)
                    }
                    else -> {
                        ExportOptions(ui, vm)
                        job?.takeIf { !it.isTerminal }?.let { j ->
                            JobProgressPanel("Rendering", j.stages.map { StageView(it.label, it.status, it.progress) }, j.progress, j.demo,
                                onCancel = { vm.tracker.cancel() })
                        }
                        GradientButton("Render video", onClick = vm::render, enabled = !ui.busy, modifier = Modifier.fillMaxWidth())
                        Text("Original clips are kept; rendering creates a new version you can restore later.",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (textDialog) TextOverlayDialog(ui.timeline.totalDuration, onDismiss = { textDialog = false }) { t, s, e -> vm.addText(t, s, e); textDialog = false }
    if (fullscreen) Dialog(onDismissRequest = { fullscreen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val url = ui.project?.finalVideoUrl ?: ui.timeline.clips.getOrNull(ui.selected)?.previewUrl
            if (url != null) VideoPlayer(url, Modifier.fillMaxSize(), autoPlay = true)
            TextButton(onClick = { fullscreen = false }, modifier = Modifier.align(Alignment.TopEnd)) { Text("Close", color = Color.White) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExportOptions(ui: EditorUi, vm: EditorViewModel) {
    Text("Aspect ratio")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Catalog.aspectRatios.forEach { a -> FilterChip(ui.export.aspectRatio == a, { vm.setExport { it.copy(aspectRatio = a) } }, label = { Text(a) }) }
    }
    Text("Resolution")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Catalog.resolutions.forEach { r -> FilterChip(ui.export.resolution == r, { vm.setExport { it.copy(resolution = r) } },
            label = { Text(if (r == "2160p") "4K" else r) }) }
    }
    Text("Clips are generated at 720p; higher export resolutions are upscaled, not native.",
        style = MaterialTheme.typography.labelMedium, color = SdmColors.Warning)
    Text("Frame rate")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Catalog.frameRates.forEach { f -> FilterChip(ui.export.fps == f, { vm.setExport { it.copy(fps = f) } }, label = { Text("$f fps") }) }
    }
}

@Composable
private fun TextOverlayDialog(total: Double, onDismiss: () -> Unit, onAdd: (String, Double, Double) -> Unit) {
    var text by remember { mutableStateOf("") }
    var range by remember { mutableStateOf(0f..total.toFloat().coerceAtMost(3f)) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Text overlay") },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, label = { Text("Text") }, modifier = Modifier.fillMaxWidth())
                Text("Shows from ${"%.1f".format(range.start)}s to ${"%.1f".format(range.endInclusive)}s")
                RangeSlider(range, { range = it }, valueRange = 0f..total.toFloat().coerceAtLeast(1f))
            }
        },
        confirmButton = { TextButton(onClick = { if (text.isNotBlank()) onAdd(text, range.start.toDouble(), range.endInclusive.toDouble()) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

