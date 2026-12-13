package com.pocketzero

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import com.pocketzero.presentation.boot.BootAnimation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.notification.NotificationAccess
import com.pocketzero.presentation.MainViewModel
import com.pocketzero.presentation.components.Wordmark
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.navigation.MainNavigation
import com.pocketzero.presentation.onboarding.OnboardingScreen
import com.pocketzero.presentation.theme.PocketZeroTheme
import com.pocketzero.presentation.theme.Pz
import dagger.hilt.android.AndroidEntryPoint

private enum class Screen { LOADING, BOOT, ONBOARDING, LOCK, MAIN }

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = vm.onBackground()
            override fun onStart(owner: LifecycleOwner) = vm.onForeground()
        })
        setContent {
            PocketZeroTheme {
                val settings by vm.settings.collectAsStateWithLifecycle()
                val unlocked by vm.unlocked.collectAsStateWithLifecycle()
                // Set once the animation finishes in this session, so it can't replay before DataStore catches up.
                var bootDone by rememberSaveable { mutableStateOf(false) }
                val s = settings
                val screen = when {
                    s == null -> Screen.LOADING
                    !s.onboardingComplete && !s.bootAnimationSeen && !bootDone -> Screen.BOOT
                    !s.onboardingComplete -> Screen.ONBOARDING
                    s.biometricLock && !unlocked -> Screen.LOCK
                    else -> Screen.MAIN
                }
                Box(Modifier.fillMaxSize().background(Pz.colors.background)) {
                    AnimatedContent(screen, transitionSpec = { fadeIn(tween(450)) togetherWith fadeOut(tween(450)) }, label = "root") { current ->
                        when (current) {
                            // Plain black while settings load (a few ms), so nothing flashes before the animation.
                            Screen.LOADING -> Box(Modifier.fillMaxSize())
                            Screen.BOOT -> BootAnimation(onFinished = { bootDone = true; vm.markBootSeen() })
                            Screen.ONBOARDING -> OnboardingScreen(hiltViewModel(), hiltViewModel())
                            Screen.LOCK -> LockScreen()
                            Screen.MAIN -> MainNavigation()
                        }
                    }
                }
                LaunchedEffect(settings?.biometricLock) {
                    // Hide content from the recents screen and screenshots when the app lock is on.
                    if (settings?.biometricLock == true) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        NotificationAccess.requestRebind(this)
    }

    @androidx.compose.runtime.Composable
    private fun LockScreen() {
        LaunchedEffect(Unit) { authenticate() }
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Wordmark(style = Pz.type.display)
            Spacer(Modifier.height(24.dp))
            Text("LOCKED", style = Pz.type.label, color = Pz.colors.secondary)
            Spacer(Modifier.height(48.dp))
            PrimaryButton("Unlock", ::authenticate)
        }
    }

    private fun authenticate() {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = vm.onUnlocked()
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Pocket Zero")
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .build()
        prompt.authenticate(info)
    }
}
