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
import com.chanuka.fitch.Repo
import com.chanuka.fitch.data.Status
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * The download queue. The list itself is in the database; one background worker takes the waiting
 * downloads one after another, so stopping one never touches the others, and Instagram and
 * Facebook see a normal pace.
 */
object Jobs {
    private const val QUEUE = "fitch-queue"

    /** Wakes the queue. [restart] is for a changed Wi-Fi rule: what was running goes back in the queue and continues. */
    fun kick(context: Context, restart: Boolean = false) {
        val wifi = Repo.get(context).prefs.settings.value.wifiOnly
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(QUEUE, if (restart) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    fun cancel(context: Context, id: Long) = stop(context, id, Status.CANCELED)

    /** Keeps what was downloaded so far; [resume] goes on from there. */
    fun pause(context: Context, id: Long) = stop(context, id, Status.PAUSED)

    fun resume(context: Context, id: Long) {
        val repo = Repo.get(context)
        repo.appScope.launch { repo.db.downloads().requeue(id); kick(context) }
    }

    private fun stop(context: Context, id: Long, to: Status) {
        val repo = Repo.get(context)
        repo.appScope.launch {
            repo.db.downloads().stop(id, to.name)
            DownloadWorker.stopRunning(id)
            if (to == Status.CANCELED) DownloadWorker.workDir(context, id).let { d -> kotlinx.coroutines.delay(1500); if (repo.db.downloads().get(id)?.state == Status.CANCELED) d.deleteRecursively() }
        }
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
