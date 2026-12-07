package com.barshon.dak.network

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.barshon.dak.R
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Firebase Cloud Messaging service (`DakMessagingService`) for broadcast update announcements:
 * - Automatically subscribes all devices to topic `"all_players"`.
 * - Displays update & announcement notifications and opens Google Play Store when tapped.
 */
class DakMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        subscribeToAllPlayersTopic()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val title = message.notification?.title
            ?: message.data["title"]
            ?: message.data["updateTitle"]
            ?: "DAK — Update Available"
        val body = message.notification?.body
            ?: message.data["body"]
            ?: message.data["message"]
            ?: message.data["updateMessage"]
            ?: "Tap to update DAK on Google Play for the latest multiplayer and gameplay improvements."
        val targetUrl = message.data["clickUrl"]?.takeIf { RemoteAdConfig.isSafeHttpUrl(it) }

        showUpdateNotification(
            context = applicationContext,
            title = title,
            body = body,
            customUrl = targetUrl,
        )
    }

    companion object {
        const val TOPIC_ALL_PLAYERS = "all_players"
        private const val CHANNEL_ID = "dak_updates_channel"
        private const val CHANNEL_NAME = "DAK Updates & Announcements"
        private const val NOTIFICATION_ID = 4202

        fun subscribeToAllPlayersTopic() {
            runCatching {
                FirebaseMessaging.getInstance().subscribeToTopic(TOPIC_ALL_PLAYERS)
            }
        }

        fun buildPlayStoreIntent(context: Context, customUrl: String? = null): Intent {
            if (!customUrl.isNullOrBlank() && RemoteAdConfig.isSafeHttpUrl(customUrl)) {
                return Intent(Intent.ACTION_VIEW, Uri.parse(customUrl.trim())).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            val pkg = context.packageName
            val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
                setPackage("com.android.vending")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return if (marketIntent.resolveActivity(context.packageManager) != null) {
                marketIntent
            } else {
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$pkg"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        }

        fun openPlayStore(context: Context, customUrl: String? = null) {
            runCatching {
                context.startActivity(buildPlayStoreIntent(context, customUrl))
            }.onFailure {
                val pkg = context.packageName
                runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://play.google.com/store/apps/details?id=$pkg"),
                        ).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }
            }
        }

        fun showUpdateNotification(
            context: Context,
            title: String,
            body: String,
            customUrl: String? = null,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return
            }

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Notifications for new DAK game updates and multiplayer announcements"
                }
                nm.createNotificationChannel(channel)
            }

            val tapIntent = buildPlayStoreIntent(context, customUrl)
            val pendingIntent = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_dak_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            runCatching {
                nm.notify(NOTIFICATION_ID, notification)
            }
        }
    }
}
