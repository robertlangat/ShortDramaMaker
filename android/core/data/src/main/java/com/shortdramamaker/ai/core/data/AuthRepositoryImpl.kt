package com.shortdramamaker.ai.core.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.shortdramamaker.ai.core.common.AppError
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.domain.AuthRepository
import com.shortdramamaker.ai.core.domain.AuthState
import com.shortdramamaker.ai.core.network.ApiService
import com.shortdramamaker.ai.core.network.AuthTokenProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val tokens: AuthTokenProvider,
    private val api: ApiService,
) : AuthRepository {
    override val isFirebaseConfigured: Boolean get() = tokens.firebaseAvailable
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    override val state: StateFlow<AuthState> = _state

    init {
        if (isFirebaseConfigured) {
            FirebaseAuth.getInstance().addAuthStateListener { auth -> publish(auth) }
        } else {
            _state.value = AuthState.SignedOut
        }
    }

    private fun publish(auth: FirebaseAuth) {
        val u = auth.currentUser
        _state.value = if (u == null) AuthState.SignedOut else AuthState.SignedIn(
            uid = u.uid, email = u.email, isGuest = u.isAnonymous,
            emailVerified = u.isEmailVerified || u.isAnonymous ||
                u.providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID },
        )
    }

    private suspend fun firebase(block: suspend (FirebaseAuth) -> Unit): AppResult<Unit> {
        if (!isFirebaseConfigured) return AppResult.Failure(AppError.NotConfigured)
        return try {
            block(FirebaseAuth.getInstance())
            AppResult.Success(Unit)
        } catch (e: Exception) {
            AppResult.Failure(AppError.Validation(e.localizedMessage ?: "Authentication failed"))
        }
    }

    /** Debug builds without Firebase use a local identity understood by a dev backend. */
    private fun devSignIn(email: String?, guest: Boolean): AppResult<Unit> {
        val uid = "local-" + (email ?: UUID.randomUUID().toString())
        tokens.devIdentity = "$uid:${if (guest) "guest" else email}"
        _state.value = AuthState.SignedIn(uid, email, guest, emailVerified = true)
        return AppResult.Success(Unit)
    }

    override suspend fun signIn(email: String, password: String): AppResult<Unit> =
        if (!isFirebaseConfigured) devSignIn(email, false)
        else firebase { it.signInWithEmailAndPassword(email.trim(), password).await() }

    override suspend fun register(email: String, password: String, displayName: String) =
        if (!isFirebaseConfigured) devSignIn(email, false) else firebase { auth ->
            val current = auth.currentUser
            val credential = com.google.firebase.auth.EmailAuthProvider.getCredential(email.trim(), password)
            // A guest who registers keeps their uid (and drafts/credits) via account linking.
            val user = if (current?.isAnonymous == true) current.linkWithCredential(credential).await().user
            else auth.createUserWithEmailAndPassword(email.trim(), password).await().user
            user?.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(displayName).build())?.await()
            user?.sendEmailVerification()?.await()
        }

    override suspend fun signInWithGoogle(idToken: String) = firebase { auth ->
        val cred = GoogleAuthProvider.getCredential(idToken, null)
        val current = auth.currentUser
        if (current?.isAnonymous == true) current.linkWithCredential(cred).await()
        else auth.signInWithCredential(cred).await()
    }

    override suspend fun continueAsGuest(): AppResult<Unit> =
        if (!isFirebaseConfigured) devSignIn(null, true)
        else firebase { it.signInAnonymously().await() }

    override suspend fun sendPasswordReset(email: String) =
        firebase { it.sendPasswordResetEmail(email.trim()).await() }

    override suspend fun resendVerification() =
        firebase { it.currentUser?.sendEmailVerification()?.await() }

    override suspend fun reloadUser() = firebase { auth ->
        auth.currentUser?.reload()?.await()
        publish(auth)
    }

    override suspend fun signOut() {
        tokens.devIdentity = null
        if (isFirebaseConfigured) FirebaseAuth.getInstance().signOut() else _state.value = AuthState.SignedOut
    }

    override suspend fun deleteAccount(): AppResult<Unit> {
        // Server deletes projects, media and the Firebase user; then sign out locally.
        val r = safeCall { api.deleteAccount() }
        if (r is AppResult.Success) signOut()
        return r
    }
}
