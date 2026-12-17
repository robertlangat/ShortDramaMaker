package com.shortdramamaker.ai.feature.authentication

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.shortdramamaker.ai.core.designsystem.AppLogoMark
import com.shortdramamaker.ai.core.designsystem.ErrorBanner
import com.shortdramamaker.ai.core.designsystem.GradientButton
import com.shortdramamaker.ai.core.domain.AuthState
import kotlinx.coroutines.launch

@Composable
fun AuthScreen(
    googleWebClientId: String?,
    onOpenTerms: () -> Unit,
    onOpenPrivacy: () -> Unit,
    vm: AuthViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var registering by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AppLogoMark(Modifier.size(72.dp))
            Spacer(Modifier.height(16.dp))
            Text(if (registering) "Create your account" else "Welcome back", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(24.dp))
            if (!vm.firebaseConfigured) {
                Text("Developer mode: Firebase isn't configured, so sign-in is local to this debug build.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary,
                    textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
            }
            if (registering) {
                OutlinedTextField(ui.name, vm::onName, label = { Text("Name") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
            }
            OutlinedTextField(ui.email, vm::onEmail, label = { Text("Email") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(ui.password, vm::onPassword, label = { Text("Password") }, singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showPassword) "Hide password" else "Show password")
                    }
                },
                modifier = Modifier.fillMaxWidth())
            if (registering) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(ui.acceptedTerms, vm::onTerms)
                    Text("I agree to the ", style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onOpenTerms, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("Terms") }
                    Text(" and ", style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onOpenPrivacy, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("Privacy") }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = vm::reset) { Text("Forgot password?") }
                }
            }
            ui.error?.let { ErrorBanner(it, modifier = Modifier.padding(vertical = 8.dp)) }
            ui.info?.let { Text(it, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(vertical = 8.dp)) }
            Spacer(Modifier.height(8.dp))
            GradientButton(if (registering) "Create account" else "Sign in",
                onClick = { if (registering) vm.register() else vm.signIn() }, enabled = !ui.busy,
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            if (vm.firebaseConfigured && !googleWebClientId.isNullOrBlank()) {
                OutlinedButton(
                    onClick = { scope.launch { googleSignIn(context, googleWebClientId)?.let(vm::google) ?: vm.showError("Google sign-in was cancelled") } },
                    modifier = Modifier.fillMaxWidth().height(52.dp), enabled = !ui.busy,
                ) { Text("Continue with Google") }
                Spacer(Modifier.height(12.dp))
            }
            TextButton(onClick = { registering = !registering }) {
                Text(if (registering) "Already have an account? Sign in" else "New here? Create an account")
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            OutlinedButton(onClick = vm::guest, modifier = Modifier.fillMaxWidth().height(52.dp), enabled = !ui.busy) {
                Text("Explore as a guest")
            }
            Text("Guests get a small number of credits and can save drafts on this device. Sign up any time to keep your work.",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

private suspend fun googleSignIn(context: Context, webClientId: String): String? = runCatching {
    val option = GetGoogleIdOption.Builder().setFilterByAuthorizedAccounts(false).setServerClientId(webClientId).build()
    val result = CredentialManager.create(context).getCredential(context, GetCredentialRequest.Builder().addCredentialOption(option).build())
    val cred = result.credential
    if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        GoogleIdTokenCredential.createFrom(cred.data).idToken
    } else null
}.getOrNull()

@Composable
fun VerifyEmailScreen(vm: AuthViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val state by vm.authState.collectAsStateWithLifecycle()
    val email = (state as? AuthState.SignedIn)?.email.orEmpty()
    LaunchedEffect(Unit) { vm.checkVerified() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Icon(Icons.Outlined.MarkEmailRead, contentDescription = null, modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Verify your email", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text("Open the link we sent to $email, then come back here.", textAlign = TextAlign.Center)
        ui.error?.let { ErrorBanner(it, modifier = Modifier.padding(top = 12.dp)) }
        ui.info?.let { Text(it, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(top = 12.dp)) }
        Spacer(Modifier.height(24.dp))
        GradientButton("I've verified", onClick = vm::checkVerified, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = vm::resendVerification) { Text("Resend email") }
        TextButton(onClick = { vm.signOut() }) { Text("Use a different account") }
    }
}
