package com.shortdramamaker.ai.feature.script

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shortdramamaker.ai.core.common.formatDuration
import com.shortdramamaker.ai.core.common.titleCaseFromSnake
import com.shortdramamaker.ai.core.designsystem.ErrorBanner
import com.shortdramamaker.ai.core.designsystem.GradientButton
import com.shortdramamaker.ai.core.designsystem.JobProgressPanel
import com.shortdramamaker.ai.core.designsystem.SdmCard
import com.shortdramamaker.ai.core.designsystem.SdmColors
import com.shortdramamaker.ai.core.designsystem.StageView
import com.shortdramamaker.ai.core.designsystem.StyleThumbnail
import com.shortdramamaker.ai.core.model.Catalog

/** Destinations for production steps 4-10, wired by the app's navigation. */
data class ProductionActions(
    val characters: (projectId: String) -> Unit,
    val storyboard: (projectId: String) -> Unit,
    val generateClips: (projectId: String) -> Unit,
    val voicesAndMusic: (projectId: String) -> Unit,
    val editor: (projectId: String) -> Unit,
    val export: (projectId: String) -> Unit,
)

private val STEP_TITLES = listOf("Story idea", "Genre & style", "Script", "Produce")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateWizardScreen(onBack: () -> Unit, actions: ProductionActions, vm: CreateWizardViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val job by vm.tracker.job.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(ui.message) { ui.message?.let { snack.showSnackbar(it); vm.dismissMessage() } }
    BackHandler(enabled = ui.step > 0) { vm.back() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Step ${ui.step + 1} of 4 · ${STEP_TITLES[ui.step]}") },
                navigationIcon = {
                    IconButton(onClick = { if (ui.step > 0) vm.back() else onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding()) {
            LinearProgressIndicator(progress = { (ui.step + 1) / 4f }, modifier = Modifier.fillMaxWidth())
            AnimatedContent(ui.step, transitionSpec = {
                (slideInHorizontally { it / 3 } + fadeIn()).togetherWith(fadeOut())
            }, label = "wizard", modifier = Modifier.weight(1f)) { step ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    ui.error?.let { ErrorBanner(it) }
                    when (step) {
                        0 -> IdeaStep(ui.idea, vm::setIdea)
                        1 -> StyleStep(ui, vm)
                        2 -> {
                            val j = job
                            if (j != null && !j.isTerminal) {
                                JobProgressPanel("Writing your story", j.stages.map { StageView(it.label, it.status, it.progress) },
                                    j.progress, j.demo, onCancel = vm::cancelJob)
                            } else if (ui.script != null) {
                                ScriptEditor(ui, vm)
                            } else {
                                Text("No script yet.")
                                GradientButton("Generate script", onClick = vm::generateScript, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        else -> ProductionStep(ui, actions)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                when (ui.step) {
                    0 -> GradientButton("Next", onClick = vm::next, modifier = Modifier.weight(1f))
                    1 -> GradientButton(
                        "Generate script" + (ui.estimate?.let { " · $it credits" } ?: ""),
                        onClick = vm::generateScript, enabled = !ui.busy, icon = Icons.Outlined.AutoAwesome,
                        modifier = Modifier.weight(1f),
                    )
                    2 -> {
                        if (ui.scriptDirty) OutlinedButton(onClick = vm::saveScript, modifier = Modifier.weight(1f).height(52.dp)) { Text("Save edits") }
                        GradientButton("Continue", onClick = vm::next, enabled = ui.script != null && !ui.busy &&
                            ui.validation.isEmpty(), modifier = Modifier.weight(1f))
                    }
                    else -> {}
                }
            }
        }
    }
}

@Composable
private fun IdeaStep(idea: String, onIdea: (String) -> Unit) {
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val text = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (text != null) onIdea(if (idea.isBlank()) text else "$idea $text")
        }
    }
    Text("What's your story?", style = MaterialTheme.typography.headlineSmall)
    Text("One or two sentences is enough. Type it or tap the mic.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(
        value = idea, onValueChange = onIdea, minLines = 5, modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("A wealthy businessman pretends to be a poor security guard to discover whether his girlfriend truly loves him.") },
        trailingIcon = {
            IconButton(onClick = {
                speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Tell me your story idea")
                })
            }) { Icon(Icons.Outlined.Mic, contentDescription = "Speak your idea") }
        },
    )
    Text("Ideas to try", style = MaterialTheme.typography.titleMedium)
    listOf(
        "Two rival chefs are forced to cook a wedding feast together.",
        "A village girl secretly wins a national coding competition.",
        "A taxi driver realises his passenger is his long-lost brother.",
    ).forEach { s -> SdmCard(onClick = { onIdea(s) }) { Text(s) } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StyleStep(ui: WizardUi, vm: CreateWizardViewModel) {
    Text("Genre", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Catalog.genres.forEach { g -> FilterChip(ui.genre == g, onClick = { vm.setGenre(g) }, label = { Text(g.titleCaseFromSnake()) }) }
    }
    Text("Visual style", style = MaterialTheme.typography.titleMedium)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(Catalog.styles) { s ->
            StyleThumbnail(s, s.titleCaseFromSnake(), Modifier.width(110.dp).aspectRatio(0.75f).clickable { vm.setStyle(s) },
                selected = ui.style == s)
        }
    }
    Text("Length", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Catalog.durations.forEach { d -> FilterChip(ui.durationS == d && ui.customDuration.isEmpty(), onClick = { vm.setDuration(d) },
            label = { Text(formatDuration(d.toDouble())) }) }
    }
    OutlinedTextField(ui.customDuration, vm::setCustomDuration, label = { Text("Custom (seconds, 10–600)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
    if (ui.durationS > 60) Text("Longer videos are produced as several short clips joined into one drama.",
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("Language", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Catalog.languages.forEach { (code, name) -> FilterChip(ui.language == code, onClick = { vm.setLanguage(code) }, label = { Text(name) }) }
    }
    Text("Format", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Catalog.aspectRatios.forEach { a -> FilterChip(ui.aspectRatio == a, onClick = { vm.setAspect(a) }, label = { Text(a) }) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("End on a cliffhanger", modifier = Modifier.weight(1f))
        Switch(ui.cliffhanger, vm::setCliffhanger)
    }
}

@Composable
private fun ProductionStep(ui: WizardUi, actions: ProductionActions) {
    val pid = ui.projectId ?: return Text("Generate a script first.")
    val p = ui.project
    val hasScenes = (p?.sceneCount ?: 0) > 0
    val allClips = p?.scenes?.isNotEmpty() == true && p.scenes.all { it.videoUrl != null }
    data class Row4(val n: Int, val title: String, val body: String, val done: Boolean, val action: () -> Unit)
    val rows = listOf(
        Row4(4, "Characters", "Create or choose characters and lock their look and voice.", (p?.characterIds?.size ?: 0) > 0) { actions.characters(pid) },
        Row4(5, "Storyboard", "Turn the script into illustrated scenes.", hasScenes) { actions.storyboard(pid) },
        Row4(6, "Review scenes", "Edit, reorder or regenerate any scene.", hasScenes) { actions.storyboard(pid) },
        Row4(7, "Generate video clips", "Generate a clip for every scene.", allClips) { actions.generateClips(pid) },
        Row4(8, "Voices & music", "Give each character a voice and add background music.", false) { actions.voicesAndMusic(pid) },
        Row4(9, "Preview & edit", "Trim, caption and polish in the editor.", p?.finalVideoUrl != null) { actions.editor(pid) },
        Row4(10, "Export & share", "Export for TikTok, Reels, Shorts and more.", false) { actions.export(pid) },
    )
    Text(ui.script?.title ?: "Your drama", style = MaterialTheme.typography.headlineSmall)
    Text("Your progress is saved after every step.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    rows.forEach { r ->
        SdmCard(onClick = r.action) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${r.n}", style = MaterialTheme.typography.titleLarge, color = SdmColors.ElectricPurple,
                    modifier = Modifier.width(36.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.title, style = MaterialTheme.typography.titleMedium)
                    Text(r.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (r.done) Icon(Icons.Outlined.CheckCircle, contentDescription = "Done", tint = SdmColors.Success)
            }
        }
    }
    Spacer(Modifier.heightIn(min = 24.dp))
}

