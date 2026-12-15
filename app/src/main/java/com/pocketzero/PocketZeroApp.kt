package com.pocketzero

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.DataMaintenance
import com.pocketzero.data.work.RetentionWorker
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class PocketZeroApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var categories: CategoryRepository
    @Inject lateinit var maintenance: DataMaintenance

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        maintenance.receiptsDir = java.io.File(filesDir, "receipts")
        scope.launch {
            categories.seedDefaults()
            runCatching { maintenance.recheckCaptures() }
            runCatching { maintenance.enrichHistory() }
            runCatching { maintenance.linkAccounts() }
        }
        RetentionWorker.schedule(this)
    }
}
