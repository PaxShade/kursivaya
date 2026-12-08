package com.smartfitness.app.data.local

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.AlarmClock
import androidx.core.app.NotificationCompat
import com.smartfitness.app.data.model.DailyWorkoutSchedule
import com.smartfitness.app.data.model.LocationType
import com.smartfitness.app.data.model.TrainingLocation

object GymAlarmHelper {

    private const val CHANNEL_ID = "smartfit_gym_reminders"

    /**
     * Создаёт будильник в стандартном приложении «Часы» Android на время начала сборов.
     */
    fun setSystemPrepAlarm(
        context: Context,
        location: TrainingLocation,
        schedule: DailyWorkoutSchedule
    ): Boolean {
        val prepTime = schedule.prepStartTime(location)
        val label = if (location.type == LocationType.GYM) {
            "Пора собираться в «${location.name}»! Выход в ${schedule.formatLeave(location)}"
        } else {
            "Пора готовиться к тренировке («${location.name}» в ${schedule.formatStart()})"
        }

        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, prepTime.hour)
            putExtra(AlarmClock.EXTRA_MINUTES, prepTime.minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Отправляет локальное уведомление-напоминание о плане на сегодня.
     */
    fun showReminderNotification(
        context: Context,
        location: TrainingLocation,
        schedule: DailyWorkoutSchedule
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Напоминания о тренировках",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Уведомления о сборах и выходе в спортзал"
            }
            manager.createNotificationChannel(channel)
        }

        val text = if (location.type == LocationType.GYM) {
            "Начать сборы в ${schedule.formatPrep(location)}, выход в ${schedule.formatLeave(location)}, старт в ${schedule.formatStart()}."
        } else {
            "Тренировка запланирована на ${schedule.formatStart()} (${location.name})."
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("План на день: ${location.name}")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        runCatching { manager.notify(1001, notification) }
    }
}