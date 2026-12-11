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
import com.pocketzero.presentation.components.DotLoader
import com.pocketzero.presentation.components.DotMatrixText
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.navigation.MainNavigation
import com.pocketzero.presentation.onboarding.OnboardingScreen
import com.pocketzero.presentation.theme.PocketZeroTheme
import com.pocketzero.presentation.theme.Pz
import dagger.hilt.android.AndroidEntryPoint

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
                Box(Modifier.fillMaxSize().background(Pz.colors.background)) {
                    val s = settings
                    when {
                        s == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { DotLoader() }
                        !s.onboardingComplete -> OnboardingScreen(hiltViewModel(), hiltViewModel())
                        s.biometricLock && !unlocked -> LockScreen()
                        else -> MainNavigation()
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
            DotMatrixText("PZ", dot = 8.dp, gap = 2.dp)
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
