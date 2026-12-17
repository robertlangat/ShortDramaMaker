package com.shortdramamaker.ai.core.data

import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.database.WatchedJobDao
import com.shortdramamaker.ai.core.database.WatchedJobEntity
import com.shortdramamaker.ai.core.domain.GenerationRepository
import com.shortdramamaker.ai.core.model.AudioToVideoRequest
import com.shortdramamaker.ai.core.model.CharacterGenerateRequest
import com.shortdramamaker.ai.core.model.Job
import com.shortdramamaker.ai.core.model.LipSyncRequest
import com.shortdramamaker.ai.core.model.QuickGenerateRequest
import com.shortdramamaker.ai.core.model.RegenerateSceneRequest
import com.shortdramamaker.ai.core.model.RenderRequest
import com.shortdramamaker.ai.core.model.SceneIdsRequest
import com.shortdramamaker.ai.core.model.ScriptGenerateRequest
import com.shortdramamaker.ai.core.model.ScriptRewriteRequest
import com.shortdramamaker.ai.core.model.SequelRequest
import com.shortdramamaker.ai.core.model.StoryboardRequest
import com.shortdramamaker.ai.core.model.TranscribeRequest
import com.shortdramamaker.ai.core.model.VoiceRequest
import com.shortdramamaker.ai.core.network.ApiService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GenerationRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val watched: WatchedJobDao,
    private val scheduler: JobWatchScheduler,
) : GenerationRepository {
    /** A fresh idempotency key per user action: a network retry of the same call
     * (OkHttp / user double-tap within the same request) can't create a second paid job. */
    private fun key() = UUID.randomUUID().toString()

    override suspend fun estimate(operation: String, durationS: Double, projectId: String?, lipsync: Boolean) =
        safeCall { api.estimate(operation, durationS, projectId, lipsync) }

    override suspend fun generateScript(req: ScriptGenerateRequest) = safeCall { api.generateScript(req, key()) }
    override suspend fun rewriteScript(req: ScriptRewriteRequest) = safeCall { api.rewriteScript(req, key()) }
    override suspend fun generateCharacter(req: CharacterGenerateRequest) = safeCall { api.generateCharacter(req, key()) }
    override suspend fun generateStoryboard(projectId: String, images: Boolean) =
        safeCall { api.generateStoryboard(StoryboardRequest(projectId, images), key()) }
    override suspend fun generateImages(projectId: String, sceneIds: List<String>?) =
        safeCall { api.generateImages(SceneIdsRequest(projectId, sceneIds), key()) }
    override suspend fun generateVideos(projectId: String, sceneIds: List<String>?) =
        safeCall { api.generateVideos(SceneIdsRequest(projectId, sceneIds), key()) }
    override suspend fun quickGenerate(req: QuickGenerateRequest) = safeCall { api.quickGenerate(req, key()) }
    override suspend fun regenerateScene(req: RegenerateSceneRequest) = safeCall { api.regenerateScene(req, key()) }
    override suspend fun render(req: RenderRequest) = safeCall { api.render(req, key()) }
    override suspend fun sequel(req: SequelRequest) = safeCall { api.sequel(req, key()) }
    override suspend fun transcribe(req: TranscribeRequest) = safeCall { api.transcribe(req, key()) }
    override suspend fun audioToVideo(req: AudioToVideoRequest) = safeCall { api.audioToVideo(req, key()) }
    override suspend fun voice(req: VoiceRequest) = safeCall { api.generateVoice(req, key()) }
    override suspend fun projectVoices(projectId: String) =
        safeCall { api.generateProjectVoices(SceneIdsRequest(projectId, null), key()) }
    override suspend fun lipsync(req: LipSyncRequest) = safeCall { api.lipsync(req, key()) }
    override suspend fun job(id: String) = safeCall { api.job(id) }
    override suspend fun cancel(id: String) = safeCall { api.cancelJob(id) }

    override fun observe(id: String): Flow<AppResult<Job>> = flow {
        var wait = 1_500L
        while (true) {
            val r = job(id)
            emit(r)
            if (r is AppResult.Success && r.data.isTerminal) break
            delay(wait)
            wait = (wait * 1.3).toLong().coerceAtMost(8_000L)
        }
    }

    override suspend fun watchInBackground(job: Job) {
        if (job.isTerminal) return
        watched.add(WatchedJobEntity(job.id, job.projectId, job.type, System.currentTimeMillis()))
        scheduler.schedule()
    }
}
