package com.shortdramamaker.ai.feature.editor

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.domain.EstimateThenStartUseCase
import com.shortdramamaker.ai.core.domain.EstimateThenStartUseCase.Outcome
import com.shortdramamaker.ai.core.domain.GenerationRepository
import com.shortdramamaker.ai.core.domain.JobTracker
import com.shortdramamaker.ai.core.domain.ProjectRepository
import com.shortdramamaker.ai.core.media.UriFiles
import com.shortdramamaker.ai.core.model.ExportSettings
import com.shortdramamaker.ai.core.model.Project
import com.shortdramamaker.ai.core.model.ProjectPatch
import com.shortdramamaker.ai.core.model.RenderRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.util.UUID
import javax.inject.Inject

data class EditorUi(
    val project: Project? = null,
    val timeline: Timeline = Timeline(),
    val selected: Int = 0,
    val export: ExportSettings = ExportSettings(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
    val renderedJobId: String? = null,
)

@HiltViewModel
class EditorViewModel @Inject constructor(
    saved: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val projects: ProjectRepository,
    private val generation: GenerationRepository,
    private val estimateThenStart: EstimateThenStartUseCase,
) : ViewModel() {
    val projectId: String = checkNotNull(saved["projectId"])
    private val json = Json { ignoreUnknownKeys = true }
    private var history = History(Timeline())
    private val _ui = MutableStateFlow(EditorUi())
    val ui: StateFlow<EditorUi> = _ui.asStateFlow()
    val tracker = JobTracker(viewModelScope, generation)

    init { load() }

    fun load() = viewModelScope.launch {
        when (val r = projects.get(projectId)) {
            is AppResult.Success -> {
                val p = r.data
                val saved = p.settings["timeline"]?.let { runCatching { json.decodeFromJsonElement(Timeline.serializer(), it) }.getOrNull() }
                val byScene = p.scenes.associateBy { it.id }
                val clips = (saved?.clips?.takeIf { it.isNotEmpty() } ?: p.scenes.sortedBy { it.index }.map { s ->
                    TimelineClip(UUID.randomUUID().toString(), sceneId = s.id, duration = s.durationS)
                }).map { c ->
                    val s = c.sceneId?.let(byScene::get)
                    c.copy(previewUrl = s?.videoUrl, sourceDuration = s?.durationS ?: c.duration,
                        label = s?.let { "Scene ${it.index + 1}" } ?: "Clip")
                }
                val tl = (saved ?: Timeline()).copy(clips = clips)
                history = History(tl)
                _ui.update { it.copy(loading = false, project = p, timeline = tl) }
            }
            is AppResult.Failure -> _ui.update { it.copy(loading = false, error = r.error.message) }
        }
    }

    private fun commit(next: Timeline) {
        history.push(next)
        _ui.update { it.copy(timeline = next, canUndo = history.canUndo, canRedo = history.canRedo,
            selected = it.selected.coerceIn(0, (next.clips.size - 1).coerceAtLeast(0))) }
    }

    fun select(i: Int) = _ui.update { it.copy(selected = i) }
    fun undo() { val t = history.undo(); _ui.update { it.copy(timeline = t, canUndo = history.canUndo, canRedo = history.canRedo) } }
    fun redo() { val t = history.redo(); _ui.update { it.copy(timeline = t, canUndo = history.canUndo, canRedo = history.canRedo) } }

    fun editSelected(t: (TimelineClip) -> TimelineClip) {
        val s = _ui.value
        val clip = s.timeline.clips.getOrNull(s.selected) ?: return
        commit(s.timeline.copy(clips = s.timeline.clips.toMutableList().also { it[s.selected] = t(clip) }))
    }

    fun trim(start: Double, duration: Double) = editSelected { c ->
        val maxDur = (c.sourceDuration - start).coerceAtLeast(0.5)
        c.copy(trimStart = start.coerceIn(0.0, c.sourceDuration - 0.5), duration = duration.coerceIn(0.5, maxDur))
    }
    fun split(at: Double) = commit(_ui.value.timeline.split(_ui.value.selected, at, UUID.randomUUID().toString()))
    fun duplicate() {
        val s = _ui.value
        val c = s.timeline.clips.getOrNull(s.selected) ?: return
        commit(s.timeline.copy(clips = s.timeline.clips.toMutableList().apply { add(s.selected + 1, c.copy(uid = UUID.randomUUID().toString())) }))
    }
    fun delete() {
        val s = _ui.value
        if (s.timeline.clips.size <= 1) { _ui.update { it.copy(error = "A video needs at least one clip") }; return }
        commit(s.timeline.copy(clips = s.timeline.clips.filterIndexed { i, _ -> i != s.selected }))
    }
    fun move(delta: Int) {
        val s = _ui.value
        val to = s.selected + delta
        commit(s.timeline.move(s.selected, to))
        if (to in s.timeline.clips.indices) select(to)
    }
    fun addText(text: String, start: Double, end: Double) = commit(_ui.value.timeline.let {
        it.copy(textOverlays = it.textOverlays + TextOverlay(start, end.coerceAtLeast(start + 0.5), text))
    })
    fun removeText(i: Int) = commit(_ui.value.timeline.let { it.copy(textOverlays = it.textOverlays.filterIndexed { j, _ -> j != i }) })
    fun setExport(t: (ExportSettings) -> ExportSettings) = _ui.update { it.copy(export = t(it.export)) }

    fun pickMusic(uri: Uri) = uploadAsset(uri, "music") { key -> commit(_ui.value.timeline.copy(musicKey = key)) }
    fun pickLogo(uri: Uri) = uploadAsset(uri, "logo") { key -> commit(_ui.value.timeline.copy(logoKey = key)) }

    private fun uploadAsset(uri: Uri, purpose: String, onKey: (String) -> Unit) = viewModelScope.launch {
        _ui.update { it.copy(busy = true, error = null) }
        val (file, mime) = runCatching { UriFiles.copyToCache(context, uri) }.getOrElse {
            _ui.update { it.copy(busy = false, error = "Couldn't read that file") }; return@launch
        }
        when (val r = projects.upload(file, mime, false, false, rightsConfirmed = true, purpose = purpose)) {
            is AppResult.Success -> onKey(r.data.key)
            is AppResult.Failure -> _ui.update { it.copy(error = r.error.message) }
        }
        file.delete()
        _ui.update { it.copy(busy = false) }
    }

    private fun timelineJson(): JsonObject = json.encodeToJsonElement(Timeline.serializer(), _ui.value.timeline).jsonObject

    /** Saves the edit list (non-destructive) and asks the server to render a new version. */
    fun render() = viewModelScope.launch {
        _ui.update { it.copy(busy = true, error = null) }
        val tl = timelineJson()
        projects.patch(projectId, ProjectPatch(settings = JsonObject(mapOf("timeline" to tl))))
        val req = RenderRequest(projectId, _ui.value.export, tl)
        when (val out = estimateThenStart("render", _ui.value.timeline.totalDuration, projectId) { generation.render(req) }) {
            is Outcome.Started -> { _ui.update { it.copy(busy = false, renderedJobId = out.job.id) }; tracker.track(out.job) { load() } }
            is Outcome.NeedsCredits -> _ui.update { it.copy(busy = false, error = "Rendering needs ${out.estimate.credits} credits") }
            is Outcome.Failed -> _ui.update { it.copy(busy = false, error = out.error.message) }
        }
    }
}
