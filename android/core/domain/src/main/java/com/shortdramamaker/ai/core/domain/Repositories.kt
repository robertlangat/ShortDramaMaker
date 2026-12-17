package com.shortdramamaker.ai.core.domain

import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.model.AppNotification
import com.shortdramamaker.ai.core.model.AudioToVideoRequest
import com.shortdramamaker.ai.core.model.Character
import com.shortdramamaker.ai.core.model.CharacterGenerateRequest
import com.shortdramamaker.ai.core.model.CharacterInput
import com.shortdramamaker.ai.core.model.CostEstimate
import com.shortdramamaker.ai.core.model.CreditPackages
import com.shortdramamaker.ai.core.model.CreditTransaction
import com.shortdramamaker.ai.core.model.Job
import com.shortdramamaker.ai.core.model.LipSyncRequest
import com.shortdramamaker.ai.core.model.Project
import com.shortdramamaker.ai.core.model.ProjectCreate
import com.shortdramamaker.ai.core.model.ProjectPatch
import com.shortdramamaker.ai.core.model.ProjectVersion
import com.shortdramamaker.ai.core.model.QuickGenerateRequest
import com.shortdramamaker.ai.core.model.RegenerateSceneRequest
import com.shortdramamaker.ai.core.model.RemoteConfig
import com.shortdramamaker.ai.core.model.RenderRequest
import com.shortdramamaker.ai.core.model.Scene
import com.shortdramamaker.ai.core.model.SceneInput
import com.shortdramamaker.ai.core.model.Script
import com.shortdramamaker.ai.core.model.ScriptGenerateRequest
import com.shortdramamaker.ai.core.model.ScriptRewriteRequest
import com.shortdramamaker.ai.core.model.ScriptVersion
import com.shortdramamaker.ai.core.model.SequelRequest
import com.shortdramamaker.ai.core.model.Series
import com.shortdramamaker.ai.core.model.Template
import com.shortdramamaker.ai.core.model.TranscribeRequest
import com.shortdramamaker.ai.core.model.Upload
import com.shortdramamaker.ai.core.model.User
import com.shortdramamaker.ai.core.model.VoiceRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

sealed interface AuthState {
    data object Loading : AuthState
    data object SignedOut : AuthState
    data class SignedIn(val uid: String, val email: String?, val isGuest: Boolean,
                        val emailVerified: Boolean) : AuthState
}

interface AuthRepository {
    val state: StateFlow<AuthState>
    val isFirebaseConfigured: Boolean
    suspend fun signIn(email: String, password: String): AppResult<Unit>
    suspend fun register(email: String, password: String, displayName: String): AppResult<Unit>
    suspend fun signInWithGoogle(idToken: String): AppResult<Unit>
    suspend fun continueAsGuest(): AppResult<Unit>
    suspend fun sendPasswordReset(email: String): AppResult<Unit>
    suspend fun resendVerification(): AppResult<Unit>
    suspend fun reloadUser(): AppResult<Unit>
    suspend fun signOut()
    suspend fun deleteAccount(): AppResult<Unit>
}

interface UserRepository {
    val user: StateFlow<User?>
    suspend fun refresh(): AppResult<User>
    suspend fun updateProfile(displayName: String?, trainingOptIn: Boolean?): AppResult<User>
    suspend fun claimDailyReward(): AppResult<CreditTransaction>
    suspend fun transactions(): AppResult<List<CreditTransaction>>
    suspend fun notifications(): AppResult<List<AppNotification>>
    suspend fun registerPushToken(token: String): AppResult<Unit>
    suspend fun packages(): AppResult<CreditPackages>
    suspend fun verifyPurchase(productId: String, token: String, kind: String): AppResult<CreditTransaction>
}

interface ConfigRepository {
    val config: StateFlow<RemoteConfig>
    suspend fun refresh(): AppResult<RemoteConfig>
}

interface TemplateRepository {
    suspend fun templates(kind: String? = null, featured: Boolean? = null,
                          sort: String = "featured"): AppResult<List<Template>>
    suspend fun markUsed(id: String): AppResult<Template>
}

interface ProjectRepository {
    fun observeCached(): Flow<List<Project>>
    suspend fun list(filter: String = "all", query: String? = null,
                     sort: String = "updated"): AppResult<List<Project>>
    suspend fun get(id: String): AppResult<Project>
    suspend fun create(body: ProjectCreate): AppResult<Project>
    suspend fun patch(id: String, body: ProjectPatch): AppResult<Project>
    suspend fun delete(id: String, permanent: Boolean = false): AppResult<Unit>
    suspend fun restore(id: String): AppResult<Project>
    suspend fun duplicate(id: String): AppResult<Project>
    suspend fun versions(id: String): AppResult<List<ProjectVersion>>
    suspend fun restoreVersion(id: String, version: Int): AppResult<Project>
    suspend fun scriptVersions(id: String): AppResult<List<ScriptVersion>>
    suspend fun activateScriptVersion(id: String, version: Int): AppResult<Unit>
    suspend fun saveScript(projectId: String, script: Script, note: String?): AppResult<ScriptVersion>
    suspend fun addScene(projectId: String, input: SceneInput, position: Int?): AppResult<Scene>
    suspend fun editScene(sceneId: String, input: SceneInput): AppResult<Scene>
    suspend fun deleteScene(sceneId: String): AppResult<Unit>
    suspend fun duplicateScene(sceneId: String): AppResult<Scene>
    suspend fun reorderScenes(projectId: String, ids: List<String>): AppResult<List<Scene>>
    suspend fun characters(projectId: String? = null): AppResult<List<Character>>
    suspend fun saveCharacter(id: String?, input: CharacterInput): AppResult<Character>
    suspend fun deleteCharacter(id: String): AppResult<Unit>
    suspend fun attachCharacter(projectId: String, characterId: String): AppResult<Unit>
    suspend fun upload(file: File, mimeType: String, containsRealPerson: Boolean,
                       consentConfirmed: Boolean, rightsConfirmed: Boolean,
                       purpose: String): AppResult<Upload>
    suspend fun report(projectId: String?, reason: String, details: String?): AppResult<Unit>
    suspend fun series(): AppResult<List<Series>>
    suspend fun seriesDetail(id: String): AppResult<Series>
}

interface GenerationRepository {
    suspend fun estimate(operation: String, durationS: Double, projectId: String? = null,
                         lipsync: Boolean = false): AppResult<CostEstimate>
    suspend fun generateScript(req: ScriptGenerateRequest): AppResult<Job>
    suspend fun rewriteScript(req: ScriptRewriteRequest): AppResult<Job>
    suspend fun generateCharacter(req: CharacterGenerateRequest): AppResult<Job>
    suspend fun generateStoryboard(projectId: String, images: Boolean = true): AppResult<Job>
    suspend fun generateImages(projectId: String, sceneIds: List<String>?): AppResult<Job>
    suspend fun generateVideos(projectId: String, sceneIds: List<String>?): AppResult<Job>
    suspend fun quickGenerate(req: QuickGenerateRequest): AppResult<Job>
    suspend fun regenerateScene(req: RegenerateSceneRequest): AppResult<Job>
    suspend fun render(req: RenderRequest): AppResult<Job>
    suspend fun sequel(req: SequelRequest): AppResult<Job>
    suspend fun transcribe(req: TranscribeRequest): AppResult<Job>
    suspend fun audioToVideo(req: AudioToVideoRequest): AppResult<Job>
    suspend fun voice(req: VoiceRequest): AppResult<Job>
    suspend fun projectVoices(projectId: String): AppResult<Job>
    suspend fun lipsync(req: LipSyncRequest): AppResult<Job>
    suspend fun job(id: String): AppResult<Job>
    suspend fun cancel(id: String): AppResult<Job>
    /** Emits job updates until it reaches a terminal state. */
    fun observe(id: String): Flow<AppResult<Job>>
    /** Keep watching in the background (WorkManager) and notify when finished. */
    suspend fun watchInBackground(job: Job)
}

data class LocalDraft(
    val localId: String,
    val remoteId: String?,
    val title: String,
    val idea: String,
    val genre: String,
    val style: String,
    val durationS: Int,
    val language: String,
    val aspectRatio: String,
    val script: Script?,
    val step: Int,
    val updatedAt: Long,
    val dirty: Boolean,
)

interface DraftRepository {
    fun observe(): Flow<List<LocalDraft>>
    suspend fun get(localId: String): LocalDraft?
    suspend fun save(draft: LocalDraft)
    suspend fun delete(localId: String)
    /** Push dirty drafts to the server; returns how many were synced. */
    suspend fun sync(): Int
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

interface SettingsRepository {
    val onboardingDone: Flow<Boolean>
    val themeMode: Flow<ThemeMode>
    suspend fun setOnboardingDone()
    suspend fun setThemeMode(mode: ThemeMode)
}
