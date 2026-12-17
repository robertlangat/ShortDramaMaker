package com.shortdramamaker.ai.feature.storyboard

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.common.getOrNull
import com.shortdramamaker.ai.core.domain.EstimateThenStartUseCase
import com.shortdramamaker.ai.core.domain.EstimateThenStartUseCase.Outcome
import com.shortdramamaker.ai.core.domain.GenerationRepository
import com.shortdramamaker.ai.core.domain.JobTracker
import com.shortdramamaker.ai.core.domain.ProjectRepository
import com.shortdramamaker.ai.core.model.Character
import com.shortdramamaker.ai.core.model.Project
import com.shortdramamaker.ai.core.model.RegenerateSceneRequest
import com.shortdramamaker.ai.core.model.Scene
import com.shortdramamaker.ai.core.model.SceneInput
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject

data class StoryboardUi(
    val project: Project? = null,
    val scenes: List<Scene> = emptyList(),
    val characters: List<Character> = emptyList(),
    val editing: Scene? = null,
    val previewing: Scene? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val message: String? = null,
)

@HiltViewModel
class StoryboardViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val projects: ProjectRepository,
    private val generation: GenerationRepository,
    private val estimateThenStart: EstimateThenStartUseCase,
) : ViewModel() {
    val projectId: String = checkNotNull(saved["projectId"])
    private val _ui = MutableStateFlow(StoryboardUi())
    val ui: StateFlow<StoryboardUi> = _ui.asStateFlow()
    val tracker = JobTracker(viewModelScope, generation)

    init { load() }

    fun load() = viewModelScope.launch {
        when (val r = projects.get(projectId)) {
            is AppResult.Success -> _ui.update { it.copy(loading = false, project = r.data, scenes = r.data.scenes.sortedBy { s -> s.index }) }
            is AppResult.Failure -> _ui.update { it.copy(loading = false, error = r.error.message) }
        }
        projects.characters(projectId).getOrNull()?.let { c -> _ui.update { it.copy(characters = c) } }
    }

    private fun startJob(op: String, duration: Double, start: suspend () -> AppResult<com.shortdramamaker.ai.core.model.Job>) =
        viewModelScope.launch {
            _ui.update { it.copy(error = null) }
            when (val out = estimateThenStart(op, duration, projectId) { start() }) {
                is Outcome.Started -> tracker.track(out.job) { done ->
                    _ui.update { it.copy(error = if (done.status == "succeeded") null else done.error ?: "Job ${done.status}") }
                    load()
                }
                is Outcome.NeedsCredits -> _ui.update { it.copy(error = "Needs ${out.estimate.credits} credits (you have ${out.estimate.balance}).") }
                is Outcome.Failed -> _ui.update { it.copy(error = out.error.message) }
            }
        }

    fun generateStoryboard() = startJob("storyboard", (_ui.value.project?.targetDurationS ?: 30).toDouble()) {
        generation.generateStoryboard(projectId)
    }
    fun regenerateImage(scene: Scene) = startJob("images", scene.durationS) { generation.generateImages(projectId, listOf(scene.id)) }
    fun generateAllClips() = startJob("videos", _ui.value.scenes.sumOf { it.durationS }) { generation.generateVideos(projectId, null) }

    /** Post-generation shot edit: only the affected scene is regenerated; others are kept. */
    fun applyAndRegenerate(scene: Scene, changes: Map<String, String>, parts: List<String>) =
        startJob("regenerate_scene", scene.durationS) {
            generation.regenerateScene(RegenerateSceneRequest(projectId, scene.id,
                JsonObject(changes.mapValues { JsonPrimitive(it.value) }), parts,
                rerender = _ui.value.project?.finalVideoUrl != null))
        }

    fun startEdit(scene: Scene) = _ui.update { it.copy(editing = scene) }
    fun preview(scene: Scene?) = _ui.update { it.copy(previewing = scene) }
    fun closeEdit() = _ui.update { it.copy(editing = null) }

    fun saveScene(scene: Scene, data: JsonObject, duration: Double) = viewModelScope.launch {
        when (val r = projects.editScene(scene.id, SceneInput(data, duration))) {
            is AppResult.Success -> { closeEdit(); load() }
            is AppResult.Failure -> _ui.update { it.copy(error = r.error.message) }
        }
    }

    /** Persist the edit first, then regenerate only this scene (sequential, no race). */
    fun saveThenRegenerate(scene: Scene, data: JsonObject, duration: Double, parts: List<String>) = viewModelScope.launch {
        when (val r = projects.editScene(scene.id, SceneInput(data, duration))) {
            is AppResult.Success -> { closeEdit(); applyAndRegenerate(r.data, emptyMap(), parts) }
            is AppResult.Failure -> _ui.update { it.copy(error = r.error.message) }
        }
    }

    fun addScene() = viewModelScope.launch {
        val data = JsonObject(mapOf("description" to JsonPrimitive("New scene"), "camera_angle" to JsonPrimitive("medium_shot")))
        projects.addScene(projectId, SceneInput(data, 5.0), null)
        load()
    }
    fun delete(scene: Scene) = viewModelScope.launch { projects.deleteScene(scene.id); load() }
    fun duplicate(scene: Scene) = viewModelScope.launch { projects.duplicateScene(scene.id); load() }

    /** Optimistic local move during drag; persisted on drop. */
    fun move(from: Int, to: Int) = _ui.update { s ->
        if (from !in s.scenes.indices || to !in s.scenes.indices) s
        else s.copy(scenes = s.scenes.toMutableList().apply { add(to, removeAt(from)) })
    }
    fun commitOrder() = viewModelScope.launch {
        when (val r = projects.reorderScenes(projectId, _ui.value.scenes.map { it.id })) {
            is AppResult.Success -> _ui.update { it.copy(scenes = r.data.sortedBy { s -> s.index }) }
            is AppResult.Failure -> { _ui.update { it.copy(error = r.error.message) }; load() }
        }
    }
}
