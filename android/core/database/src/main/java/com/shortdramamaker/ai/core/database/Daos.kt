package com.shortdramamaker.ai.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DraftDao {
    @Query("SELECT * FROM drafts ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<DraftEntity>>

    @Query("SELECT * FROM drafts WHERE localId = :id")
    suspend fun get(id: String): DraftEntity?

    @Query("SELECT * FROM drafts WHERE remoteId = :remoteId LIMIT 1")
    suspend fun byRemote(remoteId: String): DraftEntity?

    @Query("SELECT * FROM drafts WHERE dirty = 1")
    suspend fun dirty(): List<DraftEntity>

    @Upsert suspend fun upsert(draft: DraftEntity)

    @Query("DELETE FROM drafts WHERE localId = :id")
    suspend fun delete(id: String)
}

@Dao
interface ProjectCacheDao {
    @Query("SELECT * FROM cached_projects WHERE deleted = 0 ORDER BY updatedAt DESC")
    fun observe(): Flow<List<CachedProjectEntity>>

    @Upsert suspend fun upsertAll(items: List<CachedProjectEntity>)

    @Query("DELETE FROM cached_projects WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM cached_projects")
    suspend fun clear()
}

@Dao
interface WatchedJobDao {
    @Query("SELECT * FROM watched_jobs")
    suspend fun all(): List<WatchedJobEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(job: WatchedJobEntity)

    @Query("DELETE FROM watched_jobs WHERE jobId = :id")
    suspend fun remove(id: String)
}
