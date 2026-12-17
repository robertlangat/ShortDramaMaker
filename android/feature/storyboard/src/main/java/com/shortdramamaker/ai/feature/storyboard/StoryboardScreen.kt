package com.shortdramamaker.ai.feature.storyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.shortdramamaker.ai.core.common.titleCaseFromSnake
import com.shortdramamaker.ai.core.designsystem.EmptyState
import com.shortdramamaker.ai.core.designsystem.ErrorBanner
import com.shortdramamaker.ai.core.designsystem.GradientButton
import com.shortdramamaker.ai.core.designsystem.JobProgressPanel
import com.shortdramamaker.ai.core.designsystem.SdmCard
import com.shortdramamaker.ai.core.designsystem.SkeletonList
import com.shortdramamaker.ai.core.designsystem.StageView
import com.shortdramamaker.ai.core.designsystem.StatusChip
import com.shortdramamaker.ai.core.media.VideoPlayer
import com.shortdramamaker.ai.core.model.Catalog
import com.shortdramamaker.ai.core.model.Scene
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal fun Scene.text(key: String): String = runCatching { data[key]?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty()
internal fun Scene.characters(): List<String> = runCatching { data["characters"]?.jsonArray?.map { it.jsonPrimitive.content } }
    .getOrNull().orEmpty()
internal fun Scene.dialogue(): List<Pair<String, String>> = runCatching {
    data["dialogue"]?.jsonArray?.map { it.jsonObject["character"]!!.jsonPrimitive.content to it.jsonObject["line"]!!.jsonPrimitive.content }
}.getOrNull().orEmpty()

@Composable
fun StoryboardScreen(onBack: () -> Unit, onOpenEditor: (String) -> Unit, vm: StoryboardViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val job by vm.tracker.job.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var dragIndex by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Storyboard") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = { IconButton(onClick = vm::addScene) { Icon(Icons.Outlined.Add, contentDescription = "Add scene") } })
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), state = listState, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ui.error?.let { item { ErrorBanner(it, onRetry = { vm.load() }) } }
            job?.takeIf { !it.isTerminal }?.let { j ->
                item { JobProgressPanel("Working on your storyboard", j.stages.map { StageView(it.label, it.status, it.progress) },
                    j.progress, j.demo, onCancel = { vm.tracker.cancel() }) }
            }
            if (ui.loading) item { SkeletonList() }
            if (!ui.loading && ui.scenes.isEmpty()) item {
                EmptyState("No storyboard yet", "Generate illustrated scenes from your script. Images are made before the more expensive video clips.") {
                    GradientButton("Generate storyboard", onClick = vm::generateStoryboard)
                }
            }
            if (ui.scenes.isNotEmpty()) item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::generateStoryboard, modifier = Modifier.weight(1f)) { Text("Rebuild from script") }
                    GradientButton(if (ui.scenes.all { it.videoUrl != null }) "Open editor" else "Generate clips",
                        onClick = { if (ui.scenes.all { it.videoUrl != null }) onOpenEditor(vm.projectId) else vm.generateAllClips() },
                        modifier = Modifier.weight(1f))
                }
                Text("Long-press the handle to drag scenes into a new order.", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
            itemsIndexed(ui.scenes, key = { _, s -> s.id }) { index, scene ->
                val dragging = index == dragIndex
                Box(Modifier.zIndex(if (dragging) 1f else 0f).graphicsLayer {
                    translationY = if (dragging) dragOffset else 0f
                    scaleX = if (dragging) 1.02f else 1f; scaleY = scaleX
                }) {
                    SceneCard(
                        scene = scene,
                        position = index + 1,
                        dragHandle = Modifier.pointerInput(scene.id) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragIndex = ui.scenes.indexOfFirst { it.id == scene.id }; dragOffset = 0f },
                                onDragEnd = { dragIndex = -1; dragOffset = 0f; vm.commitOrder() },
                                onDragCancel = { dragIndex = -1; dragOffset = 0f },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount.y
                                    val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == scene.id }
                                    val size = info?.size ?: return@detectDragGesturesAfterLongPress
                                    if (dragOffset > size / 2 && dragIndex < ui.scenes.lastIndex) {
                                        vm.move(dragIndex, dragIndex + 1); dragIndex++; dragOffset -= size
                                    } else if (dragOffset < -size / 2 && dragIndex > 0) {
                                        vm.move(dragIndex, dragIndex - 1); dragIndex--; dragOffset += size
                                    }
                                },
                            )
                        },
                        onEdit = { vm.startEdit(scene) },
                        onRegenerateImage = { vm.regenerateImage(scene) },
                        onDuplicate = { vm.duplicate(scene) },
                        onDelete = { vm.delete(scene) },
                        onPreview = { vm.preview(scene) },
                    )
                }
            }
        }
    }
    ui.editing?.let { SceneEditSheet(it, ui.characters.map { c -> c.name }, vm, hasVideo = it.videoUrl != null) }
    ui.previewing?.let { s ->
        AlertDialog(onDismissRequest = { vm.preview(null) }, confirmButton = { TextButton(onClick = { vm.preview(null) }) { Text("Close") } },
            title = { Text("Scene ${s.index + 1}") },
            text = {
                val url = s.videoUrl
                if (url != null) VideoPlayer(url, Modifier.fillMaxWidth().aspectRatio(9f / 16f), autoPlay = true)
                else if (s.imageUrl != null) AsyncImage(s.imageUrl, contentDescription = null, modifier = Modifier.fillMaxWidth())
                else Text("Nothing to preview yet.")
            })
    }
}

@Composable
private fun SceneCard(
    scene: Scene, position: Int, dragHandle: Modifier,
    onEdit: () -> Unit, onRegenerateImage: () -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit, onPreview: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    SdmCard(onClick = onEdit, contentPadding = PaddingValues(12.dp)) {
        Column {
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.width(96.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    scene.imageUrl?.let { AsyncImage(it, contentDescription = "Scene $position thumbnail",
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Scene $position", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        StatusChip(when (scene.status) { "video_ready" -> "completed"; "generating" -> "generating"; else -> "draft" })
                        Icon(Icons.Outlined.DragIndicator, contentDescription = "Drag to reorder", modifier = dragHandle.padding(start = 4.dp))
                    }
                    Text(scene.text("description"), maxLines = 3, style = MaterialTheme.typography.bodyMedium)
                    Text("${scene.text("camera_angle").titleCaseFromSnake()} · ${scene.text("camera_movement")} · ${"%.1f".format(scene.durationS)}s",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (scene.text("location").isNotBlank()) Text("📍 ${scene.text("location")} · 💡 ${scene.text("lighting")}",
                        style = MaterialTheme.typography.labelMedium)
                    if (scene.characters().isNotEmpty()) Text("👥 ${scene.characters().joinToString()}",
                        style = MaterialTheme.typography.labelMedium)
                    if (scene.text("emotions").isNotBlank()) Text("Emotion: ${scene.text("emotions")} · ${scene.text("actions")}",
                        style = MaterialTheme.typography.labelMedium, maxLines = 2)
                }
            }
            scene.dialogue().take(3).forEach { (who, line) ->
                Text("$who: “$line”", style = MaterialTheme.typography.bodyMedium, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
            }
            Row {
                IconButton(onClick = onPreview) { Icon(Icons.Outlined.PlayArrow, "Preview scene $position") }
                IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, "Edit scene $position") }
                IconButton(onClick = onRegenerateImage) { Icon(Icons.Outlined.Refresh, "Regenerate image for scene $position") }
                IconButton(onClick = onDuplicate) { Icon(Icons.Outlined.ContentCopy, "Duplicate scene $position") }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete scene $position") }
            }
        }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text("Delete scene $position?") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SceneEditSheet(scene: Scene, castNames: List<String>, vm: StoryboardViewModel, hasVideo: Boolean) {
    val fields = remember(scene.id) {
        mutableStateMapOf<String, String>().apply {
            listOf("description", "location", "lighting", "camera_angle", "camera_movement", "emotions", "actions")
                .forEach { put(it, scene.text(it)) }
        }
    }
    var duration by remember(scene.id) { mutableStateOf("%.1f".format(scene.durationS)) }
    var cast by remember(scene.id) { mutableStateOf(scene.characters().toSet()) }
    var lines by remember(scene.id) { mutableStateOf(scene.dialogue()) }

    fun data(): JsonObject = JsonObject(fields.mapValues { JsonPrimitive(it.value) } + mapOf(
        "characters" to JsonArray(cast.map { JsonPrimitive(it) }),
        "dialogue" to JsonArray(lines.map { (c, l) -> JsonObject(mapOf("character" to JsonPrimitive(c),
            "line" to JsonPrimitive(l), "emotion" to JsonPrimitive(fields["emotions"].orEmpty().ifBlank { "neutral" }))) }),
    ))

    ModalBottomSheet(onDismissRequest = vm::closeEdit) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Edit scene ${scene.index + 1}", style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(fields["description"].orEmpty(), { fields["description"] = it }, label = { Text("Description") },
                minLines = 2, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(fields["location"].orEmpty(), { fields["location"] = it }, label = { Text("Background / location") },
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(fields["lighting"].orEmpty(), { fields["lighting"] = it }, label = { Text("Lighting") }, modifier = Modifier.fillMaxWidth())
            Text("Camera", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Catalog.cameraShots.forEach { c -> FilterChip(fields["camera_angle"] == c, onClick = { fields["camera_angle"] = c },
                    label = { Text(c.titleCaseFromSnake()) }) }
            }
            OutlinedTextField(fields["camera_movement"].orEmpty(), { fields["camera_movement"] = it }, label = { Text("Camera movement") },
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(fields["emotions"].orEmpty(), { fields["emotions"] = it }, label = { Text("Facial expression / emotion") },
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(fields["actions"].orEmpty(), { fields["actions"] = it }, label = { Text("Actions & gestures") },
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(duration, { duration = it }, label = { Text("Duration (seconds)") }, singleLine = true)
            Text("Characters in this scene", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                castNames.forEach { n -> FilterChip(n in cast, onClick = { cast = if (n in cast) cast - n else cast + n }, label = { Text(n) }) }
            }
            Text("Dialogue", style = MaterialTheme.typography.titleMedium)
            lines.forEachIndexed { i, (who, line) ->
                OutlinedTextField(line, { v -> lines = lines.toMutableList().also { it[i] = who to v } }, label = { Text(who) },
                    modifier = Modifier.fillMaxWidth())
            }
            val dur = duration.toDoubleOrNull()?.coerceIn(1.0, 60.0) ?: scene.durationS
            OutlinedButton(onClick = { vm.saveScene(scene, data(), dur) }, modifier = Modifier.fillMaxWidth()) { Text("Save changes") }
            if (hasVideo) {
                Text("Regenerate only this scene — all other clips and their audio stay as they are.",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                GradientButton("Save & regenerate this shot", onClick = {
                    vm.saveThenRegenerate(scene, data(), dur, listOf("image", "video", "audio"))
                }, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { vm.saveThenRegenerate(scene, data(), dur, listOf("audio")) },
                    modifier = Modifier.fillMaxWidth()) { Text("Regenerate voice only") }
            }
        }
    }
}
