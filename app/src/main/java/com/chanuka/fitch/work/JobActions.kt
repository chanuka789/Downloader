package com.chanuka.fitch.work

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The Pause and Cancel buttons in the download notification. Not reachable from other apps. */
class JobActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("job", -1).takeIf { it >= 0 } ?: return
        when (intent.action) { PAUSE -> Jobs.pause(context, id); CANCEL -> Jobs.cancel(context, id) }
    }

    companion object {
        const val PAUSE = "com.chanuka.fitch.PAUSE"
        const val CANCEL = "com.chanuka.fitch.CANCEL"
        fun intent(context: Context, action: String, id: Long): PendingIntent = PendingIntent.getBroadcast(
            context, (id * 2 + if (action == PAUSE) 1 else 0).toInt(),
            Intent(context, JobActions::class.java).setAction(action).putExtra("job", id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
