package com.shortdramamaker.ai.core.database

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Database(
    entities = [DraftEntity::class, CachedProjectEntity::class, WatchedJobEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun drafts(): DraftDao
    abstract fun projectCache(): ProjectCacheDao
    abstract fun watchedJobs(): WatchedJobDao
}

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "shortdramamaker.db").build()

    @Provides fun drafts(db: AppDatabase): DraftDao = db.drafts()
    @Provides fun projectCache(db: AppDatabase): ProjectCacheDao = db.projectCache()
    @Provides fun watchedJobs(db: AppDatabase): WatchedJobDao = db.watchedJobs()

    @Provides @Singleton
    fun settings(@ApplicationContext context: Context): DataStore<Preferences> = context.settingsStore
}
