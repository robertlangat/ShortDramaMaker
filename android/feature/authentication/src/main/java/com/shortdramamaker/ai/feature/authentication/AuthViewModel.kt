package com.shortdramamaker.ai.feature.authentication

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.domain.AuthRepository
import com.shortdramamaker.ai.core.domain.AuthState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AuthUiState(
    val email: String = "",
    val password: String = "",
    val name: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val info: String? = null,
    val acceptedTerms: Boolean = false,
)

@HiltViewModel
class AuthViewModel @Inject constructor(private val auth: AuthRepository) : ViewModel() {
    private val _ui = MutableStateFlow(AuthUiState())
    val ui: StateFlow<AuthUiState> = _ui.asStateFlow()
    val authState: StateFlow<AuthState> = auth.state
    val firebaseConfigured get() = auth.isFirebaseConfigured

    fun onEmail(v: String) = _ui.update { it.copy(email = v, error = null) }
    fun onPassword(v: String) = _ui.update { it.copy(password = v, error = null) }
    fun onName(v: String) = _ui.update { it.copy(name = v) }
    fun onTerms(v: Boolean) = _ui.update { it.copy(acceptedTerms = v) }

    private fun run(block: suspend () -> AppResult<Unit>, success: String? = null) {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, info = null) }
            when (val r = block()) {
                is AppResult.Success -> _ui.update { it.copy(busy = false, info = success) }
                is AppResult.Failure -> _ui.update { it.copy(busy = false, error = r.error.message) }
            }
        }
    }

    private fun valid(requireName: Boolean = false): Boolean {
        val s = _ui.value
        val err = when {
            !android.util.Patterns.EMAIL_ADDRESS.matcher(s.email.trim()).matches() -> "Enter a valid email address"
            s.password.length < 8 -> "Password must be at least 8 characters"
            requireName && s.name.isBlank() -> "Enter your name"
            requireName && !s.acceptedTerms -> "Please accept the Terms and Privacy Policy"
            else -> null
        }
        _ui.update { it.copy(error = err) }
        return err == null
    }

    fun signIn() { if (valid()) run({ auth.signIn(_ui.value.email, _ui.value.password) }) }
    fun register() {
        if (valid(true)) run({ auth.register(_ui.value.email, _ui.value.password, _ui.value.name) },
            "We sent a verification link to ${_ui.value.email}.")
    }
    fun google(idToken: String) = run({ auth.signInWithGoogle(idToken) })
    fun guest() = run({ auth.continueAsGuest() })
    fun reset() {
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(_ui.value.email.trim()).matches()) {
            _ui.update { it.copy(error = "Enter your email first") }; return
        }
        run({ auth.sendPasswordReset(_ui.value.email) }, "Password reset email sent.")
    }
    fun resendVerification() = run({ auth.resendVerification() }, "Verification email sent again.")
    fun checkVerified() = run({ auth.reloadUser() })
    fun signOut() = viewModelScope.launch { auth.signOut() }
    fun showError(msg: String) = _ui.update { it.copy(error = msg) }
}
