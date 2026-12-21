package de.juli1.localfoodinventory.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Tägliche Hintergrund-Prüfung auf abgelaufene Artikel. */
class ExpiryWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return runCatching {
            ExpiryNotifier.checkAndNotify(applicationContext)
            Result.success()
        }.getOrElse { Result.retry() }
    }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ExpiryWorker>(24, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "lfi_expiry_check",
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}