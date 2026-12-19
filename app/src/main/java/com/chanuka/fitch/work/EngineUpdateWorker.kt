package com.chanuka.fitch.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.chanuka.fitch.Repo

/** Keeps yt-dlp current, because sites change often. Updates come only from yt-dlp's official GitHub releases. */
class EngineUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = Repo.get(applicationContext)
        return runCatching { repo.engines.update(repo.prefs.settings.value.nightlyEngine) }.fold({ Result.success() }, { Result.retry() })
    }
}
