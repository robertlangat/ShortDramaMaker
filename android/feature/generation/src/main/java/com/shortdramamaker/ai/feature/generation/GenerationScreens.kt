package com.shortdramamaker.ai.feature.generation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.shortdramamaker.ai.core.common.formatDuration
import com.shortdramamaker.ai.core.common.titleCaseFromSnake
import com.shortdramamaker.ai.core.designsystem.CinematicLoader
import com.shortdramamaker.ai.core.designsystem.DemoBadge
import com.shortdramamaker.ai.core.designsystem.ErrorBanner
import com.shortdramamaker.ai.core.designsystem.GradientButton
import com.shortdramamaker.ai.core.designsystem.JobProgressPanel
import com.shortdramamaker.ai.core.designsystem.SdmCard
import com.shortdramamaker.ai.core.designsystem.StageView
import com.shortdramamaker.ai.core.designsystem.StyleThumbnail
import com.shortdramamaker.ai.core.media.VideoPlayer
import com.shortdramamaker.ai.core.model.Catalog
import com.shortdramamaker.ai.core.model.CreateMode

@Composable
private fun Screen(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(title) }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickGenerateScreen(onBack: () -> Unit, onStarted: (String) -> Unit, vm: QuickGenerateViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(ui.startedJobId) { ui.startedJobId?.let { onStarted(it); vm.consumeStarted() } }
    val animationOnly = ui.mode == CreateMode.ANIMATION
    val styles = if (animationOnly) Catalog.styles.filter { "cartoon" in it || "anime" in it || "animation" in it || it in setOf("clay", "stop_motion", "comic_book", "watercolour") }
    else Catalog.styles
    Screen(ui.mode.label, onBack) {
        Text(ui.mode.description, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ui.error?.let { ErrorBanner(it) }
        OutlinedTextField(ui.idea, { v -> vm.update { it.copy(idea = v, error = null) } }, minLines = if (ui.mode == CreateMode.SCRIPT_TO_VIDEO) 10 else 4,
            label = { Text(when (ui.mode) { CreateMode.SCRIPT_TO_VIDEO -> "Paste your script"; CreateMode.TEXT_TO_VIDEO -> "Describe the video"; else -> "Story idea" }) },
            modifier = Modifier.fillMaxWidth())
        Text("Genre", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Catalog.genres.forEach { g -> FilterChip(ui.genre == g, { vm.update { it.copy(genre = g) } }, label = { Text(g.titleCaseFromSnake()) }) }
        }
        Text("Style", style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(styles) { s -> StyleThumbnail(s, s.titleCaseFromSnake(), Modifier.width(104.dp).aspectRatio(0.75f)
                .clickable { vm.update { it.copy(style = s) } }, selected = ui.style == s) }
        }
        Text("Length", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Catalog.durations.forEach { d -> FilterChip(ui.durationS == d, { vm.update { it.copy(durationS = d) } }, label = { Text(formatDuration(d.toDouble())) }) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Catalog.aspectRatios.forEach { a -> FilterChip(ui.aspectRatio == a, { vm.update { it.copy(aspectRatio = a) } }, label = { Text(a) }) }
        }
        ToggleRow("Background music", ui.music) { v -> vm.update { it.copy(music = v) } }
        ToggleRow("Subtitles", ui.subtitles) { v -> vm.update { it.copy(subtitles = v) } }
        GradientButton("Generate my drama" + (ui.estimate?.let { " · $it credits" } ?: ""), onClick = vm::start,
            enabled = !ui.busy, icon = Icons.Outlined.AutoAwesome, modifier = Modifier.fillMaxWidth())
        Text("Videos are AI-generated and labelled as such. Generation keeps running if you close the app.",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ToggleRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked, onChange, enabled = enabled)
    }
}

@Composable
fun GenerationProgressScreen(
    onBack: () -> Unit,
    onOpenProject: (String) -> Unit,
    onOpenEditor: (String) -> Unit,
    onExport: (String) -> Unit,
    vm: GenerationProgressViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val job = ui.job
    Screen("Your drama", onBack) {
        ui.error?.let { ErrorBanner(it) }
        when {
            job == null -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CinematicLoader() }
            !job.isTerminal -> JobProgressPanel("Creating your drama", job.stages.map { StageView(it.label, it.status, it.progress) },
                job.progress, job.demo, onCancel = vm::cancel)
            job.status == "succeeded" -> {
                if (job.demo) DemoBadge()
                ui.project?.finalVideoUrl?.let { VideoPlayer(it, Modifier.fillMaxWidth().aspectRatio(9f / 16f).clip(RoundedCornerShape(20.dp)), autoPlay = true) }
                Text(ui.project?.title ?: "Ready!", style = MaterialTheme.typography.headlineSmall)
                job.projectId?.let { pid ->
                    GradientButton("Export & share", onClick = { onExport(pid) }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { onOpenEditor(pid) }, modifier = Modifier.fillMaxWidth()) { Text("Edit video") }
                    OutlinedButton(onClick = { onOpenProject(pid) }, modifier = Modifier.fillMaxWidth()) { Text("Open storyboard") }
                }
            }
            else -> {
                ErrorBanner(job.error ?: "Generation ${job.status}.")
                if (job.creditsRefunded) Text("Your credits were refunded.", color = MaterialTheme.colorScheme.tertiary)
                job.projectId?.let { pid -> OutlinedButton(onClick = { onOpenProject(pid) }, modifier = Modifier.fillMaxWidth()) { Text("Open project") } }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoToDramaScreen(onBack: () -> Unit, onStarted: (String) -> Unit, vm: PhotoToDramaViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(ui.startedJobId) { ui.startedJobId?.let { onStarted(it); vm.consumeStarted() } }
    Screen(if (vm.imageToVideo) "Image to Video" else "Photo to Drama", onBack) {
        ui.error?.let { ErrorBanner(it) }
        if (!vm.imageToVideo) {
            Text("1. Pick a template", style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(ui.templates, key = { it.id }) { t ->
                    FilterChip(ui.template?.id == t.id, { vm.selectTemplate(t) }, label = { Text(t.title) })
                }
            }
        }
        Text(if (vm.imageToVideo) "1. Choose a photo" else "2. Add a photo for each character", style = MaterialTheme.typography.titleMedium)
        ui.cast.forEachIndexed { i, c ->
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> vm.setPhoto(i, uri) }
            val context = androidx.compose.ui.platform.LocalContext.current
            val cameraUri = androidx.compose.runtime.remember(i) {
                val f = java.io.File(java.io.File(context.cacheDir, "uploads").apply { mkdirs() }, "camera_$i.jpg")
                androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", f)
            }
            // No CAMERA permission is declared, so the system camera app handles capture.
            val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) vm.setPhoto(i, cameraUri) }
            SdmCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(84.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        contentAlignment = Alignment.Center) {
                        if (c.photoUri != null) AsyncImage(c.photoUri, contentDescription = "Photo for ${c.name}",
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Icon(Icons.Outlined.AddAPhoto, contentDescription = "Add photo for ${c.name}")
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        OutlinedTextField(c.name, { vm.setName(i, it) }, label = { Text("Character name") }, singleLine = true)
                        androidx.compose.material3.TextButton(onClick = { camera.launch(cameraUri) }) { Text("Take a photo") }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("female_warm" to "Warm female", "male_deep" to "Deep male", "narrator_neutral" to "Neutral").forEach { (id, label) ->
                                FilterChip(c.voiceId == id, { vm.setVoice(i, id) }, label = { Text(label) })
                            }
                        }
                    }
                }
            }
        }
        if (vm.imageToVideo) OutlinedTextField(ui.prompt, { v -> vm.update { it.copy(prompt = v) } }, label = { Text("What should happen?") },
            minLines = 2, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(ui.background, { v -> vm.update { it.copy(background = v) } }, label = { Text("Background / setting (optional)") },
            modifier = Modifier.fillMaxWidth())
        if (!vm.imageToVideo) OutlinedTextField(ui.dialogue, { v -> vm.update { it.copy(dialogue = v) } },
            label = { Text("Dialogue (optional — AI writes it if empty)") }, minLines = 3, modifier = Modifier.fillMaxWidth())
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(Catalog.styles) { s -> StyleThumbnail(s, s.titleCaseFromSnake(), Modifier.width(96.dp).aspectRatio(0.75f)
                .clickable { vm.update { it.copy(style = s) } }, selected = ui.style == s) }
        }
        SdmCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(ui.consent, { v -> vm.update { it.copy(consent = v) } })
                Text("Everyone in these photos is me or has given permission. I won't use this to impersonate, harass or mislead anyone, and I won't upload photos of children without their guardian's consent.",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        ui.status?.takeIf { ui.busy }?.let { Text(it) }
        GradientButton("Generate video", onClick = vm::generate, enabled = !ui.busy && ui.consent, modifier = Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioToVideoScreen(onBack: () -> Unit, onStarted: (String) -> Unit, vm: AudioToVideoViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val job by vm.tracker.job.collectAsStateWithLifecycle()
    LaunchedEffect(ui.startedJobId) { ui.startedJobId?.let { onStarted(it); vm.consumeStarted() } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::pick) }
    Screen("Audio to Video", onBack) {
        Text("Upload an MP3, WAV, M4A or AAC recording. We'll transcribe it, build matching scenes and sync mouths to the words.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        ui.error?.let { ErrorBanner(it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(ui.rightsConfirmed, { v -> vm.update { it.copy(rightsConfirmed = v) } })
            Text("I own this recording or have permission to use it, including everyone's voice in it.")
        }
        OutlinedButton(onClick = { picker.launch(arrayOf("audio/mpeg", "audio/wav", "audio/x-wav", "audio/mp4", "audio/aac", "audio/*")) },
            enabled = ui.rightsConfirmed && !ui.busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Icon(Icons.Outlined.AudioFile, null); Text("  " + (ui.fileName ?: "Choose audio file"))
        }
        if (ui.uploadKey != null) {
            ToggleRow("Keep Original Audio (never replaced, rewritten or sped up)", ui.keepOriginalAudio) { v -> vm.update { it.copy(keepOriginalAudio = v) } }
            ToggleRow("Subtitles", ui.subtitles) { v -> vm.update { it.copy(subtitles = v) } }
            ToggleRow("Background music", ui.music, enabled = !ui.keepOriginalAudio) { v -> vm.update { it.copy(music = v) } }
            ToggleRow("Sound effects", ui.soundEffects, enabled = !ui.keepOriginalAudio) { v -> vm.update { it.copy(soundEffects = v) } }
            ToggleRow("AI-generated voices", ui.aiVoices, enabled = !ui.keepOriginalAudio) { v -> vm.update { it.copy(aiVoices = v) } }
            Text("Lip-sync timing: ${ui.lipsyncOffsetMs} ms", style = MaterialTheme.typography.titleMedium)
            Slider(ui.lipsyncOffsetMs.toFloat(), { v -> vm.update { it.copy(lipsyncOffsetMs = v.toInt()) } }, valueRange = -500f..500f, steps = 19)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Catalog.aspectRatios.forEach { a -> FilterChip(ui.aspectRatio == a, { vm.update { it.copy(aspectRatio = a) } }, label = { Text(a) }) }
            }
            OutlinedButton(onClick = vm::transcribe, modifier = Modifier.fillMaxWidth()) { Text("Detect speakers (optional)") }
            job?.takeIf { !it.isTerminal }?.let { j -> JobProgressPanel("Transcribing", j.stages.map { StageView(it.label, it.status, it.progress) }, j.progress, j.demo, footer = null) }
            ui.transcriptPreview?.let { SdmCard { Text(it, style = MaterialTheme.typography.bodyMedium) } }
            ui.speakers.forEach { sp ->
                Text("Who is $sp?", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ui.library.forEach { c -> FilterChip(ui.assignments[sp] == c.id, { vm.assign(sp, c.id) }, label = { Text(c.name) }) }
                }
            }
            GradientButton("Generate video", onClick = vm::generate, enabled = !ui.busy, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun ProductionJobScreen(onBack: () -> Unit, onNext: (String) -> Unit, vm: ProductionJobViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val job by vm.tracker.job.collectAsStateWithLifecycle()
    val voices = ui.kind == "voices"
    Screen(if (voices) "Voices & music" else "Generate video clips", onBack) {
        ui.error?.let { ErrorBanner(it) }
        if (voices) {
            Text("Choose a voice for each character, then voice every line of dialogue.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            ui.characters.forEach { c ->
                SdmCard {
                    Column {
                        Text(c.name, style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("female_warm", "male_deep", "narrator_neutral").forEach { v ->
                                FilterChip(c.voiceId == v, { vm.setVoice(c, v) }, label = { Text(v.titleCaseFromSnake()) })
                            }
                        }
                    }
                }
            }
            Text("Background music is chosen at export; you can also add your own track in the editor.",
                style = MaterialTheme.typography.labelMedium)
        } else {
            Text("${ui.project?.scenes?.size ?: 0} scenes · each becomes a clip. Unchanged scenes are skipped.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val j = job
        if (j != null && !j.isTerminal) JobProgressPanel(if (voices) "Creating voices" else "Generating scenes",
            j.stages.map { StageView(it.label, it.status, it.progress) }, j.progress, j.demo, onCancel = { vm.tracker.cancel() })
        else if (j?.status == "succeeded") {
            Text("Done!", style = MaterialTheme.typography.titleLarge)
            GradientButton("Continue", onClick = { onNext(vm.projectId) }, modifier = Modifier.fillMaxWidth())
        } else GradientButton((if (voices) "Generate voices" else "Generate clips") + (ui.estimate?.let { " · $it credits" } ?: ""),
            onClick = vm::start, modifier = Modifier.fillMaxWidth())
    }
}
