package com.shortdramamaker.ai.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** A draft that can be created and edited fully offline (also before registration).
 * `remoteId` is filled once synced; `dirty` marks edits not yet pushed. */
@Entity(tableName = "drafts", indices = [Index("remoteId")])
data class DraftEntity(
    @PrimaryKey val localId: String,
    val remoteId: String?,
    val title: String,
    val idea: String,
    val genre: String,
    val style: String,
    val durationS: Int,
    val language: String,
    val aspectRatio: String,
    val scriptJson: String?,
    val step: Int,
    val updatedAt: Long,
    val dirty: Boolean,
)

/** Last server copy of each project, so My Projects works offline. */
@Entity(tableName = "cached_projects")
data class CachedProjectEntity(
    @PrimaryKey val id: String,
    val json: String,
    val updatedAt: String,
    val status: String,
    val deleted: Boolean,
)

/** Jobs the app is watching, so progress resumes after process death. */
@Entity(tableName = "watched_jobs")
data class WatchedJobEntity(
    @PrimaryKey val jobId: String,
    val projectId: String?,
    val type: String,
    val createdAt: Long,
)
