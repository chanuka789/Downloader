package com.chanuka.fitch.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

object Jobs {
    fun name(id: Long) = "download-$id"

    /** Downloads run one after another (a queue), so Instagram and Facebook see a normal pace. */
    fun enqueue(context: Context, id: Long) {
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.JOB_ID to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(name(id))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("fitch-queue", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    fun cancel(context: Context, id: Long) {
        DownloadWorker.cancelRunning(id)
        WorkManager.getInstance(context).cancelAllWorkByTag(name(id))
    }

    /** Checks for a new yt-dlp once a week on Wi-Fi or mobile data. */
    fun scheduleEngineUpdates(context: Context, on: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!on) { wm.cancelUniqueWork("engine-update"); return }
        val req = PeriodicWorkRequestBuilder<EngineUpdateWorker>(7, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork("engine-update", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}
