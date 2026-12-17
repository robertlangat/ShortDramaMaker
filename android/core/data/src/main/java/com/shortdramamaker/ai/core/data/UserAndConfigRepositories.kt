package com.shortdramamaker.ai.core.data

import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.common.onSuccess
import com.shortdramamaker.ai.core.domain.ConfigRepository
import com.shortdramamaker.ai.core.domain.TemplateRepository
import com.shortdramamaker.ai.core.domain.UserRepository
import com.shortdramamaker.ai.core.model.AppNotification
import com.shortdramamaker.ai.core.model.CreditPackages
import com.shortdramamaker.ai.core.model.CreditTransaction
import com.shortdramamaker.ai.core.model.DeviceTokenRequest
import com.shortdramamaker.ai.core.model.PurchaseVerifyRequest
import com.shortdramamaker.ai.core.model.RemoteConfig
import com.shortdramamaker.ai.core.model.Template
import com.shortdramamaker.ai.core.model.User
import com.shortdramamaker.ai.core.model.UserPatch
import com.shortdramamaker.ai.core.network.ApiService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UserRepositoryImpl @Inject constructor(private val api: ApiService) : UserRepository {
    private val _user = MutableStateFlow<User?>(null)
    override val user: StateFlow<User?> = _user

    override suspend fun refresh() = safeCall { api.me() }.onSuccess { _user.value = it }
    override suspend fun updateProfile(displayName: String?, trainingOptIn: Boolean?) =
        safeCall { api.updateMe(UserPatch(displayName, trainingOptIn)) }.onSuccess { _user.value = it }
    override suspend fun claimDailyReward(): AppResult<CreditTransaction> =
        safeCall { api.dailyReward() }.onSuccess { refresh() }
    override suspend fun transactions() = safeCall { api.transactions() }
    override suspend fun notifications(): AppResult<List<AppNotification>> = safeCall { api.notifications() }
    override suspend fun registerPushToken(token: String) = safeCall { api.registerDevice(DeviceTokenRequest(token)) }
    override suspend fun packages(): AppResult<CreditPackages> = safeCall { api.packages() }
    override suspend fun verifyPurchase(productId: String, token: String, kind: String) =
        safeCall { api.verifyPurchase(PurchaseVerifyRequest(productId, token, kind)) }.onSuccess { refresh() }
}

@Singleton
class ConfigRepositoryImpl @Inject constructor(private val api: ApiService) : ConfigRepository {
    private val _config = MutableStateFlow(RemoteConfig())
    override val config: StateFlow<RemoteConfig> = _config
    override suspend fun refresh() = safeCall { api.config() }.onSuccess { _config.value = it }
}

@Singleton
class TemplateRepositoryImpl @Inject constructor(private val api: ApiService) : TemplateRepository {
    override suspend fun templates(kind: String?, featured: Boolean?, sort: String): AppResult<List<Template>> =
        safeCall { api.templates(kind, featured, sort) }
    override suspend fun markUsed(id: String) = safeCall { api.useTemplate(id) }
}
