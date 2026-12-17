package com.shortdramamaker.ai.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class ScriptGenerateRequest(
    val idea: String,
    val genre: String,
    val style: String,
    @SerialName("duration_s") val durationS: Int,
    val language: String = "en",
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("include_cliffhanger") val includeCliffhanger: Boolean = false,
    @SerialName("character_ids") val characterIds: List<String> = emptyList(),
)

@Serializable
data class QuickGenerateRequest(
    val idea: String,
    val genre: String,
    val style: String,
    @SerialName("duration_s") val durationS: Int,
    val language: String = "en",
    @SerialName("aspect_ratio") val aspectRatio: String = "9:16",
    @SerialName("background_music") val backgroundMusic: Boolean = true,
    val subtitles: Boolean = true,
    @SerialName("character_ids") val characterIds: List<String> = emptyList(),
)

@Serializable
data class ScriptRewriteRequest(
    @SerialName("project_id") val projectId: String,
    val operation: String,
    @SerialName("scene_number") val sceneNumber: Int? = null,
    val instructions: String = "",
    @SerialName("target_language") val targetLanguage: String? = null,
)

@Serializable
data class ScriptSaveRequest(
    @SerialName("project_id") val projectId: String,
    val content: Script,
    val note: String? = null,
)

@Serializable
data class ProjectIdRequest(@SerialName("project_id") val projectId: String)

@Serializable
data class StoryboardRequest(
    @SerialName("project_id") val projectId: String,
    @SerialName("generate_images") val generateImages: Boolean = true,
)

@Serializable
data class SceneIdsRequest(
    @SerialName("project_id") val projectId: String,
    @SerialName("scene_ids") val sceneIds: List<String>? = null,
)

@Serializable
data class RegenerateSceneRequest(
    @SerialName("project_id") val projectId: String,
    @SerialName("scene_id") val sceneId: String,
    val changes: JsonObject = JsonObject(emptyMap()),
    val regenerate: List<String> = listOf("image", "video", "audio"),
    val rerender: Boolean = true,
)

@Serializable
data class ExportSettings(
    @SerialName("aspect_ratio") val aspectRatio: String = "9:16",
    val resolution: String = "1080p",
    val fps: Int = 30,
    val subtitles: Boolean = true,
    @SerialName("burn_subtitles") val burnSubtitles: Boolean = true,
    @SerialName("background_music") val backgroundMusic: Boolean = true,
    @SerialName("sound_effects") val soundEffects: Boolean = true,
    @SerialName("music_volume") val musicVolume: Double = 0.15,
    val transition: String = "fade",
    val watermark: Boolean = true,
    @SerialName("keep_original_audio") val keepOriginalAudio: Boolean = false,
)

@Serializable
data class RenderRequest(
    @SerialName("project_id") val projectId: String,
    val export: ExportSettings = ExportSettings(),
    val timeline: JsonObject? = null,
)

@Serializable
data class SequelRequest(
    @SerialName("project_id") val projectId: String,
    val mode: String = "next_episode",
    @SerialName("from_scene") val fromScene: Int? = null,
    val instructions: String = "",
    @SerialName("auto_generate_video") val autoGenerateVideo: Boolean = false,
)

@Serializable
data class AudioToVideoRequest(
    @SerialName("upload_key") val uploadKey: String,
    val style: String = "cinematic_realistic",
    @SerialName("speaker_assignments") val speakerAssignments: Map<String, String> = emptyMap(),
    @SerialName("keep_original_audio") val keepOriginalAudio: Boolean = true,
    @SerialName("background_music") val backgroundMusic: Boolean = false,
    @SerialName("sound_effects") val soundEffects: Boolean = false,
    val subtitles: Boolean = true,
    @SerialName("ai_voices") val aiVoices: Boolean = false,
    @SerialName("aspect_ratio") val aspectRatio: String = "9:16",
    @SerialName("lipsync_offset_ms") val lipsyncOffsetMs: Int = 0,
)

@Serializable
data class TranscribeRequest(
    @SerialName("upload_key") val uploadKey: String,
    val language: String? = null,
)

@Serializable
data class VoiceRequest(
    val text: String,
    @SerialName("voice_id") val voiceId: String,
    val speed: Double = 1.0,
    val emotion: String? = null,
    val language: String = "en",
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("scene_id") val sceneId: String? = null,
)

@Serializable
data class LipSyncRequest(
    @SerialName("project_id") val projectId: String,
    @SerialName("scene_id") val sceneId: String,
    @SerialName("audio_key") val audioKey: String? = null,
    @SerialName("offset_ms") val offsetMs: Int = 0,
)

@Serializable
data class CharacterGenerateRequest(
    val description: String,
    val name: String? = null,
    val attributes: Map<String, String> = emptyMap(),
    val style: String = "cinematic_realistic",
    @SerialName("project_id") val projectId: String? = null,
)

@Serializable
data class SceneInput(val data: JsonObject, @SerialName("duration_s") val durationS: Double)

@Serializable
data class ReorderRequest(@SerialName("scene_ids") val sceneIds: List<String>)

@Serializable
data class ProjectCreate(
    val title: String = "Untitled drama",
    val kind: String = "ai_drama",
    val idea: String? = null,
    val genre: String? = null,
    val style: String? = null,
    @SerialName("target_duration_s") val targetDurationS: Int = 30,
    @SerialName("aspect_ratio") val aspectRatio: String = "9:16",
)

@Serializable
data class ProjectPatch(
    val title: String? = null,
    @SerialName("is_favorite") val isFavorite: Boolean? = null,
    val settings: JsonObject? = null,
    @SerialName("client_updated_at") val clientUpdatedAt: String? = null,
)

@Serializable
data class UserPatch(
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("training_opt_in") val trainingOptIn: Boolean? = null,
)

@Serializable
data class ReportRequest(
    @SerialName("project_id") val projectId: String?,
    val reason: String,
    val details: String? = null,
)

@Serializable
data class PurchaseVerifyRequest(
    @SerialName("product_id") val productId: String,
    @SerialName("purchase_token") val purchaseToken: String,
    val kind: String = "consumable",
)

@Serializable
data class DeviceTokenRequest(val token: String, val platform: String = "android")
