package com.example.data.media

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.Calendar
import java.util.concurrent.TimeUnit

class DownloadScheduler(context: Context) {

    private val workManager = WorkManager.getInstance(context.applicationContext)

    fun enqueueImmediateBatch(
        mediaIds: List<String>,
        wifiOnly: Boolean
    ) {
        if (mediaIds.isEmpty()) return

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<MediaDownloadWorker>()
            .setConstraints(constraints)
            .setInputData(
                workDataOf(
                    MediaDownloadWorker.KEY_MEDIA_IDS to mediaIds.toTypedArray(),
                    MediaDownloadWorker.KEY_INCLUDE_BOOKMARKED to false
                )
            )
            .addTag(TAG_IMMEDIATE_BATCH)
            .build()

        workManager.enqueueUniqueWork(
            UNIQUE_IMMEDIATE_WORK,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }

    fun scheduleOvernightBatch(
        hour: Int,
        minute: Int,
        wifiOnly: Boolean,
        chargingOnly: Boolean
    ): Long {
        val nextRunMillis = computeNextRunMillis(hour, minute)
        val delayMillis = (nextRunMillis - System.currentTimeMillis()).coerceAtLeast(1_000L)

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(chargingOnly)
            .build()

        val request = OneTimeWorkRequestBuilder<MediaDownloadWorker>()
            .setConstraints(constraints)
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    MediaDownloadWorker.KEY_INCLUDE_BOOKMARKED to true
                )
            )
            .addTag(TAG_OVERNIGHT_BATCH)
            .build()

        workManager.enqueueUniqueWork(
            UNIQUE_OVERNIGHT_WORK,
            ExistingWorkPolicy.REPLACE,
            request
        )
        return nextRunMillis
    }

    fun cancelOvernightSchedule() {
        workManager.cancelUniqueWork(UNIQUE_OVERNIGHT_WORK)
    }

    fun cancelAllActiveDownloads() {
        workManager.cancelUniqueWork(UNIQUE_IMMEDIATE_WORK)
    }

    fun computeNextRunMillis(hour: Int, minute: Int): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (target.timeInMillis <= now.timeInMillis) {
            target.add(Calendar.DAY_OF_YEAR, 1)
        }
        return target.timeInMillis
    }

    companion object {
        const val UNIQUE_IMMEDIATE_WORK = "offline_yt_immediate_batch"
        const val UNIQUE_OVERNIGHT_WORK = "offline_yt_overnight_batch"
        const val TAG_IMMEDIATE_BATCH = "immediate_batch"
        const val TAG_OVERNIGHT_BATCH = "overnight_batch"
    }
}
