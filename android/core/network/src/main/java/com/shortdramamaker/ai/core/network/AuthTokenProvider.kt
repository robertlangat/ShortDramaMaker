package com.shortdramamaker.ai.core.network

import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/** Supplies the bearer token for API calls. Uses Firebase when google-services.json is
 * configured; debug builds without Firebase fall back to a local dev identity that the
 * backend only accepts with AUTH_MODE=dev. Release builds never use dev tokens. */
@Singleton
class AuthTokenProvider @Inject constructor() {
    @Volatile var devIdentity: String? = null

    val firebaseAvailable: Boolean
        get() = runCatching { FirebaseApp.getInstance() }.isSuccess

    suspend fun token(forceRefresh: Boolean = false): String? {
        if (firebaseAvailable) {
            val user = FirebaseAuth.getInstance().currentUser ?: return null
            return runCatching { user.getIdToken(forceRefresh).await().token }.getOrNull()
        }
        return if (BuildConfig.DEBUG) devIdentity?.let { "dev:$it" } else null
    }
}
