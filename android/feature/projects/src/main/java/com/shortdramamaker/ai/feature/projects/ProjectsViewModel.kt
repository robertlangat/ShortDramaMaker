package com.shortdramamaker.ai.feature.projects

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shortdramamaker.ai.core.common.AppError
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.common.getOrNull
import com.shortdramamaker.ai.core.domain.DraftRepository
import com.shortdramamaker.ai.core.domain.LocalDraft
import com.shortdramamaker.ai.core.domain.ProjectRepository
import com.shortdramamaker.ai.core.media.MediaExport
import com.shortdramamaker.ai.core.media.ShareTarget
import com.shortdramamaker.ai.core.model.Project
import com.shortdramamaker.ai.core.model.ProjectPatch
import com.shortdramamaker.ai.core.model.ProjectVersion
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

val FILTERS = listOf("all" to "All", "drafts" to "Drafts", "completed" to "Completed", "generating" to "Generating",
    "failed" to "Failed", "favourites" to "Favourites", "series" to "Series", "deleted" to "Recently deleted")

data class ProjectsUi(
    val filter: String = "all",
    val query: String = "",
    val sort: String = "updated",
    val items: List<Project> = emptyList(),
    val localDrafts: List<LocalDraft> = emptyList(),
    val offline: Boolean = false,
    val loading: Boolean = true,
    val error: String? = null,
)

@HiltViewModel
class ProjectsViewModel @Inject constructor(
    private val repo: ProjectRepository,
    private val drafts: DraftRepository,
) : ViewModel() {
    private val _ui = MutableStateFlow(ProjectsUi())
    val ui: StateFlow<ProjectsUi> = _ui.asStateFlow()

    init {
        load()
        viewModelScope.launch { drafts.observe().collect { d -> _ui.update { it.copy(localDrafts = d.filter { x -> x.remoteId == null }) } } }
    }

    fun setFilter(f: String) { _ui.update { it.copy(filter = f) }; load() }
    fun setQuery(q: String) { _ui.update { it.copy(query = q) }; load() }
    fun setSort(s: String) { _ui.update { it.copy(sort = s) }; load() }

    fun load() = viewModelScope.launch {
        val s = _ui.value
        _ui.update { it.copy(loading = true, error = null) }
        when (val r = repo.list(s.filter, s.query.ifBlank { null }, s.sort)) {
            is AppResult.Success -> _ui.update { it.copy(loading = false, items = r.data, offline = false) }
            is AppResult.Failure -> if (r.error is AppError.Offline) {
                val cached = repo.observeCached().first()
                _ui.update { it.copy(loading = false, items = cached, offline = true) }
            } else _ui.update { it.copy(loading = false, error = r.error.message) }
        }
        drafts.sync()
    }

    fun rename(p: Project, title: String) = act { repo.patch(p.id, ProjectPatch(title = title)) }
    fun favourite(p: Project) = act { repo.patch(p.id, ProjectPatch(isFavorite = !p.isFavorite)) }
    fun duplicate(p: Project) = act { repo.duplicate(p.id) }
    fun delete(p: Project) = act { repo.delete(p.id, permanent = p.deletedAt != null) }
    fun restore(p: Project) = act { repo.restore(p.id) }
    fun deleteDraft(d: LocalDraft) = viewModelScope.launch { drafts.delete(d.localId) }

    private fun act(block: suspend () -> AppResult<*>) = viewModelScope.launch {
        (block() as? AppResult.Failure)?.let { f -> _ui.update { it.copy(error = f.error.message) } }
        load()
    }
}

data class ExportUi(
    val project: Project? = null,
    val versions: List<ProjectVersion> = emptyList(),
    val working: String? = null,
    val message: String? = null,
    val error: String? = null,
)

@HiltViewModel
class ExportViewModel @Inject constructor(
    saved: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val repo: ProjectRepository,
) : ViewModel() {
    val projectId: String = checkNotNull(saved["projectId"])
    private val _ui = MutableStateFlow(ExportUi())
    val ui: StateFlow<ExportUi> = _ui.asStateFlow()

    init { load() }

    fun load() = viewModelScope.launch {
        repo.get(projectId).getOrNull()?.let { p -> _ui.update { it.copy(project = p) } }
        repo.versions(projectId).getOrNull()?.let { v -> _ui.update { it.copy(versions = v) } }
    }

    private suspend fun videoFile(): File? {
        val url = _ui.value.project?.finalVideoUrl ?: run { _ui.update { it.copy(error = "Render the video first") }; return null }
        return runCatching { MediaExport.download(context, url, "drama_${projectId.take(8)}.mp4") }
            .onFailure { _ui.update { it.copy(error = "Download failed — check your connection") } }.getOrNull()
    }

    private fun work(label: String, block: suspend () -> Unit) = viewModelScope.launch {
        _ui.update { it.copy(working = label, error = null, message = null) }
        runCatching { block() }.onFailure { e -> _ui.update { it.copy(error = e.message ?: "Something went wrong") } }
        _ui.update { it.copy(working = null) }
    }

    fun saveToGallery() = work("Saving to gallery…") {
        val f = videoFile() ?: return@work
        MediaExport.saveToGallery(context, f)
        _ui.update { it.copy(message = "Saved to Movies/ShortDramaMaker") }
    }

    fun share(target: ShareTarget) = work("Preparing…") {
        val f = videoFile() ?: return@work
        MediaExport.share(context, f, target, caption = "${_ui.value.project?.title.orEmpty()} #AIgenerated")
    }

    fun exportSubtitles() = work("Exporting subtitles…") {
        val url = _ui.value.versions.firstOrNull()?.srtUrl ?: run { _ui.update { it.copy(error = "No subtitles for this version") }; return@work }
        MediaExport.share(context, MediaExport.download(context, url, "subtitles.srt"), ShareTarget.SYSTEM, mime = "application/x-subrip")
    }

    fun exportAudio() = work("Exporting audio…") {
        val url = _ui.value.versions.firstOrNull()?.audioUrl ?: run { _ui.update { it.copy(error = "Render the video first") }; return@work }
        MediaExport.share(context, MediaExport.download(context, url, "drama_audio.m4a"), ShareTarget.SYSTEM, mime = "audio/mp4")
    }

    fun exportScriptPdf() = work("Creating PDF…") {
        val script = _ui.value.project?.script ?: run { _ui.update { it.copy(error = "No script") }; return@work }
        MediaExport.share(context, MediaExport.scriptAsPdf(context, script), ShareTarget.SYSTEM, mime = "application/pdf")
    }

    fun exportScriptText() = work("Exporting script…") {
        val script = _ui.value.project?.script ?: return@work
        val f = File(File(context.cacheDir, "exports").apply { mkdirs() }, "script.txt").apply { writeText(MediaExport.scriptAsText(script)) }
        MediaExport.share(context, f, ShareTarget.SYSTEM, mime = "text/plain")
    }

    fun restoreVersion(v: Int) = viewModelScope.launch {
        when (val r = repo.restoreVersion(projectId, v)) {
            is AppResult.Success -> { _ui.update { it.copy(message = "Restored version $v") }; load() }
            is AppResult.Failure -> _ui.update { it.copy(error = r.error.message) }
        }
    }

    fun report(reason: String, details: String) = viewModelScope.launch {
        repo.report(projectId, reason, details)
        _ui.update { it.copy(message = "Thanks — our team will review this.") }
    }
}
