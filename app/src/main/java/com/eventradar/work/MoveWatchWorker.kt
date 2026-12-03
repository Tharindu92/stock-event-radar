package com.eventradar.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.eventradar.data.Exchange
import com.eventradar.data.Repository
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Every 15 minutes (the shortest Android allows in the background), but only while the US or
 * European markets are open: looks for big moves of your stocks and notifies at once, instead of
 * waiting for the hourly check. A few small price requests; Claude only when something moved.
 */
class MoveWatchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!marketsOpen()) return Result.success()
        return try {
            val repo = Repository(applicationContext)
            repo.checkBigMovesOnly()
            Notifier.notifyEvents(applicationContext, repo.store, repo.store.lastItems, post = true)
            Result.success()
        } catch (e: Exception) {
            Result.success() // the next run in 15 minutes tries again
        }
    }

    companion object {
        private const val WORK_NAME = "move-watch"

        /** Weekdays, between the European open and the US close (New York time 03:00–16:00). */
        fun marketsOpen(now: ZonedDateTime = ZonedDateTime.now(Exchange.US.zone)): Boolean {
            if (now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY) return false
            val ny = now.toLocalDateTime()
            val day = ny.toLocalDate()
            val euOpen = Exchange.XETRA.openNy(day)
            return !ny.isBefore(euOpen) && ny.isBefore(Exchange.US.closeNy(day).plusMinutes(15))
        }

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<MoveWatchWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
