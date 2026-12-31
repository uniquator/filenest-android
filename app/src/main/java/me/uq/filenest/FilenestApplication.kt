package me.uq.filenest

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log
import com.google.android.gms.ads.MobileAds

class FilenestApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        MobileAds.initialize(this)
        createNotificationChannel()
        try {
            FilenestFirebaseMessagingService.fetchAndSaveToken(this)
        } catch (e: Exception) {
            Log.w("FilenestApp", "Firebase Messaging initialization skipped or failed: ${e.localizedMessage}")
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            "filenest_fcm_channel",
            "Filenest Notifications",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Channel for Filenest FCM Push Notifications"
        }
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannel(channel)
    }
}
