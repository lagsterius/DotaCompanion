package com.dotacompanion

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.work.CacheRefreshWorker
import com.dotacompanion.work.LiveMatchWorker
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@HiltAndroidApp
class DotaCompanionApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var preferencesRepository: PreferencesRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        CacheRefreshWorker.enqueue(this)
        appScope.launch {
            val enabled = preferencesRepository.notificationsEnabled.first()
            val interval = preferencesRepository.pollIntervalMinutes.first()
            if (enabled) {
                LiveMatchWorker.enqueue(this@DotaCompanionApp, interval.coerceAtLeast(15))
            }
        }
    }
}
