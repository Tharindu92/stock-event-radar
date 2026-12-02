package com.eventradar.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.eventradar.data.Repository
import java.util.concurrent.TimeUnit

/**
 * Runs about every hour. Refreshes only when something is going on (a report within 7 days,
 * yesterday's report still reacting, or a guess waiting for its result), otherwise every 6 hours.
 * Sends the morning heads-up plus AI-guess / after-hours / result notifications.
 */
class DailyCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        val repo = Repository(applicationContext)
        val store = repo.store
        val busy = store.lastItems.any { it.daysUntil in -3..7 } || store.predictions.any { !it.resolved }
        val stale = System.currentTimeMillis() - store.lastRefreshMillis > TimeUnit.HOURS.toMillis(6)
        val items = if (busy || stale) repo.refresh(background = true).items
        else store.lastItems.also { runCatching { repo.checkBigMovesOnly() } } // cheap: a few requests
        if (System.currentTimeMillis() - store.exploreRefreshMillis > TimeUnit.HOURS.toMillis(6)) {
            runCatching { repo.refreshExplore() }
        }
        if (!Notifier.isQuietHours()) Notifier.notifyUpcoming(applicationContext, store, items)
        Notifier.notifyEvents(applicationContext, store, items, post = true)
        Result.success()
    } catch (e: Exception) {
        if (runAttemptCount < 3) Result.retry() else Result.failure()
    }

    companion object {
        private const val WORK_NAME = "daily-earnings-check"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<DailyCheckWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()

            // UPDATE replaces the old once-a-day schedule on phones that already have it.
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
