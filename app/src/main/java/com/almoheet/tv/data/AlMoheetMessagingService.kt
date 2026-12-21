package com.almoheet.tv.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.almoheet.tv.R
import com.almoheet.tv.ui.HomeActivity
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class AlMoheetMessagingService : FirebaseMessagingService() {

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)

        val title = remoteMessage.notification?.title ?: remoteMessage.data["title"] ?: "المحيط TV"
        val body = remoteMessage.notification?.body ?: remoteMessage.data["body"] ?: "إشعار جديد من إدارة المحيط TV"
        val channelId = remoteMessage.data["channelId"] ?: ""

        showTvNotification(title, body, channelId)
    }

    private fun showTvNotification(title: String, body: String, channelId: String) {
        val intent = Intent(this, HomeActivity::class.java).apply {
            putExtra("CHANNEL_ID", channelId)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificationChannelId = "almoheet_tv_fcm_channel"
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                notificationChannelId,
                "تنبيهات المحيط TV المباشرة",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "إشعارات المباريات والأحداث الحية والمحتوى الجديد"
            }
            notificationManager.createNotificationChannel(channel)
        }

        val notificationBuilder = NotificationCompat.Builder(this, notificationChannelId)
            .setSmallIcon(R.drawable.ic_logo_wave)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)

        notificationManager.notify(System.currentTimeMillis().toInt(), notificationBuilder.build())
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
    }
}
