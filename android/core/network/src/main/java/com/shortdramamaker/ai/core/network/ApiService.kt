package com.shortdramamaker.ai.core.network

import com.shortdramamaker.ai.core.model.AppNotification
import com.shortdramamaker.ai.core.model.AudioToVideoRequest
import com.shortdramamaker.ai.core.model.Character
import com.shortdramamaker.ai.core.model.CharacterGenerateRequest
import com.shortdramamaker.ai.core.model.CharacterInput
import com.shortdramamaker.ai.core.model.CostEstimate
import com.shortdramamaker.ai.core.model.CreditPackages
import com.shortdramamaker.ai.core.model.CreditTransaction
import com.shortdramamaker.ai.core.model.DeviceTokenRequest
import com.shortdramamaker.ai.core.model.Job
import com.shortdramamaker.ai.core.model.LipSyncRequest
import com.shortdramamaker.ai.core.model.Project
import com.shortdramamaker.ai.core.model.ProjectCreate
import com.shortdramamaker.ai.core.model.ProjectPatch
import com.shortdramamaker.ai.core.model.ProjectVersion
import com.shortdramamaker.ai.core.model.PurchaseVerifyRequest
import com.shortdramamaker.ai.core.model.QuickGenerateRequest
import com.shortdramamaker.ai.core.model.RegenerateSceneRequest
import com.shortdramamaker.ai.core.model.RemoteConfig
import com.shortdramamaker.ai.core.model.RenderRequest
import com.shortdramamaker.ai.core.model.ReorderRequest
import com.shortdramamaker.ai.core.model.ReportRequest
import com.shortdramamaker.ai.core.model.Scene
import com.shortdramamaker.ai.core.model.SceneIdsRequest
import com.shortdramamaker.ai.core.model.SceneInput
import com.shortdramamaker.ai.core.model.ScriptGenerateRequest
import com.shortdramamaker.ai.core.model.ScriptRewriteRequest
import com.shortdramamaker.ai.core.model.ScriptSaveRequest
import com.shortdramamaker.ai.core.model.ScriptVersion
import com.shortdramamaker.ai.core.model.SequelRequest
import com.shortdramamaker.ai.core.model.Series
import com.shortdramamaker.ai.core.model.StoryboardRequest
import com.shortdramamaker.ai.core.model.Template
import com.shortdramamaker.ai.core.model.TranscribeRequest
import com.shortdramamaker.ai.core.model.Upload
import com.shortdramamaker.ai.core.model.User
import com.shortdramamaker.ai.core.model.UserPatch
import com.shortdramamaker.ai.core.model.VoiceRequest
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

/** REST client for the Short Drama Maker backend. All paid AI work goes through these
 * endpoints; the app never holds provider API keys. */
interface ApiService {
    // account
    @GET("api/v1/me") suspend fun me(): User
    @PATCH("api/v1/me") suspend fun updateMe(@Body body: UserPatch): User
    @DELETE("api/v1/me") suspend fun deleteAccount()
    @POST("api/v1/me/daily-reward") suspend fun dailyReward(): CreditTransaction
    @POST("api/v1/me/device-tokens") suspend fun registerDevice(@Body body: DeviceTokenRequest)
    @GET("api/v1/me/notifications") suspend fun notifications(): List<AppNotification>
    @GET("api/v1/config") suspend fun config(): RemoteConfig

    // credits & billing
    @GET("api/v1/credits/estimate") suspend fun estimate(
        @Query("operation") operation: String,
        @Query("duration_s") durationS: Double = 30.0,
        @Query("project_id") projectId: String? = null,
        @Query("lipsync") lipsync: Boolean = false,
    ): CostEstimate
    @GET("api/v1/credits/transactions") suspend fun transactions(): List<CreditTransaction>
    @GET("api/v1/credits/packages") suspend fun packages(): CreditPackages
    @POST("api/v1/billing/verify") suspend fun verifyPurchase(@Body body: PurchaseVerifyRequest): CreditTransaction

    // templates (public)
    @GET("api/v1/templates") suspend fun templates(
        @Query("kind") kind: String? = null,
        @Query("featured") featured: Boolean? = null,
        @Query("sort") sort: String = "featured",
    ): List<Template>
    @POST("api/v1/templates/{id}/use") suspend fun useTemplate(@Path("id") id: String): Template

    // projects
    @GET("api/v1/projects") suspend fun projects(
        @Query("filter") filter: String = "all",
        @Query("q") query: String? = null,
        @Query("sort") sort: String = "updated",
    ): List<Project>
    @POST("api/v1/projects") suspend fun createProject(@Body body: ProjectCreate): Project
    @GET("api/v1/projects/{id}") suspend fun project(@Path("id") id: String): Project
    @PATCH("api/v1/projects/{id}") suspend fun patchProject(@Path("id") id: String, @Body body: ProjectPatch): Project
    @DELETE("api/v1/projects/{id}") suspend fun deleteProject(@Path("id") id: String, @Query("permanent") permanent: Boolean = false)
    @POST("api/v1/projects/{id}/restore") suspend fun restoreProject(@Path("id") id: String): Project
    @POST("api/v1/projects/{id}/duplicate") suspend fun duplicateProject(@Path("id") id: String): Project
    @GET("api/v1/projects/{id}/versions") suspend fun versions(@Path("id") id: String): List<ProjectVersion>
    @POST("api/v1/projects/{id}/versions/{v}/restore") suspend fun restoreVersion(@Path("id") id: String, @Path("v") version: Int): Project
    @GET("api/v1/projects/{id}/scripts") suspend fun scriptVersions(@Path("id") id: String): List<ScriptVersion>
    @POST("api/v1/projects/{id}/scripts/{v}/activate") suspend fun activateScript(@Path("id") id: String, @Path("v") version: Int): JsonObject

    // scenes
    @POST("api/v1/projects/{id}/scenes") suspend fun addScene(@Path("id") projectId: String, @Body body: SceneInput, @Query("position") position: Int? = null): Scene
    @PATCH("api/v1/scenes/{id}") suspend fun editScene(@Path("id") id: String, @Body body: SceneInput): Scene
    @DELETE("api/v1/scenes/{id}") suspend fun deleteScene(@Path("id") id: String)
    @POST("api/v1/scenes/{id}/duplicate") suspend fun duplicateScene(@Path("id") id: String): Scene
    @POST("api/v1/projects/{id}/scenes/reorder") suspend fun reorderScenes(@Path("id") projectId: String, @Body body: ReorderRequest): List<Scene>

    // characters
    @GET("api/v1/characters") suspend fun characters(@Query("project_id") projectId: String? = null): List<Character>
    @POST("api/v1/characters") suspend fun createCharacter(@Body body: CharacterInput): Character
    @PUT("api/v1/characters/{id}") suspend fun updateCharacter(@Path("id") id: String, @Body body: CharacterInput): Character
    @DELETE("api/v1/characters/{id}") suspend fun deleteCharacter(@Path("id") id: String)
    @POST("api/v1/projects/{pid}/characters/{cid}") suspend fun attachCharacter(@Path("pid") projectId: String, @Path("cid") characterId: String)

    // generation jobs
    @POST("api/v1/scripts/generate") suspend fun generateScript(@Body body: ScriptGenerateRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/scripts/rewrite") suspend fun rewriteScript(@Body body: ScriptRewriteRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/scripts/save") suspend fun saveScript(@Body body: ScriptSaveRequest): ScriptVersion
    @POST("api/v1/characters/generate") suspend fun generateCharacter(@Body body: CharacterGenerateRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/storyboards/generate") suspend fun generateStoryboard(@Body body: StoryboardRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/images/generate") suspend fun generateImages(@Body body: SceneIdsRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/videos/generate") suspend fun generateVideos(@Body body: SceneIdsRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/videos/quick-generate") suspend fun quickGenerate(@Body body: QuickGenerateRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/videos/regenerate-scene") suspend fun regenerateScene(@Body body: RegenerateSceneRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/videos/render") suspend fun render(@Body body: RenderRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/videos/sequel") suspend fun sequel(@Body body: SequelRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/audio/transcribe") suspend fun transcribe(@Body body: TranscribeRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/audio/to-video") suspend fun audioToVideo(@Body body: AudioToVideoRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/voices/generate") suspend fun generateVoice(@Body body: VoiceRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/voices/project") suspend fun generateProjectVoices(@Body body: SceneIdsRequest, @Header("Idempotency-Key") key: String): Job
    @POST("api/v1/lipsync/generate") suspend fun lipsync(@Body body: LipSyncRequest, @Header("Idempotency-Key") key: String): Job
    @GET("api/v1/jobs/{id}") suspend fun job(@Path("id") id: String): Job
    @GET("api/v1/jobs") suspend fun jobs(@Query("active") active: Boolean = false): List<Job>
    @POST("api/v1/jobs/{id}/cancel") suspend fun cancelJob(@Path("id") id: String): Job

    // series
    @GET("api/v1/series") suspend fun series(): List<Series>
    @GET("api/v1/series/{id}") suspend fun seriesDetail(@Path("id") id: String): Series

    // uploads & safety
    @Multipart
    @POST("api/v1/uploads") suspend fun upload(
        @Part file: MultipartBody.Part,
        @Part("contains_real_person") containsRealPerson: RequestBody,
        @Part("consent_confirmed") consentConfirmed: RequestBody,
        @Part("rights_confirmed") rightsConfirmed: RequestBody,
        @Part("purpose") purpose: RequestBody,
    ): Upload
    @POST("api/v1/reports") suspend fun report(@Body body: ReportRequest): JsonObject
}
