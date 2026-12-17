package com.shortdramamaker.ai.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class User(
    val id: String,
    val email: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("photo_url") val photoUrl: String? = null,
    val role: String = "user",
    @SerialName("is_guest") val isGuest: Boolean = false,
    @SerialName("credit_balance") val creditBalance: Int = 0,
    @SerialName("training_opt_in") val trainingOptIn: Boolean = false,
)

@Serializable
data class DialogueLine(
    val character: String,
    val line: String,
    val emotion: String = "neutral",
)

@Serializable
data class ScriptCharacter(
    val name: String,
    val description: String = "",
    val personality: String = "",
    @SerialName("age_group") val ageGroup: String = "adult",
    val relationships: String = "",
)

@Serializable
data class ScriptScene(
    val number: Int,
    val description: String,
    val location: String = "",
    val characters: List<String> = emptyList(),
    val dialogue: List<DialogueLine> = emptyList(),
    @SerialName("camera_angle") val cameraAngle: String = "medium_shot",
    @SerialName("camera_movement") val cameraMovement: String = "static",
    val lighting: String = "natural",
    val emotions: String = "",
    val actions: String = "",
    @SerialName("duration_s") val durationS: Double,
)

@Serializable
data class Script(
    val title: String,
    val summary: String = "",
    val hook: String = "",
    val genre: String = "",
    val characters: List<ScriptCharacter> = emptyList(),
    val scenes: List<ScriptScene> = emptyList(),
    @SerialName("plot_twists") val plotTwists: List<String> = emptyList(),
    val climax: String = "",
    val ending: String = "",
    val cliffhanger: String? = null,
) {
    val totalDuration: Double get() = scenes.sumOf { it.durationS }

    /** Mirrors the backend's validation so edits are checked before upload (offline too). */
    fun validate(): List<String> = buildList {
        if (title.isBlank()) add("Title is required")
        if (characters.isEmpty()) add("Add at least one character")
        if (scenes.isEmpty()) add("Add at least one scene")
        val names = characters.map { it.name }.toSet()
        scenes.forEachIndexed { i, s ->
            if (s.number != i + 1) add("Scene numbers must be sequential")
            if (s.durationS <= 0 || s.durationS > 60) add("Scene ${i + 1}: duration must be 1–60 s")
            s.dialogue.forEach { d ->
                if (d.character !in names && !d.character.equals("narrator", true)) {
                    add("Scene ${i + 1}: unknown speaker ${d.character}")
                }
                if (d.line.isBlank()) add("Scene ${i + 1}: empty dialogue line")
            }
        }
    }.distinct()
}

@Serializable
data class ScriptVersion(
    val id: String,
    @SerialName("project_id") val projectId: String,
    val version: Int,
    val content: Script,
    val note: String? = null,
    val provider: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class Scene(
    val id: String,
    val index: Int,
    val data: JsonObject = JsonObject(emptyMap()),
    @SerialName("duration_s") val durationS: Double,
    val status: String = "pending",
    @SerialName("image_key") val imageKey: String? = null,
    @SerialName("video_key") val videoKey: String? = null,
    @SerialName("audio_key") val audioKey: String? = null,
    val revision: Int = 1,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("video_url") val videoUrl: String? = null,
    @SerialName("audio_url") val audioUrl: String? = null,
)

@Serializable
data class Project(
    val id: String,
    val title: String,
    val kind: String = "ai_drama",
    val status: String = "draft",
    val idea: String? = null,
    val genre: String? = null,
    val style: String? = null,
    val language: String = "en",
    @SerialName("target_duration_s") val targetDurationS: Int = 30,
    @SerialName("aspect_ratio") val aspectRatio: String = "9:16",
    @SerialName("is_favorite") val isFavorite: Boolean = false,
    @SerialName("is_public") val isPublic: Boolean = false,
    @SerialName("current_script_version") val currentScriptVersion: Int? = null,
    @SerialName("current_version") val currentVersion: Int = 0,
    @SerialName("final_duration_s") val finalDurationS: Double? = null,
    @SerialName("series_id") val seriesId: String? = null,
    @SerialName("episode_number") val episodeNumber: Int? = null,
    val settings: JsonObject = JsonObject(emptyMap()),
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("scene_count") val sceneCount: Int = 0,
    @SerialName("thumbnail_url") val thumbnailUrl: String? = null,
    @SerialName("final_video_url") val finalVideoUrl: String? = null,
    val scenes: List<Scene> = emptyList(),
    val script: Script? = null,
    @SerialName("character_ids") val characterIds: List<String> = emptyList(),
)

@Serializable
data class Character(
    val id: String,
    val name: String,
    val description: String = "",
    val attributes: JsonObject = JsonObject(emptyMap()),
    @SerialName("reference_image_keys") val referenceImageKeys: List<String> = emptyList(),
    @SerialName("reference_image_urls") val referenceImageUrls: List<String> = emptyList(),
    @SerialName("voice_id") val voiceId: String? = null,
    @SerialName("voice_settings") val voiceSettings: JsonObject = JsonObject(emptyMap()),
    @SerialName("appearance_locked") val appearanceLocked: Boolean = false,
    @SerialName("uses_real_person_photo") val usesRealPersonPhoto: Boolean = false,
    @SerialName("consent_confirmed_at") val consentConfirmedAt: String? = null,
)

@Serializable
data class CharacterInput(
    val name: String,
    val description: String = "",
    val attributes: Map<String, String> = emptyMap(),
    @SerialName("reference_image_keys") val referenceImageKeys: List<String> = emptyList(),
    @SerialName("voice_id") val voiceId: String? = null,
    @SerialName("voice_settings") val voiceSettings: Map<String, Double> = emptyMap(),
    @SerialName("appearance_locked") val appearanceLocked: Boolean = false,
    @SerialName("uses_real_person_photo") val usesRealPersonPhoto: Boolean = false,
    @SerialName("consent_confirmed") val consentConfirmed: Boolean = false,
    @SerialName("project_id") val projectId: String? = null,
)

@Serializable
data class JobStage(val key: String, val label: String, val status: String, val progress: Double)

@Serializable
data class Job(
    val id: String,
    val type: String,
    val status: String,
    val stage: String? = null,
    val stages: List<JobStage> = emptyList(),
    val progress: Double = 0.0,
    @SerialName("project_id") val projectId: String? = null,
    val result: JsonObject = JsonObject(emptyMap()),
    val error: String? = null,
    @SerialName("credit_cost") val creditCost: Int = 0,
    @SerialName("credits_refunded") val creditsRefunded: Boolean = false,
    val demo: Boolean = false,
) {
    val isTerminal: Boolean get() = status in setOf("succeeded", "failed", "cancelled")
}

@Serializable
data class Template(
    val id: String,
    val slug: String,
    val kind: String,
    val title: String,
    val category: String,
    val description: String = "",
    @SerialName("is_featured") val isFeatured: Boolean = false,
    @SerialName("usage_count") val usageCount: Int = 0,
    val data: JsonObject = JsonObject(emptyMap()),
    @SerialName("thumbnail_url") val thumbnailUrl: String? = null,
)

@Serializable
data class CostEstimate(
    val operation: String,
    val credits: Int,
    val breakdown: Map<String, Int> = emptyMap(),
    val balance: Int,
    val sufficient: Boolean,
)

@Serializable
data class CreditTransaction(
    val id: String,
    val amount: Int,
    val kind: String,
    val reference: String? = null,
    @SerialName("balance_after") val balanceAfter: Int,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class Upload(
    val id: String,
    val key: String,
    val url: String,
    @SerialName("content_type") val contentType: String,
    @SerialName("size_bytes") val sizeBytes: Long,
)

@Serializable
data class ProjectVersion(
    val version: Int,
    val note: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("video_url") val videoUrl: String? = null,
    @SerialName("srt_url") val srtUrl: String? = null,
    @SerialName("audio_url") val audioUrl: String? = null,
    @SerialName("duration_s") val durationS: Double? = null,
    val upscaled: Boolean? = null,
)

@Serializable
data class Series(
    val id: String,
    val title: String,
    val season: Int = 1,
    @SerialName("story_bible") val storyBible: JsonObject = JsonObject(emptyMap()),
    val episodes: List<Project> = emptyList(),
)

@Serializable
data class AppNotification(
    val id: String,
    val title: String,
    val body: String,
    val read: Boolean = false,
    @SerialName("created_at") val createdAt: String,
    val data: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class ProviderCapabilities(
    val provider: String? = null,
    val demo: Boolean = false,
    val styles: List<String> = emptyList(),
    @SerialName("aspect_ratios") val aspectRatios: List<String> = emptyList(),
    val voices: List<JsonObject> = emptyList(),
    val languages: List<String> = emptyList(),
    @SerialName("pitch_control") val pitchControl: Boolean = false,
    val diarization: Boolean = false,
    val error: String? = null,
)

@Serializable
data class RemoteConfig(
    @SerialName("generation_mode") val generationMode: String = "demo",
    val flags: Map<String, JsonElement> = emptyMap(),
    val genres: List<String> = emptyList(),
    val styles: List<String> = emptyList(),
    @SerialName("durations_s") val durationsS: List<Int> = emptyList(),
    @SerialName("aspect_ratios") val aspectRatios: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val capabilities: Map<String, ProviderCapabilities> = emptyMap(),
)

@Serializable
data class CreditPackage(
    @SerialName("product_id") val productId: String,
    val credits: Int,
    val kind: String,
)

@Serializable
data class CreditPackages(
    @SerialName("billing_enabled") val billingEnabled: Boolean = false,
    @SerialName("subscriptions_enabled") val subscriptionsEnabled: Boolean = false,
    val packages: List<CreditPackage> = emptyList(),
)
