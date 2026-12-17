package com.shortdramamaker.ai.feature.characters

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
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
import com.shortdramamaker.ai.core.model.Character

@Composable
fun CharactersScreen(onBack: () -> Unit, onContinue: (() -> Unit)?, vm: CharactersViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(if (ui.projectId != null) "Cast your drama" else "Character library") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { if (onContinue != null && ui.inProject.isNotEmpty()) TextButton(onClick = onContinue) { Text("Continue") } })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = vm::newCharacter, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("New character") })
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ui.error?.let { item { ErrorBanner(it) } }
            if (ui.loading) item { SkeletonList(3) }
            if (!ui.loading && ui.library.isEmpty()) item {
                EmptyState("No characters yet", "Create a character once and reuse their look and voice in every episode.")
            }
            items(ui.library, key = { it.id }) { c ->
                CharacterRow(c, inProject = c.id in ui.inProject, showProjectToggle = ui.projectId != null,
                    onEdit = { vm.edit(c) }, onToggle = { vm.toggleInProject(c) })
            }
        }
    }
    ui.form?.let { CharacterFormSheet(it, ui, vm) }
}

@Composable
private fun CharacterRow(c: Character, inProject: Boolean, showProjectToggle: Boolean, onEdit: () -> Unit, onToggle: () -> Unit) {
    SdmCard(onClick = onEdit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center) {
                val url = c.referenceImageUrls.firstOrNull()
                if (url != null) AsyncImage(url, contentDescription = c.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(Icons.Outlined.Person, contentDescription = null)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium)
                    if (c.appearanceLocked) Icon(Icons.Outlined.Lock, contentDescription = "Appearance locked",
                        modifier = Modifier.padding(start = 6.dp).size(16.dp))
                }
                Text(c.description, maxLines = 2, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                c.voiceId?.let { Text("Voice: $it", style = MaterialTheme.typography.labelMedium) }
            }
            if (showProjectToggle) Checkbox(checked = inProject, onCheckedChange = { onToggle() })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CharacterFormSheet(f: CharacterForm, ui: CharactersUi, vm: CharactersViewModel) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::uploadPhoto) }
    val job by vm.tracker.job.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = vm::closeForm, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (f.id == null) "New character" else "Edit ${f.name}", style = MaterialTheme.typography.headlineSmall)
            ui.error?.let { ErrorBanner(it) }
            job?.takeIf { !it.isTerminal }?.let { j ->
                JobProgressPanel("Creating character", j.stages.map { StageView(it.label, it.status, it.progress) }, j.progress, j.demo, footer = null)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(f.referenceUrls) { url ->
                    AsyncImage(url, contentDescription = "Reference image", contentScale = ContentScale.Crop,
                        modifier = Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)))
                }
            }
            OutlinedTextField(f.name, { v -> vm.updateForm { it.copy(name = v) } }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(f.description, { v -> vm.updateForm { it.copy(description = v) } },
                label = { Text("Description (appearance, personality, relationships)") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            ATTRIBUTE_OPTIONS.forEach { (key, options) ->
                Text(key.titleCaseFromSnake(), style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { o ->
                        FilterChip(f.attributes[key] == o, onClick = {
                            vm.updateForm { it.copy(attributes = it.attributes + (key to if (it.attributes[key] == o) "" else o)) }
                        }, label = { Text(o) })
                    }
                }
            }
            Text("Voice", style = MaterialTheme.typography.titleMedium)
            if (ui.voices.isEmpty()) Text("Voices load from the server once it's reachable.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ui.voices.forEach { v ->
                    FilterChip(f.voiceId == v.id, onClick = { vm.updateForm { it.copy(voiceId = v.id) } },
                        label = { Text(v.name) })
                }
            }
            Text("Speaking speed ${"%.2f".format(f.speed)}×")
            Slider(f.speed.toFloat(), { v -> vm.updateForm { it.copy(speed = v.toDouble()) } }, valueRange = 0.7f..1.3f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (f.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, null)
                Text("Lock appearance (keeps the same look when scenes are regenerated)", Modifier.weight(1f).padding(start = 8.dp))
                Switch(f.locked, { v -> vm.updateForm { it.copy(locked = v) } })
            }
            SdmCard {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(f.realPerson, { v -> vm.updateForm { it.copy(realPerson = v) } })
                        Text("This photo shows a real person")
                    }
                    if (f.realPerson) Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(f.consent, { v -> vm.updateForm { it.copy(consent = v) } })
                        Text("I am this person, or I have their permission to use their likeness. I won't use it to impersonate or deceive anyone.")
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, enabled = !ui.busy && (!f.realPerson || f.consent), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.PhotoCamera, null); Text(" Upload photo")
                }
                OutlinedButton(onClick = vm::generatePortrait, enabled = !ui.busy, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.AutoAwesome, null); Text(if (f.referenceKeys.isEmpty()) " Generate look" else " Regenerate")
                }
            }
            Text("If a generated scene doesn't match this reference, regenerate the scene from the storyboard.",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            GradientButton("Save character", onClick = vm::save, enabled = !ui.busy, modifier = Modifier.fillMaxWidth())
            if (f.id != null) TextButton(onClick = {
                ui.library.firstOrNull { it.id == f.id }?.let(vm::delete); vm.closeForm()
            }) { Text("Delete character", color = MaterialTheme.colorScheme.error) }
        }
    }
}
