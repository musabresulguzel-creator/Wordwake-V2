
package com.wordwake.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

class ScreenWakeService : Service() {

    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {

            if (
                intent?.action == Intent.ACTION_SCREEN_ON &&
                WordStore.isTrackingEnabled(this@ScreenWakeService)
            ) {
                WordStore.nextWord(this@ScreenWakeService)

                WordWidgetProvider.updateAll(this@ScreenWakeService)

                refreshCurrentWordDetails()

                if (WordStore.remainingCount(this@ScreenWakeService) < 25) {
                    OnlineWordSource.replenish(this@ScreenWakeService) {
                        WordWidgetProvider.updateAll(this@ScreenWakeService)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        createNotificationChannel()
        registerScreenReceiver()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        val notification = buildNotification()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        WordWidgetProvider.updateAll(this)

        refreshCurrentWordDetails()

        OnlineWordSource.replenish(this) {
            WordWidgetProvider.updateAll(this)
        }

        return START_STICKY
    }

    // Uygulama arayüzü açılmadan mevcut kelimenin
    // anlam, telaffuz ve örnek cümle bilgilerini yeniler.
    private fun refreshCurrentWordDetails() {

        val word = WordStore.currentWord(this) ?: return

        OnlineWordSource.details(this, word) {
                example, ipa, meaning ->

            WordWidgetProvider.updateAll(this@ScreenWakeService)
        }
    }

    private fun registerScreenReceiver() {

        if (receiverRegistered) return

        val filter = IntentFilter(Intent.ACTION_SCREEN_ON)

        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(
                screenReceiver,
                filter,
                Context.RECEIVER_NOT_EXPORTED
            )
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(screenReceiver, filter)
        }

        receiverRegistered = true
    }

    private fun createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            val channel = NotificationChannel(
                CHANNEL_ID,
                "Kelime güncelleme",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description =
                    "Telefon ekranı açıldığında WordWake kelime widget'ını günceller."

                setShowBadge(false)
            }

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {

        val openApp = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("WordWake aktif")
                .setContentText(
                    "Ekran açıldığında yeni kelime gösterilecek."
                )
                .setContentIntent(openApp)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build()

        } else {

            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("WordWake aktif")
                .setContentText(
                    "Ekran açıldığında yeni kelime gösterilecek."
                )
                .setContentIntent(openApp)
                .setOngoing(true)
                .build()
        }
    }

    override fun onDestroy() {

        if (receiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: IllegalArgumentException) {
            }

            receiverRegistered = false
        }

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "wordwake_screen_listener"
        const val NOTIFICATION_ID = 2401
    }
}
