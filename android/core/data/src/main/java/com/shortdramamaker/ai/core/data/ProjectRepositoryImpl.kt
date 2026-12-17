package com.shortdramamaker.ai.core.data

import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.common.map
import com.shortdramamaker.ai.core.common.onSuccess
import com.shortdramamaker.ai.core.database.CachedProjectEntity
import com.shortdramamaker.ai.core.database.ProjectCacheDao
import com.shortdramamaker.ai.core.domain.ProjectRepository
import com.shortdramamaker.ai.core.model.CharacterInput
import com.shortdramamaker.ai.core.model.Project
import com.shortdramamaker.ai.core.model.ProjectCreate
import com.shortdramamaker.ai.core.model.ProjectPatch
import com.shortdramamaker.ai.core.model.ReorderRequest
import com.shortdramamaker.ai.core.model.ReportRequest
import com.shortdramamaker.ai.core.model.SceneInput
import com.shortdramamaker.ai.core.model.Script
import com.shortdramamaker.ai.core.model.ScriptSaveRequest
import com.shortdramamaker.ai.core.network.ApiService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProjectRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val cache: ProjectCacheDao,
    private val json: Json,
) : ProjectRepository {

    override fun observeCached(): Flow<List<Project>> = cache.observe().map { rows ->
        rows.mapNotNull { runCatching { json.decodeFromString(Project.serializer(), it.json) }.getOrNull() }
    }

    private suspend fun cacheAll(items: List<Project>) = cache.upsertAll(items.map {
        CachedProjectEntity(it.id, json.encodeToString(Project.serializer(), it.copy(scenes = emptyList(), script = null)),
            it.updatedAt, it.status, it.deletedAt != null)
    })

    override suspend fun list(filter: String, query: String?, sort: String) =
        safeCall { api.projects(filter, query, sort) }.onSuccess { if (filter == "all" && query == null) cacheAll(it) }

    override suspend fun get(id: String) = safeCall { api.project(id) }
    override suspend fun create(body: ProjectCreate) = safeCall { api.createProject(body) }
    override suspend fun patch(id: String, body: ProjectPatch) = safeCall { api.patchProject(id, body) }
    override suspend fun delete(id: String, permanent: Boolean) =
        safeCall { api.deleteProject(id, permanent) }.onSuccess { cache.delete(id) }
    override suspend fun restore(id: String) = safeCall { api.restoreProject(id) }
    override suspend fun duplicate(id: String) = safeCall { api.duplicateProject(id) }
    override suspend fun versions(id: String) = safeCall { api.versions(id) }
    override suspend fun restoreVersion(id: String, version: Int) = safeCall { api.restoreVersion(id, version) }
    override suspend fun scriptVersions(id: String) = safeCall { api.scriptVersions(id) }
    override suspend fun activateScriptVersion(id: String, version: Int) =
        safeCall { api.activateScript(id, version) }.map { }
    override suspend fun saveScript(projectId: String, script: Script, note: String?) =
        safeCall { api.saveScript(ScriptSaveRequest(projectId, script, note)) }
    override suspend fun addScene(projectId: String, input: SceneInput, position: Int?) =
        safeCall { api.addScene(projectId, input, position) }
    override suspend fun editScene(sceneId: String, input: SceneInput) = safeCall { api.editScene(sceneId, input) }
    override suspend fun deleteScene(sceneId: String) = safeCall { api.deleteScene(sceneId) }
    override suspend fun duplicateScene(sceneId: String) = safeCall { api.duplicateScene(sceneId) }
    override suspend fun reorderScenes(projectId: String, ids: List<String>) =
        safeCall { api.reorderScenes(projectId, ReorderRequest(ids)) }
    override suspend fun characters(projectId: String?) = safeCall { api.characters(projectId) }
    override suspend fun saveCharacter(id: String?, input: CharacterInput) = safeCall {
        if (id == null) api.createCharacter(input) else api.updateCharacter(id, input)
    }
    override suspend fun deleteCharacter(id: String) = safeCall { api.deleteCharacter(id) }
    override suspend fun attachCharacter(projectId: String, characterId: String) =
        safeCall { api.attachCharacter(projectId, characterId) }

    override suspend fun upload(
        file: File, mimeType: String, containsRealPerson: Boolean, consentConfirmed: Boolean,
        rightsConfirmed: Boolean, purpose: String,
    ) = safeCall {
        val text = "text/plain".toMediaType()
        api.upload(
            MultipartBody.Part.createFormData("file", file.name, file.asRequestBody(mimeType.toMediaType())),
            containsRealPerson.toString().toRequestBody(text),
            consentConfirmed.toString().toRequestBody(text),
            rightsConfirmed.toString().toRequestBody(text),
            purpose.toRequestBody(text),
        )
    }

    override suspend fun report(projectId: String?, reason: String, details: String?) =
        safeCall { api.report(ReportRequest(projectId, reason, details)) }.map { }
    override suspend fun series() = safeCall { api.series() }
    override suspend fun seriesDetail(id: String) = safeCall { api.seriesDetail(id) }
}
