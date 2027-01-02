package io.github.dain98.hearth

import android.annotation.SuppressLint
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.dain98.hearth.data.Hearth
import io.github.dain98.hearth.data.UnreadActivity
import io.github.dain98.hearth.data.Reminders
import io.github.dain98.hearth.data.Store
import java.time.Instant
import java.util.concurrent.TimeUnit

private const val REMINDERS = "reminders"
private const val DAILY_ID = 1
private const val ACTIVITY_ID = 2
private const val UNREAD = "hearth.unread"

class HearthApp : Application() {
    val hearth by lazy { Hearth(Store(noBackupFilesDir), schedule = ::schedule) }

    private fun schedule(phone: Reminders) {
        val work = WorkManager.getInstance(this)
        if (phone.on) {
            val minutes = if (phone.activity) 15L else 60L
            val request = PeriodicWorkRequestBuilder<ReminderWorker>(minutes, TimeUnit.MINUTES).build()
            work.enqueueUniquePeriodicWork(REMINDERS, ExistingPeriodicWorkPolicy.UPDATE, request)
        } else {
            work.cancelUniqueWork(REMINDERS)
            val notifications = NotificationManagerCompat.from(this)
            notifications.cancel(DAILY_ID)
            notifications.cancel(ACTIVITY_ID)
        }
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as HearthApp
        app.hearth.checkReminders(Instant.now()) { daily, activity ->
            if (daily != null) post(DAILY_ID, REMINDERS, "Chores and supplies", daily)
            if (activity != null) post(ACTIVITY_ID, "activity", "House activity", activity)
        }
        return Result.success()
    }

    @SuppressLint("MissingPermission") // The phone switch requests permission; consume alerts even if it's since been revoked.
    private fun post(id: Int, channel: String, name: String, text: String) {
        val app = applicationContext
        val notifications = NotificationManagerCompat.from(app)
        if (!notifications.areNotificationsEnabled()) return
        notifications.createNotificationChannel(NotificationChannel(channel, name, NotificationManager.IMPORTANCE_DEFAULT))
        val tap = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(app, channel)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("Hearth").setContentIntent(tap)
            .setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        // Android owns the unread state: a tap or dismissal removes the previous summary.
        val body = if (id == ACTIVITY_ID) {
            val previous = app.getSystemService(NotificationManager::class.java).activeNotifications
                .firstOrNull { it.id == ACTIVITY_ID && it.tag == null }?.notification
            val unread = UnreadActivity(previous?.extras?.getStringArrayList(UNREAD).orEmpty(), previous?.number ?: 0).append(text)
            builder.setNumber(unread.count).addExtras(Bundle().apply { putStringArrayList(UNREAD, ArrayList(unread.lines)) })
            unread.summary()
        } else text
        builder.setContentText(body.lineSequence().first()).setStyle(NotificationCompat.BigTextStyle().bigText(body))
        notifications.notify(id, builder.build())
    }
}
