package com.chanuka.fitch.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.chanuka.fitch.MainActivity
import com.chanuka.fitch.R

object Notifier {
    const val PROGRESS = "progress"
    const val DONE = "done"

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(PROGRESS, "Downloading", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun openApp(context: Context) = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.OPEN, "downloads"),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun progress(context: Context, title: String, line: String, progress: Float, id: Long) =
        NotificationCompat.Builder(context, PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_fitch)
            .setContentTitle(title)
            .setContentText(line)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(1000, (progress * 1000).toInt(), progress <= 0f)
            .setContentIntent(openApp(context))
            .addAction(0, "Pause", JobActions.intent(context, JobActions.PAUSE, id))
            .addAction(0, "Cancel", JobActions.intent(context, JobActions.CANCEL, id))
            .setColor(0xFFC05F3B.toInt())
            .build()

    fun done(context: Context, id: Long, title: String, line: String, uri: String?, mime: String?) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = if (uri != null) PendingIntent.getActivity(
            context, id.toInt(),
            Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        ) else openApp(context)
        val n = NotificationCompat.Builder(context, DONE)
            .setSmallIcon(R.drawable.ic_stat_fitch)
            .setContentTitle(title)
            .setContentText(line)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setColor(0xFFC05F3B.toInt())
            .build()
        NotificationManagerCompat.from(context).notify((10_000 + id).toInt(), n)
    }
}
