package io.github.leoemaxie.revenant.android

import android.app.Application
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.leoemaxie.revenant.ui.presentation.BackgroundScan
import java.util.concurrent.TimeUnit

/** Owns the [AndroidServices] that the activity and the background worker share. */
class RevenantApplication : Application() {
    /** The one services instance for this process. */
    val services: AndroidServices by lazy { AndroidServices(this) }
}

/** Schedules the periodic background scan. 15 minutes is the platform minimum. */
object ScanScheduler {
    const val WORK_NAME: String = "revenant-scan"
    private const val INTERVAL_MINUTES = 15L

    /** Starts scanning in the background, or keeps the existing schedule. */
    fun schedule(context: Context) {
        val request =
            PeriodicWorkRequestBuilder<ScanWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Stops scanning in the background. */
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}

/**
 * Scans the vault while the app is closed and sends notices through the shared notifier. The scan
 * logic is [BackgroundScan], which is tested on the JVM; this class only maps its outcome. The
 * session mutex keeps it from overlapping with the open activity's own scans.
 */
class ScanWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val services = (applicationContext as RevenantApplication).services
        return when (BackgroundScan.run(services)) {
            BackgroundScan.Outcome.SCANNED -> {
                Result.success()
            }

            BackgroundScan.Outcome.RETRY -> {
                Result.retry()
            }

            BackgroundScan.Outcome.WATCH_OFF -> {
                ScanScheduler.cancel(applicationContext)
                Result.success()
            }

            BackgroundScan.Outcome.NO_VAULT -> {
                // Do not retry forever: tell the user once and stop until a folder is chosen again.
                if (services.hadVault()) services.notifyAccessLostOnce()
                ScanScheduler.cancel(applicationContext)
                Result.success()
            }
        }
    }
}
