package com.shortdramamaker.ai.feature.projects

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.shortdramamaker.ai.core.common.formatDuration
import com.shortdramamaker.ai.core.designsystem.EmptyState
import com.shortdramamaker.ai.core.designsystem.ErrorBanner
import com.shortdramamaker.ai.core.designsystem.GradientButton
import com.shortdramamaker.ai.core.designsystem.SdmCard
import com.shortdramamaker.ai.core.designsystem.SdmColors
import com.shortdramamaker.ai.core.designsystem.SkeletonList
import com.shortdramamaker.ai.core.designsystem.StatusChip
import com.shortdramamaker.ai.core.media.ShareTarget
import com.shortdramamaker.ai.core.media.VideoPlayer
import com.shortdramamaker.ai.core.model.Project

@Composable
fun ProjectsScreen(
    onOpen: (Project) -> Unit,
    onOpenDraft: (String) -> Unit,
    contentPadding: PaddingValues,
    vm: ProjectsViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf<Project?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, contentPadding.calculateTopPadding() + 8.dp, 16.dp,
        contentPadding.calculateBottomPadding() + 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("My Projects", style = MaterialTheme.typography.headlineMedium) }
        item {
            OutlinedTextField(ui.query, vm::setQuery, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                placeholder = { Text("Search projects") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(FILTERS) { (key, label) -> FilterChip(ui.filter == key, { vm.setFilter(key) }, label = { Text(label) }) }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sort:", style = MaterialTheme.typography.labelMedium)
                listOf("updated" to "Last edited", "created" to "Created", "title" to "Name").forEach { (k, l) ->
                    TextButton(onClick = { vm.setSort(k) }) { Text(l, color = if (ui.sort == k) SdmColors.ElectricPurple else MaterialTheme.colorScheme.onSurface) }
                }
            }
        }
        if (ui.offline) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CloudOff, null); Spacer(Modifier.width(8.dp))
                Text("Offline — showing saved copies. Edits sync when you reconnect.")
            }
        }
        ui.error?.let { item { ErrorBanner(it, onRetry = { vm.load() }) } }
        if (ui.localDrafts.isNotEmpty() && ui.filter in setOf("all", "drafts")) {
            item { Text("On this device", style = MaterialTheme.typography.titleMedium) }
            items(ui.localDrafts, key = { it.localId }) { d ->
                SdmCard(onClick = { onOpenDraft(d.localId) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.title.ifBlank { "Untitled draft" }, style = MaterialTheme.typography.titleMedium)
                            Text("Local draft · not yet synced", style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(onClick = { vm.deleteDraft(d) }) { Text("Delete") }
                    }
                }
            }
        }
        if (ui.loading && ui.items.isEmpty()) item { SkeletonList() }
        if (!ui.loading && ui.items.isEmpty() && ui.localDrafts.isEmpty()) item {
            EmptyState("Nothing here yet", if (ui.filter == "deleted") "Deleted projects stay here for 30 days." else "Create your first drama from the Create tab.")
        }
        items(ui.items, key = { it.id }) { p -> ProjectRow(p, onOpen = { onOpen(p) }, vm = vm, onRename = { renaming = p }) }
    }
    renaming?.let { p ->
        var title by remember(p.id) { mutableStateOf(p.title) }
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename") },
            text = { OutlinedTextField(title, { title = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(p, title.trim()); renaming = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } })
    }
}

@Composable
private fun ProjectRow(p: Project, onOpen: () -> Unit, vm: ProjectsViewModel, onRename: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    SdmCard(onClick = onOpen, contentPadding = PaddingValues(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(72.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                p.thumbnailUrl?.let { AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(p.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChip(p.status); Spacer(Modifier.width(8.dp))
                    p.episodeNumber?.let { Text("Ep. $it", style = MaterialTheme.typography.labelMedium) }
                }
                Text("${p.sceneCount} scenes · ${formatDuration(p.finalDurationS ?: p.targetDurationS.toDouble())}",
                    style = MaterialTheme.typography.labelMedium)
                Text("Created ${p.createdAt.take(10)} · Edited ${p.updatedAt.take(10)}", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = { vm.favourite(p) }) {
                    Icon(if (p.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (p.isFavorite) "Remove from favourites" else "Add to favourites",
                        tint = if (p.isFavorite) SdmColors.Warning else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Project actions") }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    if (p.deletedAt != null) {
                        DropdownMenuItem(text = { Text("Restore") }, onClick = { menu = false; vm.restore(p) })
                        DropdownMenuItem(text = { Text("Delete forever") }, onClick = { menu = false; vm.delete(p) })
                    } else {
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                        DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; vm.duplicate(p) })
                        DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; vm.delete(p) })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportScreen(onBack: () -> Unit, onEdit: (String) -> Unit, onStoryboard: (String) -> Unit, onSequel: (String) -> Unit,
                 vm: ExportViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    var reporting by remember { mutableStateOf(false) }
    LaunchedEffect(ui.message) { ui.message?.let { snack.showSnackbar(it) } }
    Scaffold(topBar = {
        TopAppBar(title = { Text(ui.project?.title ?: "Export") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = { TextButton(onClick = { reporting = true }) { Text("Report") } })
    }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ui.error?.let { ErrorBanner(it) }
            val url = ui.project?.finalVideoUrl
            if (url != null) VideoPlayer(url, Modifier.fillMaxWidth().aspectRatio(9f / 16f).clip(RoundedCornerShape(20.dp)))
            else Text("This project hasn't been rendered yet.")
            ui.working?.let { Text(it, color = MaterialTheme.colorScheme.tertiary) }
            ui.versions.firstOrNull()?.let { v ->
                Text("Version ${v.version} · ${formatDuration(v.durationS ?: 0.0)}" + if (v.upscaled == true) " · upscaled from 720p generation" else "",
                    style = MaterialTheme.typography.labelMedium)
            }
            GradientButton("Save to gallery", onClick = vm::saveToGallery, enabled = url != null && ui.working == null, modifier = Modifier.fillMaxWidth())
            Text("Share to", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareTarget.entries.forEach { t -> OutlinedButton(onClick = { vm.share(t) }, enabled = url != null) { Text(t.label) } }
            }
            Text("Other exports", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::exportSubtitles) { Text("Subtitles (.srt)") }
                OutlinedButton(onClick = vm::exportAudio) { Text("Audio") }
                OutlinedButton(onClick = vm::exportScriptText) { Text("Script (.txt)") }
                OutlinedButton(onClick = vm::exportScriptPdf) { Text("Script (PDF)") }
            }
            Text("Keep improving", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onEdit(vm.projectId) }) { Text("Edit video") }
                OutlinedButton(onClick = { onStoryboard(vm.projectId) }) { Text("Edit shots") }
                OutlinedButton(onClick = { onSequel(vm.projectId) }) { Text("Continue story") }
            }
            if (ui.versions.size > 1) {
                Text("Version history", style = MaterialTheme.typography.titleMedium)
                ui.versions.forEach { v ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Version ${v.version}"); Text(v.note ?: v.createdAt.take(16), style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(onClick = { vm.restoreVersion(v.version) }) { Text("Restore") }
                    }
                }
            }
            Text("Videos made with Short Drama Maker are AI-generated. Please disclose this when you post them.",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (reporting) ReportDialog(onDismiss = { reporting = false }) { r, d -> vm.report(r, d); reporting = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportDialog(onDismiss: () -> Unit, onSubmit: (String, String) -> Unit) {
    var reason by remember { mutableStateOf("other") }
    var details by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Report this content") },
        text = {
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("impersonation", "sexual", "violence", "hate", "minor_safety", "copyright", "spam", "other").forEach { r ->
                        FilterChip(reason == r, { reason = r }, label = { Text(r.replace('_', ' ')) })
                    }
                }
                OutlinedTextField(details, { details = it }, label = { Text("Details (optional)") }, minLines = 2)
            }
        },
        confirmButton = { TextButton(onClick = { onSubmit(reason, details) }) { Text("Send report") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
