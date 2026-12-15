package com.example.services

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.EmergencyAlertConfig
import com.example.model.RemoteNotificationItem
import java.util.Locale

class EmergencyAlertManager(private val context: Context) {

    companion object {
        const val CHANNEL_EMERGENCY = "webpulse_emergency_alerts"
        const val CHANNEL_UPDATES = "webpulse_urgent_updates"
        const val CHANNEL_APP_UPDATE = "webpulse_app_updates"
        const val NOTIFICATION_ID_EMERGENCY = 9001
        const val NOTIFICATION_ID_APP_UPDATE = 9002
        const val EXTRA_OPEN_EMERGENCY = "open_emergency_popup"
        const val EXTRA_OPEN_NOTIFICATIONS = "open_notifications_panel"
        const val EXTRA_OPEN_APP_UPDATER = "open_app_updater"
    }

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: Pair<String, String>? = null

    init {
        ensureChannels()
        initTextToSpeech()
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val emergencyChannel = NotificationChannel(
                CHANNEL_EMERGENCY,
                "Emergency Voice & Popup Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Critical ISP emergency alerts with heads-up popup notification"
                enableVibration(true)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(emergencyChannel)

            val updatesChannel = NotificationChannel(
                CHANNEL_UPDATES,
                "Urgent Notices & Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Important service notices and panel updates"
            }
            nm.createNotificationChannel(updatesChannel)

            val appUpdateChannel = NotificationChannel(
                CHANNEL_APP_UPDATE,
                "App Updates (GitHub Releases)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority alerts when a newer Bangla IT APK release is published"
                enableVibration(true)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(appUpdateChannel)
        }
    }

    private fun initTextToSpeech() {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    pendingSpeech?.let { (text, lang) ->
                        pendingSpeech = null
                        speakNow(text, lang)
                    }
                }
            }
        }
    }

    fun speakAnnouncement(text: String, languageTag: String = "bn-BD") {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        if (ttsReady) {
            speakNow(cleanText, languageTag)
        } else {
            pendingSpeech = cleanText to languageTag
        }
    }

    private fun speakNow(text: String, languageTag: String) {
        val engine = tts ?: return
        runCatching {
            val preferredLocale = Locale.forLanguageTag(languageTag.ifBlank { "bn-BD" })
            val result = engine.setLanguage(preferredLocale)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.US)
            }
            engine.setSpeechRate(0.95f)
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "emergency_${System.currentTimeMillis()}")
        }
    }

    fun stopVoice() {
        runCatching { tts?.stop() }
    }

    fun postPersistentEmergencyNotification(alert: EmergencyAlertConfig) {
        if (!hasNotificationPermission()) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_EMERGENCY, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_EMERGENCY,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_EMERGENCY)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("EMERGENCY: ${alert.title}")
            .setContentText(alert.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.message))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_EMERGENCY, notification)
        }
    }

    fun cancelEmergencyNotification() {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_EMERGENCY)
        }
    }

    fun postUrgentNoticeNotification(item: RemoteNotificationItem) {
        if (!hasNotificationPermission()) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_NOTIFICATIONS, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            item.id.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(item.title)
            .setContentText(item.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(item.message))
            .setPriority(if (item.isUrgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(item.id.hashCode(), notification)
        }
    }

    fun postAppUpdateNotification(info: AppUpdateInfo) {
        if (!hasNotificationPermission()) return
        val strictlyNewer = info.isUpdateAvailable && AppUpdaterService.isStrictUpdateAvailable(
            currentVersionName = info.installedVersionName,
            currentVersionCode = info.installedVersionCode,
            remoteVersionName = info.remoteVersionName,
            remoteVersionCode = info.remoteVersionCode,
            hasExplicitRemoteVersionCode = info.hasRemoteVersionCode
        )
        if (!strictlyNewer) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_APP_UPDATER, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_APP_UPDATE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notesSnippet = info.resolvedChangelogLines()
            .take(3)
            .joinToString(" • ")
            .take(220)

        val title = "নতুন ভার্সন এভেলেবল, ইউ ক্যান আপডেট নাউ"
        val notification = NotificationCompat.Builder(context, CHANNEL_APP_UPDATE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText("New Version: ${info.formattedNewVersion()} • $notesSnippet")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Current Version: ${info.formattedCurrentVersion()}\nNew Version: ${info.formattedNewVersion()}\n$notesSnippet"
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_APP_UPDATE, notification)
        }
    }

    fun cancelAppUpdateNotification() {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_APP_UPDATE)
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun areNotificationsEnabled(): Boolean {
        val osEnabled = runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(true)
        return hasNotificationPermission() && osEnabled
    }

    fun shutdown() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
            tts = null
        }
    }
}
