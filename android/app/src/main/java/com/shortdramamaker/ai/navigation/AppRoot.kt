package com.shortdramamaker.ai.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shortdramamaker.ai.core.designsystem.AppLogoMark
import com.shortdramamaker.ai.core.designsystem.SdmColors
import com.shortdramamaker.ai.core.domain.AuthRepository
import com.shortdramamaker.ai.core.domain.AuthState
import com.shortdramamaker.ai.core.domain.SettingsRepository
import com.shortdramamaker.ai.feature.authentication.AuthScreen
import com.shortdramamaker.ai.feature.authentication.OnboardingScreen
import com.shortdramamaker.ai.feature.authentication.VerifyEmailScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class RootViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    val authState = auth.state
    val onboardingDone = settings.onboardingDone.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    fun finishOnboarding() = viewModelScope.launch { settings.setOnboardingDone() }
}

@Composable
fun AppRoot(googleWebClientId: String?, openProjectId: String?, onSignedIn: () -> Unit, vm: RootViewModel = hiltViewModel()) {
    val auth by vm.authState.collectAsStateWithLifecycle()
    val onboarded by vm.onboardingDone.collectAsStateWithLifecycle()
    var introDone by rememberSaveable { mutableStateOf(false) }
    var legalDoc by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when {
            !introDone -> AnimatedSplash { introDone = true }
            legalDoc != null -> LegalScreen(legalDoc!!) { legalDoc = null }
            onboarded == false -> OnboardingScreen(onFinished = vm::finishOnboarding)
            auth is AuthState.SignedOut -> AuthScreen(googleWebClientId, onOpenTerms = { legalDoc = "terms" },
                onOpenPrivacy = { legalDoc = "privacy" })
            auth is AuthState.SignedIn && !(auth as AuthState.SignedIn).emailVerified -> VerifyEmailScreen()
            auth is AuthState.SignedIn -> {
                LaunchedEffect((auth as AuthState.SignedIn).uid) { onSignedIn() }
                MainScaffold(openProjectId)
            }
        }
    }
}

/** Animated brand intro shown after the system splash (logo pops, rotates in, title fades up). */
@Composable
fun AnimatedSplash(onDone: () -> Unit) {
    val scale = remember { Animatable(0.4f) }
    val rotation = remember { Animatable(-25f) }
    var showTitle by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        launch { rotation.animateTo(0f, tween(650, easing = FastOutSlowInEasing)) }
        scale.animateTo(1.12f, tween(450, easing = FastOutSlowInEasing))
        scale.animateTo(1f, tween(200))
        showTitle = true
        kotlinx.coroutines.delay(550)
        onDone()
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(SdmColors.MidnightBlack, SdmColors.Card))),
        contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AppLogoMark(Modifier.size(120.dp).scale(scale.value).rotate(rotation.value))
            Spacer(Modifier.height(20.dp))
            AnimatedVisibility(showTitle, enter = fadeIn(tween(300)), exit = fadeOut()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Short Drama Maker", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold,
                        color = SdmColors.White)
                    Text("Your ideas. On screen.", color = SdmColors.Muted, modifier = Modifier.alpha(0.9f))
                }
            }
        }
    }
}
