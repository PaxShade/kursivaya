package com.smartfitness.app.data.local

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.smartfitness.app.MainActivity
import java.time.LocalDate
import kotlin.math.sqrt

/**
 * Периодическая тихая синхронизация аппаратного датчика через WorkManager.
 */
class StepSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val userKey = inputData.getString(KEY_USER) ?: "default"
        val manager = StepsManager(applicationContext, userKey)
        return try {
            if (!manager.isUsingAccelerometerMode() && manager.hasHardwareSensor && manager.hasActivityPermission()) {
                manager.syncHardwareStepsNow()
            }
            Result.success()
        } finally {
            manager.release()
        }
    }

    companion object {
        const val KEY_USER = "user_key"
    }
}

/**
 * Резервный фоновый сервис с распознаванием шагов по акселерометру (для телефонов без аппаратного шагомера).
 */
class StepCounterForegroundService : Service(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var stepsManager: StepsManager? = null
    private var threshold: Float = StepSensitivity.MEDIUM.threshold

    private val gravity = FloatArray(3)
    private var lastStepTimestampMs: Long = 0L
    private var userKey: String = "default"

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        userKey = intent?.getStringExtra(EXTRA_USER_KEY) ?: "default"
        stepsManager?.release()
        stepsManager = StepsManager(applicationContext, userKey).also { mgr ->
            threshold = mgr.state.value.sensitivity.threshold
        }

        val currentSteps = stepsManager?.state?.value?.getStepsForDate(LocalDate.now().toString()) ?: 0
        val notification = buildNotification(currentSteps)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        sensorManager.unregisterListener(this)
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel != null) {
            sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
        }

        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event ?: return
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return

        // Отделяем гравитацию фильтром нижних частот
        val alpha = 0.8f
        gravity[0] = alpha * gravity[0] + (1 - alpha) * event.values[0]
        gravity[1] = alpha * gravity[1] + (1 - alpha) * event.values[1]
        gravity[2] = alpha * gravity[2] + (1 - alpha) * event.values[2]

        val lx = event.values[0] - gravity[0]
        val ly = event.values[1] - gravity[1]
        val lz = event.values[2] - gravity[2]
        val linearMagnitude = sqrt(lx * lx + ly * ly + lz * lz)

        val now = System.currentTimeMillis()
        if (linearMagnitude > threshold && (now - lastStepTimestampMs) >= MIN_STEP_INTERVAL_MS) {
            lastStepTimestampMs = now
            val mgr = stepsManager ?: return
            mgr.addManualSteps(1)
            val totalToday = mgr.state.value.getStepsForDate(LocalDate.now().toString())
            updateNotification(totalToday)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        sensorManager.unregisterListener(this)
        stepsManager?.release()
        stepsManager = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Шагомер SmartFit",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Фоновый подсчёт шагов по акселерометру"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(stepsToday: Int): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val goal = stepsManager?.state?.value?.stepGoal ?: 8000

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Шагомер SmartFit активен")
            .setContentText("Сегодня: $stepsToday / $goal шагов")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun updateNotification(stepsToday: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(stepsToday))
    }

    companion object {
        private const val CHANNEL_ID = "smartfit_steps_channel"
        private const val NOTIFICATION_ID = 7701
        private const val MIN_STEP_INTERVAL_MS = 320L
        private const val ACTION_STOP = "com.smartfitness.app.STOP_STEP_SERVICE"
        private const val EXTRA_USER_KEY = "extra_user_key"

        fun start(context: Context, userKey: String) {
            val intent = Intent(context, StepCounterForegroundService::class.java)
                .putExtra(EXTRA_USER_KEY, userKey)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, StepCounterForegroundService::class.java))
        }
    }
}