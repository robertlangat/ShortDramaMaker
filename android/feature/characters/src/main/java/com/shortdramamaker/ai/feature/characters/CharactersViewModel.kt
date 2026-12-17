package com.shortdramamaker.ai.feature.characters

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.common.getOrNull
import com.shortdramamaker.ai.core.domain.ConfigRepository
import com.shortdramamaker.ai.core.domain.GenerationRepository
import com.shortdramamaker.ai.core.domain.JobTracker
import com.shortdramamaker.ai.core.domain.ProjectRepository
import com.shortdramamaker.ai.core.media.UriFiles
import com.shortdramamaker.ai.core.model.Character
import com.shortdramamaker.ai.core.model.CharacterGenerateRequest
import com.shortdramamaker.ai.core.model.CharacterInput
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject

data class VoiceOption(val id: String, val name: String, val detail: String)

data class CharacterForm(
    val id: String? = null,
    val name: String = "",
    val description: String = "",
    val attributes: Map<String, String> = emptyMap(),
    val referenceKeys: List<String> = emptyList(),
    val referenceUrls: List<String> = emptyList(),
    val voiceId: String? = null,
    val speed: Double = 1.0,
    val locked: Boolean = true,
    val realPerson: Boolean = false,
    val consent: Boolean = false,
)

data class CharactersUi(
    val projectId: String? = null,
    val library: List<Character> = emptyList(),
    val inProject: Set<String> = emptySet(),
    val voices: List<VoiceOption> = emptyList(),
    val form: CharacterForm? = null,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
)

val ATTRIBUTE_OPTIONS = mapOf(
    "age_group" to listOf("child", "teen", "young adult", "adult", "middle-aged", "elderly"),
    "skin_tone" to listOf("very dark", "dark", "medium-dark", "medium", "light-medium", "light"),
    "hairstyle" to listOf("short afro", "braids", "locs", "bald", "short straight", "long curly", "bun", "headwrap"),
    "clothing" to listOf("business suit", "casual t-shirt", "kitenge dress", "security uniform", "school uniform", "evening gown", "hoodie"),
    "body_type" to listOf("slim", "average", "athletic", "heavy-set", "tall", "petite"),
    "expression" to listOf("neutral", "smiling", "serious", "worried", "angry", "surprised"),
)

@HiltViewModel
class CharactersViewModel @Inject constructor(
    saved: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val projects: ProjectRepository,
    private val generation: GenerationRepository,
    private val config: ConfigRepository,
) : ViewModel() {
    private val _ui = MutableStateFlow(CharactersUi(projectId = saved.get<String>("projectId")))
    val ui: StateFlow<CharactersUi> = _ui.asStateFlow()
    val tracker = JobTracker(viewModelScope, generation)

    init { load() }

    fun load() = viewModelScope.launch {
        _ui.update { it.copy(loading = true) }
        val lib = projects.characters()
        val inProject = _ui.value.projectId?.let { projects.characters(it).getOrNull() }.orEmpty().map { it.id }.toSet()
        val cfg = config.refresh().getOrNull() ?: config.config.value
        val voices = cfg.capabilities["voice"]?.voices.orEmpty().mapNotNull { v ->
            val id = v["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            VoiceOption(id, v["name"]?.jsonPrimitive?.content ?: id,
                listOfNotNull(v["gender"]?.jsonPrimitive?.content, v["accent"]?.jsonPrimitive?.content).joinToString(" · "))
        }
        _ui.update {
            it.copy(loading = false, library = lib.getOrNull().orEmpty(), inProject = inProject, voices = voices,
                error = (lib as? AppResult.Failure)?.error?.message)
        }
    }

    fun newCharacter() = _ui.update { it.copy(form = CharacterForm(voiceId = it.voices.firstOrNull()?.id)) }
    fun edit(c: Character) = _ui.update {
        it.copy(form = CharacterForm(c.id, c.name, c.description,
            c.attributes.mapValues { e -> runCatching { e.value.jsonPrimitive.content }.getOrDefault("") },
            c.referenceImageKeys, c.referenceImageUrls, c.voiceId,
            c.voiceSettings["speed"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 1.0,
            c.appearanceLocked, c.usesRealPersonPhoto, c.consentConfirmedAt != null))
    }
    fun closeForm() = _ui.update { it.copy(form = null, error = null) }
    fun updateForm(t: (CharacterForm) -> CharacterForm) = _ui.update { s -> s.copy(form = s.form?.let(t)) }

    fun uploadPhoto(uri: Uri) = viewModelScope.launch {
        val f = _ui.value.form ?: return@launch
        if (f.realPerson && !f.consent) {
            _ui.update { it.copy(error = "Confirm you have this person's consent before uploading their photo.") }
            return@launch
        }
        _ui.update { it.copy(busy = true, error = null) }
        val (file, mime) = runCatching { UriFiles.copyToCache(context, uri) }.getOrElse {
            _ui.update { s -> s.copy(busy = false, error = "Couldn't read that photo") }; return@launch
        }
        when (val r = projects.upload(file, mime, f.realPerson, f.consent, rightsConfirmed = true, purpose = "character")) {
            is AppResult.Success -> updateForm { it.copy(referenceKeys = listOf(r.data.key) + it.referenceKeys,
                referenceUrls = listOf(r.data.url) + it.referenceUrls) }
            is AppResult.Failure -> _ui.update { it.copy(error = r.error.message) }
        }
        file.delete()
        _ui.update { it.copy(busy = false) }
    }

    fun save() = viewModelScope.launch {
        val f = _ui.value.form ?: return@launch
        if (f.name.isBlank()) { _ui.update { it.copy(error = "Give your character a name") }; return@launch }
        _ui.update { it.copy(busy = true, error = null) }
        val input = CharacterInput(f.name.trim(), f.description.trim(), f.attributes.filterValues { it.isNotBlank() },
            f.referenceKeys, f.voiceId, mapOf("speed" to f.speed), f.locked, f.realPerson, f.consent, _ui.value.projectId)
        when (val r = projects.saveCharacter(f.id, input)) {
            is AppResult.Success -> { closeForm(); load() }
            is AppResult.Failure -> _ui.update { it.copy(error = r.error.message) }
        }
        _ui.update { it.copy(busy = false) }
    }

    /** Generates (or re-generates) an AI reference portrait from the description. */
    fun generatePortrait() = viewModelScope.launch {
        val f = _ui.value.form ?: return@launch
        if (f.description.length < 3) { _ui.update { it.copy(error = "Describe the character first") }; return@launch }
        if (f.locked && f.referenceKeys.isNotEmpty()) {
            _ui.update { it.copy(error = "Unlock the appearance to generate a new reference.") }; return@launch
        }
        _ui.update { it.copy(busy = true, error = null) }
        val req = CharacterGenerateRequest(f.description, f.name.ifBlank { null }, f.attributes, projectId = _ui.value.projectId)
        when (val r = generation.generateCharacter(req)) {
            is AppResult.Success -> tracker.track(r.data) { done ->
                _ui.update { it.copy(busy = false, form = null,
                    error = if (done.status == "succeeded") null else done.error) }
                load()
            }
            is AppResult.Failure -> _ui.update { it.copy(busy = false, error = r.error.message) }
        }
    }

    fun toggleInProject(c: Character) = viewModelScope.launch {
        val pid = _ui.value.projectId ?: return@launch
        if (c.id !in _ui.value.inProject) projects.attachCharacter(pid, c.id)
        load()
    }

    fun delete(c: Character) = viewModelScope.launch { projects.deleteCharacter(c.id); load() }
}
