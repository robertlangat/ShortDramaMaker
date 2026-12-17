package com.shortdramamaker.ai.core.data

import com.shortdramamaker.ai.core.domain.AuthRepository
import com.shortdramamaker.ai.core.domain.ConfigRepository
import com.shortdramamaker.ai.core.domain.DraftRepository
import com.shortdramamaker.ai.core.domain.GenerationRepository
import com.shortdramamaker.ai.core.domain.ProjectRepository
import com.shortdramamaker.ai.core.domain.SettingsRepository
import com.shortdramamaker.ai.core.domain.TemplateRepository
import com.shortdramamaker.ai.core.domain.UserRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {
    @Binds abstract fun auth(impl: AuthRepositoryImpl): AuthRepository
    @Binds abstract fun user(impl: UserRepositoryImpl): UserRepository
    @Binds abstract fun config(impl: ConfigRepositoryImpl): ConfigRepository
    @Binds abstract fun templates(impl: TemplateRepositoryImpl): TemplateRepository
    @Binds abstract fun projects(impl: ProjectRepositoryImpl): ProjectRepository
    @Binds abstract fun generation(impl: GenerationRepositoryImpl): GenerationRepository
    @Binds abstract fun drafts(impl: DraftRepositoryImpl): DraftRepository
    @Binds abstract fun settings(impl: SettingsRepositoryImpl): SettingsRepository
}
