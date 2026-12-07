package com.dotacompanion

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.dotacompanion.data.IdleDataPrefetcher
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.notifications.NotificationDeepLink
import com.dotacompanion.ui.navigation.DotaAppNav
import com.dotacompanion.ui.settings.applyLanguage
import com.dotacompanion.ui.theme.DotaCompanionTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var preferencesRepository: PreferencesRepository
    @Inject lateinit var idleDataPrefetcher: IdleDataPrefetcher

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* no-op */ }

    private var pendingDeepLink by mutableStateOf<NotificationDeepLink?>(null)

    private val processObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            idleDataPrefetcher.start(lifecycleScope)
        }

        override fun onStop(owner: LifecycleOwner) {
            idleDataPrefetcher.stop()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        pendingDeepLink = NotificationDeepLink.fromIntent(intent)
        NotificationDeepLink.clearFromIntent(intent)
        ProcessLifecycleOwner.get().lifecycle.addObserver(processObserver)
        lifecycleScope.launch {
            val tag = preferencesRepository.languageTag.first()
            if (tag != "system") {
                applyLanguage(this@MainActivity, tag)
            }
        }
        setContent {
            DotaCompanionTheme {
                DotaAppNav(
                    pendingDeepLink = pendingDeepLink,
                    onDeepLinkConsumed = { pendingDeepLink = null },
                )
            }
        }
    }

    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(processObserver)
        idleDataPrefetcher.stop()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink = NotificationDeepLink.fromIntent(intent)
        NotificationDeepLink.clearFromIntent(intent)
    }

    private fun requestNotificationPermissionIfNeeded() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
