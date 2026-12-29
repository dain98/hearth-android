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
import io.github.dain98.hearth.core.House
import io.github.dain98.hearth.core.reminderFor
import io.github.dain98.hearth.data.Hearth
import io.github.dain98.hearth.data.Reminders
import io.github.dain98.hearth.data.Screen
import io.github.dain98.hearth.data.Store
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class HearthApp : Application() {
    private val store by lazy { Store(noBackupFilesDir) }
    val hearth by lazy { Hearth(store) }
    val reminders get() = store.reminders

    fun remind(on: Boolean) {
        store.reminders = Reminders(on, reminders.sentOn)
        val work = WorkManager.getInstance(this)
        if (on) work.enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.HOURS).build())
        else work.cancelUniqueWork(DAILY)
    }

    fun reminded(date: String) { store.reminders = reminders.copy(sentOn = date) }

    private companion object { const val DAILY = "reminders" }
}

/** The day to remind about, or null if it's too early or already done. */
fun reminderDue(house: House, now: Instant, sentOn: String?): String? {
    val there = now.atZone(runCatching { ZoneId.of(house.timezone) }.getOrDefault(ZoneId.systemDefault()))
    val date = there.toLocalDate().toString()
    return date.takeIf { there.hour >= house.reminderHour && it != sentOn }
}

/** Runs every hour or so, and speaks up at most once a day. Uses the last house it saw if the server can't be reached. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @SuppressLint("MissingPermission") // Without it Android drops the notification, and the switch asks for it.
    override suspend fun doWork(): Result {
        val app = applicationContext as HearthApp
        if (!app.reminders.on) return Result.success()
        if (app.hearth.screen.value is Screen.Starting) app.hearth.start() else app.hearth.refresh()
        val house = (app.hearth.screen.value as? Screen.Home)?.house ?: return Result.success()
        val date = reminderDue(house, Instant.now(), app.reminders.sentOn) ?: return Result.success()
        val text = reminderFor(house, date)
        if (text != null) {
            app.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Chores and supplies", NotificationManager.IMPORTANCE_DEFAULT))
            val tap = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            NotificationManagerCompat.from(app).notify(1, NotificationCompat.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle("Hearth").setContentText(text.lineSequence().first())
                .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(tap).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
        }
        app.reminded(date)
        return Result.success()
    }

    private companion object { const val CHANNEL = "reminders" }
}
