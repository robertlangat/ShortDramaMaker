package com.shortdramamaker.ai.feature.series

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.common.getOrNull
import com.shortdramamaker.ai.core.designsystem.EmptyState
import com.shortdramamaker.ai.core.designsystem.ErrorBanner
import com.shortdramamaker.ai.core.designsystem.SdmCard
import com.shortdramamaker.ai.core.designsystem.SkeletonList
import com.shortdramamaker.ai.core.designsystem.StatusChip
import com.shortdramamaker.ai.core.domain.EstimateThenStartUseCase
import com.shortdramamaker.ai.core.domain.EstimateThenStartUseCase.Outcome
import com.shortdramamaker.ai.core.domain.GenerationRepository
import com.shortdramamaker.ai.core.domain.ProjectRepository
import com.shortdramamaker.ai.core.model.Project
import com.shortdramamaker.ai.core.model.SequelRequest
import com.shortdramamaker.ai.core.model.Series
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject

val SEQUEL_MODES = listOf(
    "next_episode" to "Generate next episode",
    "alternative_ending" to "Create alternative ending",
    "continue_from_scene" to "Continue from a scene",
    "recap" to "Generate a recap",
    "trailer" to "Create a trailer",
    "new_season" to "Start a new season",
)

data class SeriesUi(
    val series: List<Series> = emptyList(),
    val standalone: List<Project> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val startedJobId: String? = null,
)

@HiltViewModel
class SeriesViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val projects: ProjectRepository,
    private val generation: GenerationRepository,
    private val estimateThenStart: EstimateThenStartUseCase,
) : ViewModel() {
    val preselectedProject: String? = saved["projectId"]
    private val _ui = MutableStateFlow(SeriesUi())
    val ui: StateFlow<SeriesUi> = _ui.asStateFlow()

    init { load() }

    fun load() = viewModelScope.launch {
        val s = projects.series()
        val done = projects.list("completed").getOrNull().orEmpty().filter { it.seriesId == null }
        _ui.update { it.copy(loading = false, series = s.getOrNull().orEmpty(), standalone = done,
            error = (s as? AppResult.Failure)?.error?.message) }
    }

    fun continueStory(projectId: String, mode: String, fromScene: Int?, instructions: String, autoVideo: Boolean) = viewModelScope.launch {
        val req = SequelRequest(projectId, mode, fromScene, instructions, autoVideo)
        when (val out = estimateThenStart(if (autoVideo) "quick_generate" else "sequel", 30.0, projectId) { generation.sequel(req) }) {
            is Outcome.Started -> _ui.update { it.copy(startedJobId = out.job.id) }
            is Outcome.NeedsCredits -> _ui.update { it.copy(error = "Needs ${out.estimate.credits} credits") }
            is Outcome.Failed -> _ui.update { it.copy(error = out.error.message) }
        }
    }

    fun consumeStarted() = _ui.update { it.copy(startedJobId = null) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SeriesScreen(onBack: () -> Unit, onOpenEpisode: (Project) -> Unit, onStarted: (String) -> Unit, vm: SeriesViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var target by remember { mutableStateOf<Project?>(null) }
    LaunchedEffect(ui.startedJobId) { ui.startedJobId?.let { onStarted(it); vm.consumeStarted() } }
    LaunchedEffect(ui.standalone, ui.series) {
        vm.preselectedProject?.let { id ->
            target = ui.standalone.firstOrNull { it.id == id } ?: ui.series.flatMap { it.episodes }.firstOrNull { it.id == id }
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text("Series & episodes") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ui.error?.let { item { ErrorBanner(it, onRetry = { vm.load() }) } }
            if (ui.loading) item { SkeletonList() }
            if (!ui.loading && ui.series.isEmpty() && ui.standalone.isEmpty()) item {
                EmptyState("No stories to continue yet", "Finish a drama first, then come back to make the next episode.")
            }
            items(ui.series, key = { it.id }) { s ->
                SdmCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${s.title} · Season ${s.season}", style = MaterialTheme.typography.titleLarge)
                        val unresolved = runCatching { s.storyBible["unresolved"]!!.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull } }.getOrNull().orEmpty()
                        val chars = runCatching { s.storyBible["characters"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content } }.getOrNull().orEmpty()
                        if (chars.isNotEmpty()) Text("Cast: ${chars.joinToString()}", style = MaterialTheme.typography.bodyMedium)
                        if (unresolved.isNotEmpty()) Text("Open threads: ${unresolved.joinToString("; ")}", style = MaterialTheme.typography.bodyMedium)
                        s.episodes.forEach { e ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text("Ep. ${e.episodeNumber ?: "?"} · ${e.title}", Modifier.weight(1f))
                                StatusChip(e.status)
                                TextButton(onClick = { onOpenEpisode(e) }) { Text("Open") }
                            }
                        }
                        s.episodes.lastOrNull()?.let { last ->
                            OutlinedButton(onClick = { target = last }, modifier = Modifier.fillMaxWidth()) { Text("Continue this series") }
                        }
                    }
                }
            }
            if (ui.standalone.isNotEmpty()) {
                item { Text("Start a series from a finished drama", style = MaterialTheme.typography.titleMedium) }
                items(ui.standalone, key = { it.id }) { p ->
                    SdmCard(onClick = { target = p }) { Text(p.title, style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }
    target?.let { p -> ContinueDialog(p, onDismiss = { target = null }) { mode, scene, instr, auto ->
        vm.continueStory(p.id, mode, scene, instr, auto); target = null
    } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContinueDialog(p: Project, onDismiss: () -> Unit, onGo: (String, Int?, String, Boolean) -> Unit) {
    var mode by remember { mutableStateOf("next_episode") }
    var scene by remember { mutableStateOf("") }
    var instructions by remember { mutableStateOf("") }
    var auto by remember { mutableStateOf(true) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Continue “${p.title}”") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Uses the previous scripts, characters, voices, locations and open plot threads.",
                    style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SEQUEL_MODES.forEach { (k, l) -> androidx.compose.material3.FilterChip(mode == k, { mode = k }, label = { Text(l) }) }
                }
                if (mode == "continue_from_scene") OutlinedTextField(scene, { scene = it.filter(Char::isDigit) }, label = { Text("Scene number") })
                OutlinedTextField(instructions, { instructions = it }, label = { Text("Ideas for what happens (optional)") }, minLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Also generate the video", Modifier.weight(1f)); Switch(auto, { auto = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onGo(mode, scene.toIntOrNull(), instructions, auto) }) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
