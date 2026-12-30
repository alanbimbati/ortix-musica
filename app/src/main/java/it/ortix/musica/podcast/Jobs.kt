// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Lavori in secondo piano: aggiornamento dei feed, sincronizzazione, backup del giorno. */
object Jobs {
    private const val REFRESH = "ortix-podcast-refresh"
    private const val MAINTENANCE = "ortix-podcast-maintenance"

    fun schedule(context: Context) {
        val work = WorkManager.getInstance(context)
        if (Podcasts.network && Podcasts.autoRefresh) {
            work.enqueueUniquePeriodicWork(
                REFRESH, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RefreshWorker>(12, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build()
            )
        } else {
            work.cancelUniqueWork(REFRESH)
        }
        // Ogni ora: sincronizza se è acceso, e il primo giro del giorno fa il backup.
        work.enqueueUniquePeriodicWork(
            MAINTENANCE, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<MaintenanceWorker>(1, TimeUnit.HOURS).build()
        )
    }

    fun refreshNow(context: Context) {
        if (!Podcasts.network) return
        WorkManager.getInstance(context).enqueueUniqueWork(
            "$REFRESH-now", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<RefreshWorker>().build()
        )
    }

    suspend fun maintain() {
        if (Podcasts.sync) Sync.ifEnabled()
        val day = TimeUnit.HOURS.toMillis(20)
        if (Sync.folder() != null && System.currentTimeMillis() - Podcasts.lastBackup > day) {
            runCatching { Sync.backup() }
        }
    }
}

class RefreshWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        Podcasts.init(applicationContext)
        Feeds.refresh()
        Sync.ifEnabled()
        return Result.success()
    }
}

class MaintenanceWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        Podcasts.init(applicationContext)
        Jobs.maintain()
        return Result.success()
    }
}
