package com.shortdramamaker.ai.feature.generation

import android.content.Context
import android.net.Uri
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
import com.shortdramamaker.ai.core.domain.TemplateRepository
import com.shortdramamaker.ai.core.media.UriFiles
import com.shortdramamaker.ai.core.model.AudioToVideoRequest
import com.shortdramamaker.ai.core.model.Character
import com.shortdramamaker.ai.core.model.CharacterInput
import com.shortdramamaker.ai.core.model.CreateMode
import com.shortdramamaker.ai.core.model.Job
import com.shortdramamaker.ai.core.model.Project
import com.shortdramamaker.ai.core.model.QuickGenerateRequest
import com.shortdramamaker.ai.core.model.Template
import com.shortdramamaker.ai.core.model.TranscribeRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject

// ---------------------------------------------------------------- quick generate
data class QuickUi(
    val mode: CreateMode = CreateMode.QUICK,
    val idea: String = "",
    val genre: String = "comedy",
    val style: String = "cinematic_realistic",
    val durationS: Int = 30,
    val language: String = "en",
    val aspectRatio: String = "9:16",
    val music: Boolean = true,
    val subtitles: Boolean = true,
    val estimate: Int? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val startedJobId: String? = null,
)

@HiltViewModel
class QuickGenerateViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val generation: GenerationRepository,
    private val estimateThenStart: EstimateThenStartUseCase,
) : ViewModel() {
    private val mode = runCatching { CreateMode.valueOf(saved.get<String>("mode") ?: "QUICK") }.getOrDefault(CreateMode.QUICK)
    private val _ui = MutableStateFlow(QuickUi(
        mode = mode,
        idea = saved.get<String>("idea").orEmpty(),
        genre = saved.get<String>("genre") ?: "comedy",
        style = saved.get<String>("style") ?: if (mode == CreateMode.ANIMATION) "cartoon_3d" else "cinematic_realistic",
    ))
    val ui: StateFlow<QuickUi> = _ui.asStateFlow()

    init { estimate() }

    fun update(t: (QuickUi) -> QuickUi) {
        val before = _ui.value.durationS
        _ui.update(t)
        if (_ui.value.durationS != before) estimate()
    }
    fun estimate() = viewModelScope.launch {
        generation.estimate("quick_generate", _ui.value.durationS.toDouble(), lipsync = true).getOrNull()
            ?.let { e -> _ui.update { it.copy(estimate = e.credits) } }
    }

    fun start() = viewModelScope.launch {
        val s = _ui.value
        val idea = when (s.mode) {
            CreateMode.SCRIPT_TO_VIDEO -> "Adapt this script faithfully, keeping its dialogue:\n${s.idea}"
            CreateMode.TEXT_TO_VIDEO -> "A short cinematic piece showing: ${s.idea}"
            else -> s.idea
        }.trim()
        if (idea.length < 5) { _ui.update { it.copy(error = "Describe your story first") }; return@launch }
        _ui.update { it.copy(busy = true, error = null) }
        val req = QuickGenerateRequest(idea.take(4000), s.genre, s.style, s.durationS, s.language, s.aspectRatio, s.music, s.subtitles)
        when (val out = estimateThenStart("quick_generate", s.durationS.toDouble(), lipsync = true) { generation.quickGenerate(req) }) {
            is Outcome.Started -> _ui.update { it.copy(busy = false, startedJobId = out.job.id) }
            is Outcome.NeedsCredits -> _ui.update { it.copy(busy = false, error = "This needs ${out.estimate.credits} credits; you have ${out.estimate.balance}.") }
            is Outcome.Failed -> _ui.update { it.copy(busy = false, error = out.error.message) }
        }
    }

    fun consumeStarted() = _ui.update { it.copy(startedJobId = null) }
}

// ---------------------------------------------------------------- progress
data class ProgressUi(val job: Job? = null, val project: Project? = null, val error: String? = null)

@HiltViewModel
class GenerationProgressViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val generation: GenerationRepository,
    private val projects: ProjectRepository,
) : ViewModel() {
    private val jobId: String = checkNotNull(saved["jobId"])
    private val _ui = MutableStateFlow(ProgressUi())
    val ui: StateFlow<ProgressUi> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            generation.observe(jobId).collect { r ->
                when (r) {
                    is AppResult.Success -> {
                        _ui.update { it.copy(job = r.data, error = null) }
                        if (r.data.isTerminal) r.data.projectId?.let { pid ->
                            projects.get(pid).getOrNull()?.let { p -> _ui.update { it.copy(project = p) } }
                        }
                    }
                    is AppResult.Failure -> _ui.update { it.copy(error = r.error.message) }
                }
            }
        }
    }

    fun cancel() = viewModelScope.launch { generation.cancel(jobId) }
}

// ---------------------------------------------------------------- photo to drama
data class PhotoCast(val name: String, val photoUri: Uri? = null, val voiceId: String = "female_warm")

data class PhotoUi(
    val template: Template? = null,
    val templates: List<Template> = emptyList(),
    val cast: List<PhotoCast> = listOf(PhotoCast("Character 1"), PhotoCast("Character 2", voiceId = "male_deep")),
    val dialogue: String = "",
    val background: String = "",
    val prompt: String = "",
    val style: String = "cinematic_realistic",
    val consent: Boolean = false,
    val aiDisclosureAck: Boolean = false,
    val busy: Boolean = false,
    val status: String? = null,
    val error: String? = null,
    val startedJobId: String? = null,
)

@HiltViewModel
class PhotoToDramaViewModel @Inject constructor(
    saved: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val templates: TemplateRepository,
    private val projects: ProjectRepository,
    private val generation: GenerationRepository,
    private val estimateThenStart: EstimateThenStartUseCase,
) : ViewModel() {
    val imageToVideo: Boolean = saved.get<String>("mode") == CreateMode.IMAGE_TO_VIDEO.name
    private val _ui = MutableStateFlow(PhotoUi(cast = if (imageToVideo) listOf(PhotoCast("Subject")) else PhotoUi().cast))
    val ui: StateFlow<PhotoUi> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            val list = templates.templates(kind = "photo").getOrNull().orEmpty()
            val pre = saved.get<String>("templateId")?.let { id -> list.firstOrNull { it.id == id } }
            _ui.update { it.copy(templates = list, template = pre ?: it.template) }
            pre?.let(::selectTemplate)
        }
    }

    fun selectTemplate(t: Template) {
        val n = t.data["characters"]?.jsonPrimitive?.intOrNull ?: 2
        _ui.update { s ->
            s.copy(template = t, cast = List(n.coerceIn(1, 4)) { i -> s.cast.getOrNull(i) ?: PhotoCast("Character ${i + 1}") })
        }
    }

    fun update(t: (PhotoUi) -> PhotoUi) = _ui.update(t)
    fun setPhoto(i: Int, uri: Uri?) = _ui.update { s -> s.copy(cast = s.cast.toMutableList().also { it[i] = it[i].copy(photoUri = uri) }) }
    fun setName(i: Int, name: String) = _ui.update { s -> s.copy(cast = s.cast.toMutableList().also { it[i] = it[i].copy(name = name) }) }
    fun setVoice(i: Int, v: String) = _ui.update { s -> s.copy(cast = s.cast.toMutableList().also { it[i] = it[i].copy(voiceId = v) }) }

    fun generate() = viewModelScope.launch {
        val s = _ui.value
        if (s.cast.any { it.photoUri == null }) { _ui.update { it.copy(error = "Add a photo for every character") }; return@launch }
        if (!s.consent) { _ui.update { it.copy(error = "Please confirm you have consent from everyone pictured") }; return@launch }
        _ui.update { it.copy(busy = true, error = null, status = "Uploading photos…") }
        val ids = mutableListOf<String>()
        for (c in s.cast) {
            val (file, mime) = runCatching { UriFiles.copyToCache(context, c.photoUri!!) }.getOrElse {
                _ui.update { it.copy(busy = false, error = "Couldn't read a photo") }; return@launch
            }
            val up = projects.upload(file, mime, containsRealPerson = true, consentConfirmed = true,
                rightsConfirmed = true, purpose = "photo_to_drama")
            file.delete()
            val key = (up as? AppResult.Success)?.data?.key ?: run {
                _ui.update { it.copy(busy = false, error = (up as AppResult.Failure).error.message) }; return@launch
            }
            val ch = projects.saveCharacter(null, CharacterInput(c.name.ifBlank { "Character" }, "Played by the person in the uploaded photo.",
                referenceImageKeys = listOf(key), voiceId = c.voiceId, appearanceLocked = true,
                usesRealPersonPhoto = true, consentConfirmed = true))
            ids += (ch as? AppResult.Success<Character>)?.data?.id ?: run {
                _ui.update { it.copy(busy = false, error = (ch as AppResult.Failure).error.message) }; return@launch
            }
        }
        _ui.update { it.copy(status = "Starting generation…") }
        val baseIdea = s.template?.data?.get("idea")?.jsonPrimitive?.contentOrNull ?: s.prompt.ifBlank { "A short scene" }
        val idea = buildString {
            append(if (imageToVideo) "Animate the subject: ${s.prompt.ifBlank { baseIdea }}" else baseIdea)
            if (s.background.isNotBlank()) append(" Setting: ${s.background}.")
            if (s.dialogue.isNotBlank()) append(" Use this dialogue: ${s.dialogue}")
        }
        val genre = s.template?.data?.get("genre")?.jsonPrimitive?.contentOrNull ?: "comedy"
        val req = QuickGenerateRequest(idea, genre, s.style, if (imageToVideo) 15 else 30, characterIds = ids)
        when (val out = estimateThenStart("quick_generate", req.durationS.toDouble(), lipsync = true) { generation.quickGenerate(req) }) {
            is Outcome.Started -> { s.template?.let { templates.markUsed(it.id) }; _ui.update { it.copy(busy = false, startedJobId = out.job.id) } }
            is Outcome.NeedsCredits -> _ui.update { it.copy(busy = false, error = "Needs ${out.estimate.credits} credits") }
            is Outcome.Failed -> _ui.update { it.copy(busy = false, error = out.error.message) }
        }
    }

    fun consumeStarted() = _ui.update { it.copy(startedJobId = null) }
}

// ---------------------------------------------------------------- audio to video
data class AudioUi(
    val fileName: String? = null,
    val uploadKey: String? = null,
    val rightsConfirmed: Boolean = false,
    val keepOriginalAudio: Boolean = true,
    val music: Boolean = false,
    val soundEffects: Boolean = false,
    val subtitles: Boolean = true,
    val aiVoices: Boolean = false,
    val style: String = "cinematic_realistic",
    val aspectRatio: String = "9:16",
    val lipsyncOffsetMs: Int = 0,
    val speakers: List<String> = emptyList(),
    val transcriptPreview: String? = null,
    val assignments: Map<String, String> = emptyMap(),
    val library: List<Character> = emptyList(),
    val busy: Boolean = false,
    val error: String? = null,
    val startedJobId: String? = null,
)

@HiltViewModel
class AudioToVideoViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val projects: ProjectRepository,
    private val generation: GenerationRepository,
    private val estimateThenStart: EstimateThenStartUseCase,
) : ViewModel() {
    private val _ui = MutableStateFlow(AudioUi())
    val ui: StateFlow<AudioUi> = _ui.asStateFlow()
    val tracker = JobTracker(viewModelScope, generation)

    init { viewModelScope.launch { projects.characters().getOrNull()?.let { l -> _ui.update { it.copy(library = l) } } } }

    fun update(t: (AudioUi) -> AudioUi) = _ui.update(t)

    fun pick(uri: Uri) = viewModelScope.launch {
        if (!_ui.value.rightsConfirmed) { _ui.update { it.copy(error = "Confirm you own or have rights to this audio first") }; return@launch }
        _ui.update { it.copy(busy = true, error = null) }
        val (file, mime) = runCatching { UriFiles.copyToCache(context, uri) }.getOrElse {
            _ui.update { it.copy(busy = false, error = "Couldn't read that file") }; return@launch
        }
        when (val r = projects.upload(file, mime, containsRealPerson = false, consentConfirmed = false,
            rightsConfirmed = true, purpose = "audio_to_video")) {
            is AppResult.Success -> _ui.update { it.copy(busy = false, uploadKey = r.data.key, fileName = file.name) }
            is AppResult.Failure -> _ui.update { it.copy(busy = false, error = r.error.message) }
        }
        file.delete()
    }

    /** Optional: transcribe first to see speakers and assign them to characters manually. */
    fun transcribe() = viewModelScope.launch {
        val key = _ui.value.uploadKey ?: return@launch
        when (val r = generation.transcribe(TranscribeRequest(key))) {
            is AppResult.Success -> tracker.track(r.data) { done ->
                val segs = runCatching { done.result["transcript"]!!.jsonObject["segments"]!!.jsonArray }.getOrNull()
                val speakers = segs?.mapNotNull { it.jsonObject["speaker"]?.jsonPrimitive?.contentOrNull }?.distinct().orEmpty()
                val text = segs?.joinToString(" ") { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
                _ui.update { it.copy(speakers = speakers.ifEmpty { listOf("SPEAKER_0") }, transcriptPreview = text?.take(600),
                    error = if (done.status == "succeeded") null else done.error) }
            }
            is AppResult.Failure -> _ui.update { it.copy(error = r.error.message) }
        }
    }

    fun assign(speaker: String, characterId: String) = _ui.update { it.copy(assignments = it.assignments + (speaker to characterId)) }

    fun generate() = viewModelScope.launch {
        val s = _ui.value
        val key = s.uploadKey ?: run { _ui.update { it.copy(error = "Choose an audio file") }; return@launch }
        val req = AudioToVideoRequest(key, s.style, s.assignments, s.keepOriginalAudio, s.music && !s.keepOriginalAudio,
            s.soundEffects && !s.keepOriginalAudio, s.subtitles, s.aiVoices && !s.keepOriginalAudio, s.aspectRatio, s.lipsyncOffsetMs)
        _ui.update { it.copy(busy = true, error = null) }
        when (val out = estimateThenStart("audio_to_video", 60.0, lipsync = true) { generation.audioToVideo(req) }) {
            is Outcome.Started -> _ui.update { it.copy(busy = false, startedJobId = out.job.id) }
            is Outcome.NeedsCredits -> _ui.update { it.copy(busy = false, error = "Needs ${out.estimate.credits} credits") }
            is Outcome.Failed -> _ui.update { it.copy(busy = false, error = out.error.message) }
        }
    }

    fun consumeStarted() = _ui.update { it.copy(startedJobId = null) }
}

// ---------------------------------------------------------------- clips / voices for the step-by-step flow
data class ProductionJobUi(val kind: String, val project: Project? = null, val characters: List<Character> = emptyList(),
                           val error: String? = null, val estimate: Int? = null)

@HiltViewModel
class ProductionJobViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val projects: ProjectRepository,
    private val generation: GenerationRepository,
    private val estimateThenStart: EstimateThenStartUseCase,
) : ViewModel() {
    val projectId: String = checkNotNull(saved["projectId"])
    private val _ui = MutableStateFlow(ProductionJobUi(kind = saved.get<String>("kind") ?: "videos"))
    val ui: StateFlow<ProductionJobUi> = _ui.asStateFlow()
    val tracker = JobTracker(viewModelScope, generation)

    init { load() }

    fun load() = viewModelScope.launch {
        projects.get(projectId).getOrNull()?.let { p -> _ui.update { it.copy(project = p) } }
        projects.characters(projectId).getOrNull()?.let { c -> _ui.update { it.copy(characters = c) } }
        val dur = _ui.value.project?.scenes?.sumOf { it.durationS } ?: 30.0
        generation.estimate(_ui.value.kind, dur, projectId).getOrNull()?.let { e -> _ui.update { it.copy(estimate = e.credits) } }
    }

    fun setVoice(c: Character, voiceId: String) = viewModelScope.launch {
        projects.saveCharacter(c.id, CharacterInput(c.name, c.description, referenceImageKeys = c.referenceImageKeys,
            voiceId = voiceId, appearanceLocked = c.appearanceLocked, usesRealPersonPhoto = c.usesRealPersonPhoto,
            consentConfirmed = c.consentConfirmedAt != null))
        load()
    }

    fun start() = viewModelScope.launch {
        val dur = _ui.value.project?.scenes?.sumOf { it.durationS } ?: 30.0
        val kind = _ui.value.kind
        val out = estimateThenStart(kind, dur, projectId) {
            if (kind == "voices") generation.projectVoices(projectId) else generation.generateVideos(projectId, null)
        }
        when (out) {
            is Outcome.Started -> tracker.track(out.job) { load() }
            is Outcome.NeedsCredits -> _ui.update { it.copy(error = "Needs ${out.estimate.credits} credits") }
            is Outcome.Failed -> _ui.update { it.copy(error = out.error.message) }
        }
    }
}
