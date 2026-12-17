package com.shortdramamaker.ai.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.database.DraftDao
import com.shortdramamaker.ai.core.database.DraftEntity
import com.shortdramamaker.ai.core.domain.DraftRepository
import com.shortdramamaker.ai.core.domain.LocalDraft
import com.shortdramamaker.ai.core.domain.SettingsRepository
import com.shortdramamaker.ai.core.domain.ThemeMode
import com.shortdramamaker.ai.core.model.ProjectCreate
import com.shortdramamaker.ai.core.model.Script
import com.shortdramamaker.ai.core.network.ApiService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DraftRepositoryImpl @Inject constructor(
    private val dao: DraftDao,
    private val api: ApiService,
    private val json: Json,
) : DraftRepository {
    private fun DraftEntity.toDomain() = LocalDraft(
        localId, remoteId, title, idea, genre, style, durationS, language, aspectRatio,
        scriptJson?.let { runCatching { json.decodeFromString(Script.serializer(), it) }.getOrNull() },
        step, updatedAt, dirty,
    )

    private fun LocalDraft.toEntity() = DraftEntity(
        localId, remoteId, title, idea, genre, style, durationS, language, aspectRatio,
        script?.let { json.encodeToString(Script.serializer(), it) }, step, updatedAt, dirty,
    )

    override fun observe(): Flow<List<LocalDraft>> = dao.observeAll().map { l -> l.map { it.toDomain() } }
    override suspend fun get(localId: String) = dao.get(localId)?.toDomain()
    override suspend fun save(draft: LocalDraft) =
        dao.upsert(draft.copy(updatedAt = System.currentTimeMillis(), dirty = true).toEntity())
    override suspend fun delete(localId: String) = dao.delete(localId)

    override suspend fun sync(): Int {
        var n = 0
        for (d in dao.dirty()) {
            val draft = d.toDomain()
            val result = safeCall {
                val remoteId = draft.remoteId ?: api.createProject(
                    ProjectCreate(title = draft.title.ifBlank { "Untitled drama" }, idea = draft.idea,
                        genre = draft.genre, style = draft.style, targetDurationS = draft.durationS,
                        aspectRatio = draft.aspectRatio),
                ).id
                val script = draft.script
                if (script != null && script.validate().isEmpty()) {
                    api.saveScript(com.shortdramamaker.ai.core.model.ScriptSaveRequest(remoteId, script, "offline edit"))
                }
                remoteId
            }
            if (result is AppResult.Success) {
                dao.upsert(draft.copy(remoteId = result.data, dirty = false).toEntity())
                n++
            }
        }
        return n
    }
}

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val store: DataStore<Preferences>,
) : SettingsRepository {
    private val onboardingKey = booleanPreferencesKey("onboarding_done")
    private val themeKey = stringPreferencesKey("theme_mode")

    override val onboardingDone: Flow<Boolean> = store.data.map { it[onboardingKey] ?: false }
    override val themeMode: Flow<ThemeMode> = store.data.map { p ->
        p[themeKey]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM
    }

    override suspend fun setOnboardingDone() {
        store.edit { it[onboardingKey] = true }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[themeKey] = mode.name }
    }
}
