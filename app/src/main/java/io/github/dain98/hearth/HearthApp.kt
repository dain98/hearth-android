package io.github.dain98.hearth

import android.annotation.SuppressLint
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.dain98.hearth.data.Hearth
import io.github.dain98.hearth.data.Reminders
import io.github.dain98.hearth.data.Store
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val REMINDERS = "reminders"
private const val DAILY_ID = 1
private const val ACTIVITY_ID = 2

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
            // Include every unread activity batch when this phone signs out or opts out.
            NotificationManagerCompat.from(this).cancelAll()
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
        // Only the daily summary replaces its predecessor.
        val tag = if (id == ACTIVITY_ID) UUID.randomUUID().toString() else null
        notifications.notify(tag, id, NotificationCompat.Builder(app, channel)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("Hearth").setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(tap).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
    }
}
