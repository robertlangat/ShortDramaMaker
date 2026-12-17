package com.shortdramamaker.ai.feature.script

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shortdramamaker.ai.core.common.titleCaseFromSnake
import com.shortdramamaker.ai.core.designsystem.ErrorBanner
import com.shortdramamaker.ai.core.designsystem.SdmCard
import com.shortdramamaker.ai.core.model.Catalog
import com.shortdramamaker.ai.core.model.DialogueLine
import com.shortdramamaker.ai.core.model.ScriptScene
import kotlinx.coroutines.launch

@Composable
fun ScriptEditor(ui: WizardUi, vm: CreateWizardViewModel) {
    val script = ui.script ?: return
    var menu by remember { mutableStateOf(false) }
    var showVersions by remember { mutableStateOf(false) }
    var translate by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Your script", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        IconButton(onClick = { showVersions = true }) { Icon(Icons.Outlined.History, contentDescription = "Versions") }
        IconButton(onClick = {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, com.shortdramamaker.ai.core.media.MediaExport.scriptAsText(script))
            }, "Export script"))
        }) { Icon(Icons.Outlined.Share, contentDescription = "Export script as text") }
        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "AI rewrite options") }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            Catalog.rewriteOperations.forEach { (op, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    menu = false
                    if (op == "translate") translate = true else vm.rewrite(op)
                })
            }
        }
    }
    if (ui.validation.isNotEmpty()) ErrorBanner(ui.validation.joinToString("\n"))
    OutlinedTextField(script.title, { v -> vm.editScript { it.copy(title = v) } }, label = { Text("Title") },
        modifier = Modifier.fillMaxWidth())
    OutlinedTextField(script.hook, { v -> vm.editScript { it.copy(hook = v) } }, label = { Text("Opening hook") },
        modifier = Modifier.fillMaxWidth())
    OutlinedTextField(script.summary, { v -> vm.editScript { it.copy(summary = v) } }, label = { Text("Summary") },
        minLines = 2, modifier = Modifier.fillMaxWidth())
    Text("Characters", style = MaterialTheme.typography.titleMedium)
    script.characters.forEach { c ->
        SdmCard { Column { Text(c.name, style = MaterialTheme.typography.titleMedium); Text(c.description); Text(c.personality,
            color = MaterialTheme.colorScheme.onSurfaceVariant) } }
    }
    Text("Scenes · ${"%.0f".format(script.totalDuration)}s total", style = MaterialTheme.typography.titleMedium)
    script.scenes.forEachIndexed { i, scene ->
        SceneEditorCard(
            scene = scene,
            characterNames = script.characters.map { it.name },
            onChange = { updated -> vm.editScript { s -> s.copy(scenes = s.scenes.toMutableList().also { it[i] = updated }) } },
            onRegenerate = { vm.rewrite("regenerate_scene", sceneNumber = scene.number) },
        )
    }
    OutlinedTextField(script.climax, { v -> vm.editScript { it.copy(climax = v) } }, label = { Text("Climax") },
        modifier = Modifier.fillMaxWidth())
    OutlinedTextField(script.ending, { v -> vm.editScript { it.copy(ending = v) } }, label = { Text("Ending") },
        modifier = Modifier.fillMaxWidth())
    OutlinedTextField(script.cliffhanger.orEmpty(), { v -> vm.editScript { it.copy(cliffhanger = v.ifBlank { null }) } },
        label = { Text("Cliffhanger (optional)") }, modifier = Modifier.fillMaxWidth())

    if (showVersions) AlertDialog(
        onDismissRequest = { showVersions = false },
        title = { Text("Script versions") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ui.versions.isEmpty()) Text("No saved versions yet.")
                ui.versions.forEach { v ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Version ${v.version}" + if (v.version == ui.project?.currentScriptVersion) " (current)" else "")
                            Text(v.note.orEmpty(), style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(onClick = { vm.activateVersion(v.version); showVersions = false }) { Text("Use") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showVersions = false }) { Text("Close") } },
    )
    if (translate) AlertDialog(
        onDismissRequest = { translate = false },
        title = { Text("Translate script to") },
        text = {
            Column {
                Catalog.languages.forEach { (code, name) ->
                    TextButton(onClick = { translate = false; scope.launch { vm.rewrite("translate", targetLanguage = code) } }) { Text(name) }
                }
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun SceneEditorCard(
    scene: ScriptScene,
    characterNames: List<String>,
    onChange: (ScriptScene) -> Unit,
    onRegenerate: () -> Unit,
) {
    var cameraMenu by remember { mutableStateOf(false) }
    SdmCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Scene ${scene.number}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onRegenerate) { Icon(Icons.Outlined.Refresh, contentDescription = "Regenerate scene ${scene.number}") }
            }
            OutlinedTextField(scene.description, { onChange(scene.copy(description = it)) }, label = { Text("What happens") },
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(scene.location, { onChange(scene.copy(location = it)) }, label = { Text("Location") },
                modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AssistChip(onClick = { cameraMenu = true }, label = { Text(scene.cameraAngle.titleCaseFromSnake()) })
                DropdownMenu(cameraMenu, onDismissRequest = { cameraMenu = false }) {
                    Catalog.cameraShots.forEach { c ->
                        DropdownMenuItem(text = { Text(c.titleCaseFromSnake()) }, onClick = {
                            cameraMenu = false; onChange(scene.copy(cameraAngle = c))
                        })
                    }
                }
                OutlinedTextField("${scene.durationS}", { v -> v.toDoubleOrNull()?.let { onChange(scene.copy(durationS = it)) } },
                    label = { Text("Seconds") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            scene.dialogue.forEachIndexed { j, line ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(line.line, { v ->
                        onChange(scene.copy(dialogue = scene.dialogue.toMutableList().also { it[j] = line.copy(line = v) }))
                    }, label = { Text("${line.character} · ${line.emotion}") }, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onChange(scene.copy(dialogue = scene.dialogue.filterIndexed { k, _ -> k != j })) }) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Remove line")
                    }
                }
            }
            TextButton(onClick = {
                val speaker = characterNames.firstOrNull() ?: "Narrator"
                onChange(scene.copy(dialogue = scene.dialogue + DialogueLine(speaker, "…")))
            }, modifier = Modifier.padding(0.dp)) {
                Icon(Icons.Outlined.Add, contentDescription = null); Text("Add line")
            }
        }
    }
}
