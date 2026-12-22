package com.chanuka.fitch.ui.components

import com.chanuka.fitch.Repo
import com.chanuka.fitch.data.DownloadJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Deleting with a way back: the files go only after a few seconds without Undo. If Fitch is closed before that, nothing is deleted. */
class Trash(private val repo: Repo) {
    private val state = MutableStateFlow<DownloadJob?>(null)
    val pending: StateFlow<DownloadJob?> = state

    fun put(job: DownloadJob) {
        // One at a time: a second delete finishes the first.
        val before = state.value
        state.value = job
        repo.appScope.launch {
            if (before != null && before.id != job.id) repo.delete(before)
            delay(6000)
            if (state.compareAndSet(job, null)) repo.delete(job)
        }
    }

    fun undo() { state.value = null }
}
