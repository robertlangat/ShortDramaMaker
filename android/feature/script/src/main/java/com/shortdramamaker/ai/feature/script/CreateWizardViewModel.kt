package com.shortdramamaker.ai.feature.script

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.common.getOrNull
import com.shortdramamaker.ai.core.domain.DraftRepository
import com.shortdramamaker.ai.core.domain.EstimateThenStartUseCase
import com.shortdramamaker.ai.core.domain.EstimateThenStartUseCase.Outcome
import com.shortdramamaker.ai.core.domain.GenerationRepository
import com.shortdramamaker.ai.core.domain.JobTracker
import com.shortdramamaker.ai.core.domain.LocalDraft
import com.shortdramamaker.ai.core.domain.ProjectRepository
import com.shortdramamaker.ai.core.model.Project
import com.shortdramamaker.ai.core.model.Script
import com.shortdramamaker.ai.core.model.ScriptGenerateRequest
import com.shortdramamaker.ai.core.model.ScriptRewriteRequest
import com.shortdramamaker.ai.core.model.ScriptVersion
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class WizardUi(
    val step: Int = 0,               // 0 idea, 1 genre/style, 2 script, 3 production steps
    val idea: String = "",
    val genre: String = "family_drama",
    val style: String = "cinematic_realistic",
    val durationS: Int = 30,
    val customDuration: String = "",
    val language: String = "en",
    val aspectRatio: String = "9:16",
    val cliffhanger: Boolean = false,
    val projectId: String? = null,
    val project: Project? = null,
    val script: Script? = null,
    val scriptDirty: Boolean = false,
    val validation: List<String> = emptyList(),
    val versions: List<ScriptVersion> = emptyList(),
    val estimate: Int? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

@HiltViewModel
class CreateWizardViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val drafts: DraftRepository,
    private val projects: ProjectRepository,
    private val generation: GenerationRepository,
    private val estimateThenStart: EstimateThenStartUseCase,
) : ViewModel() {
    private val localId: String = saved.get<String>("draftId") ?: UUID.randomUUID().toString()
    private val _ui = MutableStateFlow(WizardUi(
        idea = saved.get<String>("idea").orEmpty(),
        genre = saved.get<String>("genre") ?: "family_drama",
        style = saved.get<String>("style") ?: "cinematic_realistic",
        projectId = saved.get<String>("projectId"),
    ))
    val ui: StateFlow<WizardUi> = _ui.asStateFlow()
    val tracker = JobTracker(viewModelScope, generation)

    init {
        viewModelScope.launch {
            drafts.get(localId)?.let { d ->
                _ui.update { it.copy(idea = d.idea, genre = d.genre, style = d.style, durationS = d.durationS,
                    language = d.language, aspectRatio = d.aspectRatio, script = d.script, step = d.step,
                    projectId = d.remoteId ?: it.projectId) }
            }
            _ui.value.projectId?.let { loadProject(it) }
        }
    }

    // ---- inputs
    fun setIdea(v: String) = _ui.update { it.copy(idea = v, error = null) }
    fun setGenre(v: String) = _ui.update { it.copy(genre = v) }
    fun setStyle(v: String) = _ui.update { it.copy(style = v) }
    fun setDuration(v: Int) = _ui.update { it.copy(durationS = v, customDuration = "") }
    fun setCustomDuration(v: String) = _ui.update { s ->
        val n = v.filter(Char::isDigit).take(3)
        s.copy(customDuration = n, durationS = n.toIntOrNull()?.coerceIn(10, 600) ?: s.durationS)
    }
    fun setLanguage(v: String) = _ui.update { it.copy(language = v) }
    fun setAspect(v: String) = _ui.update { it.copy(aspectRatio = v) }
    fun setCliffhanger(v: Boolean) = _ui.update { it.copy(cliffhanger = v) }
    fun dismissMessage() = _ui.update { it.copy(message = null, error = null) }

    fun goTo(step: Int) {
        _ui.update { it.copy(step = step) }
        autosave()
    }

    fun next() {
        val s = _ui.value
        if (s.step == 0 && s.idea.trim().length < 5) {
            _ui.update { it.copy(error = "Describe your story idea in a sentence or two.") }; return
        }
        goTo((s.step + 1).coerceAtMost(3))
        if (_ui.value.step == 1) refreshEstimate()
    }

    fun back() = goTo((_ui.value.step - 1).coerceAtLeast(0))

    /** Saves progress after every step (offline-capable local draft + server project). */
    private fun autosave() = viewModelScope.launch {
        val s = _ui.value
        drafts.save(LocalDraft(localId, s.projectId, s.script?.title ?: s.idea.take(60), s.idea, s.genre, s.style,
            s.durationS, s.language, s.aspectRatio, s.script, s.step, System.currentTimeMillis(), true))
    }

    private fun refreshEstimate() = viewModelScope.launch {
        generation.estimate("script", _ui.value.durationS.toDouble()).getOrNull()?.let { e ->
            _ui.update { it.copy(estimate = e.credits) }
        }
    }

    fun loadProject(id: String) = viewModelScope.launch {
        when (val r = projects.get(id)) {
            is AppResult.Success -> _ui.update {
                it.copy(project = r.data, projectId = id, script = if (it.scriptDirty) it.script else r.data.script ?: it.script,
                    idea = r.data.idea ?: it.idea)
            }
            is AppResult.Failure -> _ui.update { it.copy(error = r.error.message) }
        }
        projects.scriptVersions(id).getOrNull()?.let { v -> _ui.update { it.copy(versions = v) } }
    }

    fun generateScript() = viewModelScope.launch {
        val s = _ui.value
        _ui.update { it.copy(busy = true, error = null) }
        val req = ScriptGenerateRequest(s.idea.trim(), s.genre, s.style, s.durationS, s.language, s.projectId,
            s.cliffhanger)
        when (val out = estimateThenStart("script", s.durationS.toDouble()) { generation.generateScript(req) }) {
            is Outcome.Started -> {
                _ui.update { it.copy(step = 2, projectId = out.job.projectId) }
                tracker.track(out.job) { done -> onScriptJobDone(done.status, done.error) }
            }
            is Outcome.NeedsCredits -> _ui.update { it.copy(busy = false,
                error = "This needs ${out.estimate.credits} credits; you have ${out.estimate.balance}.") }
            is Outcome.Failed -> _ui.update { it.copy(busy = false, error = out.error.message) }
        }
    }

    private fun onScriptJobDone(status: String, error: String?) {
        _ui.update { it.copy(busy = false, scriptDirty = false,
            error = if (status == "succeeded") null else error ?: "Script generation $status") }
        _ui.value.projectId?.let { loadProject(it) }
        autosave()
    }

    // ---- editing
    fun editScript(transform: (Script) -> Script) = _ui.update { s ->
        val updated = s.script?.let(transform)
        s.copy(script = updated, scriptDirty = true, validation = updated?.validate().orEmpty())
    }

    fun saveScript() = viewModelScope.launch {
        val s = _ui.value
        val script = s.script ?: return@launch
        val errors = script.validate()
        if (errors.isNotEmpty()) { _ui.update { it.copy(validation = errors) }; return@launch }
        autosave()
        val pid = s.projectId ?: run {
            _ui.update { it.copy(message = "Saved on this device. It will sync when you're online.") }
            return@launch
        }
        when (val r = projects.saveScript(pid, script, "edited")) {
            is AppResult.Success -> { _ui.update { it.copy(scriptDirty = false, message = "Saved as version ${r.data.version}") }; loadProject(pid) }
            is AppResult.Failure -> _ui.update { it.copy(error = r.error.message) }
        }
    }

    fun rewrite(operation: String, sceneNumber: Int? = null, instructions: String = "", targetLanguage: String? = null) =
        viewModelScope.launch {
            val pid = _ui.value.projectId ?: return@launch
            _ui.update { it.copy(busy = true, error = null) }
            val req = ScriptRewriteRequest(pid, operation, sceneNumber, instructions, targetLanguage)
            when (val out = estimateThenStart("script_rewrite", 0.0) { generation.rewriteScript(req) }) {
                is Outcome.Started -> tracker.track(out.job) { d -> onScriptJobDone(d.status, d.error) }
                is Outcome.NeedsCredits -> _ui.update { it.copy(busy = false, error = "Not enough credits") }
                is Outcome.Failed -> _ui.update { it.copy(busy = false, error = out.error.message) }
            }
        }

    fun activateVersion(version: Int) = viewModelScope.launch {
        val pid = _ui.value.projectId ?: return@launch
        projects.activateScriptVersion(pid, version)
        _ui.update { it.copy(scriptDirty = false) }
        loadProject(pid)
    }

    fun cancelJob() { tracker.cancel(); _ui.update { it.copy(busy = false) } }
}
