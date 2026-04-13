package com.example.batteryguard

import android.app.*
import android.content.*
import android.media.RingtoneManager
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

class BatteryMonitorService : Service() {

    companion object {
        const val CHANNEL_FOREGROUND = "bg_service"
        const val CHANNEL_ALERT_SOUND = "alert_sound"
        const val CHANNEL_ALERT_VIBRATION = "alert_vibration"
        const val NOTIF_ID_FOREGROUND = 1
        const val NOTIF_ID_ALERT = 2

        const val PREF_NAME = "battery_guard"
        const val PREF_THRESHOLD = "threshold"
        const val PREF_INTERVAL = "interval_minutes"
        const val PREF_ALERT_TYPE = "alert_type"
        const val PREF_ENABLED = "service_enabled"

        const val ALERT_SOUND = 0
        const val ALERT_VIBRATION = 1
        const val ALERT_BOTH = 2
    }

    private val handler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null
    private var isRepeatScheduled = false
    private var currentLevel = -1
    private var isCharging = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_BATTERY_CHANGED) return

            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            currentLevel = (level * 100f / scale).toInt()

            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                         status == BatteryManager.BATTERY_STATUS_FULL

            val prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val threshold = prefs.getInt(PREF_THRESHOLD, 80)

            if (isCharging && currentLevel >= threshold) {
                if (!isRepeatScheduled) startRepeating()
            } else {
                stopRepeating()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID_FOREGROUND, buildForegroundNotification())
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
        stopRepeating()
    }

    override fun onBind(intent: Intent?) = null

    private fun startRepeating() {
        isRepeatScheduled = true
        fireAlert()
        scheduleNext()
    }

    private fun scheduleNext() {
        val prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val intervalMs = prefs.getInt(PREF_INTERVAL, 5) * 60_000L

        repeatRunnable = Runnable {
            val threshold = prefs.getInt(PREF_THRESHOLD, 80)
            if (isCharging && currentLevel >= threshold) {
                fireAlert()
                scheduleNext()
            } else {
                isRepeatScheduled = false
            }
        }
        handler.postDelayed(repeatRunnable!!, intervalMs)
    }

    private fun stopRepeating() {
        repeatRunnable?.let { handler.removeCallbacks(it) }
        repeatRunnable = null
        isRepeatScheduled = false
    }

    private fun fireAlert() {
        val prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val alertType = prefs.getInt(PREF_ALERT_TYPE, ALERT_BOTH)

        // Vibrate directly
        if (alertType == ALERT_VIBRATION || alertType == ALERT_BOTH) {
            val pattern = longArrayOf(0, 400, 200, 400, 200, 400)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                val vibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(pattern, -1)
                }
            }
        }

        // Show notification
        try {
            NotificationManagerCompat.from(this).notify(NOTIF_ID_ALERT, buildAlertNotification(alertType))
        } catch (_: SecurityException) {}
    }

    private fun buildAlertNotification(alertType: Int): Notification {
        val channel = if (alertType == ALERT_VIBRATION) CHANNEL_ALERT_VIBRATION else CHANNEL_ALERT_SOUND

        val openAppIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle("\ubc30\ud130\ub9ac \uacfc\ucda9\uc804 \uacbd\uace0 \u26a0\ufe0f")
            .setContentText("\ud604\uc7ac ${currentLevel}% \u2014 \ucda9\uc804 \ucf00\uc774\ube14\uc744 \ubd84\ub9ac\ud574 \uc8fc\uc138\uc694!")
            .setStyle(NotificationCompat.BigTextStyle()
                .bigText("\ud604\uc7ac \ubc30\ud130\ub9ac ${currentLevel}%\uc785\ub2c8\ub2e4.\n\ucda9\uc804 \ucf00\uc774\ube14\uc744 \ubd84\ub9ac\ud558\uc9c0 \uc54a\uc73c\uba74 \ucf00\uc774\ube14 \uc81c\uac70 \uc2dc\uae4c\uc9c0 \ub9e4 \ubd84\ub9c8\ub2e4 \uc54c\ub9bc\uc744 \ubc1b\uc2b5\ub2c8\ub2e4."))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(openAppIntent)
            .setAutoCancel(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .apply {
                if (alertType == ALERT_VIBRATION || alertType == ALERT_BOTH) {
                    setVibrate(longArrayOf(0, 400, 200, 400))
                }
            }
            .build()
    }

    private fun buildForegroundNotification(): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_FOREGROUND)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle("\ubc30\ud130\ub9ac \uac00\ub4dc \uc2e4\ud589 \uc911")
            .setContentText("\ubc30\ud130\ub9ac \ubaa8\ub2c8\ud130\ub9c1 \uc911...")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)

            nm.createNotificationChannel(NotificationChannel(
                CHANNEL_FOREGROUND, "\ubc30\ud130\ub9ac \uac00\ub4dc \uc11c\ube44\uc2a4",
                NotificationManager.IMPORTANCE_MIN
            ).apply { description = "\ubc31\uadf8\ub77c\uc6b4\ub4dc \uc11c\ube44\uc2a4 \uc0c1\ud0dc" })

            val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

            nm.createNotificationChannel(NotificationChannel(
                CHANNEL_ALERT_SOUND, "\uacbd\uace0 (\uc18c\ub9ac \ud3ec\ud568)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "\ucda9\uc804 \uacbd\uace0 - \uc18c\ub9ac"
                setSound(alarmSound, android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })

            nm.createNotificationChannel(NotificationChannel(
                CHANNEL_ALERT_VIBRATION, "\uacbd\uace0 (\uc9c4\ub3d9 \uc804\uc6a9)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "\ucda9\uc804 \uacbd\uace0 - \uc9c4\ub3d9"
                setSound(null, null)
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
        }
    }
}
