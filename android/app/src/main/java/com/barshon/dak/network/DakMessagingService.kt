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
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Firebase Cloud Messaging service (`DakMessagingService`) for broadcast update announcements:
 * - Automatically subscribes all devices to topic `"all_players"`.
 * - Displays update & announcement notifications and opens Google Play Store (`market://details?id=com.barshon.dak`) when tapped.
 * - `clickUrl` is allowlisted to Dak's own destinations only
 *   ([BluetoothProtocol.isAllowedClickUrl]); anything else falls back
 *   to the Play Store listing, even if the Firebase project is abused.
 */
class DakMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        subscribeToAllPlayersTopic(applicationContext)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        // FCM can start the process without MainActivity: App Check is
        // installed in DakApplication, and re-asserted here defensively.
        runCatching {
            if (FirebaseApp.getApps(applicationContext).isEmpty()) {
                FirebaseApp.initializeApp(applicationContext)
            }
            com.google.firebase.appcheck.FirebaseAppCheck.getInstance()
                .installAppCheckProviderFactory(AppCheckProvider.factory())
        }
        // Server payload is untrusted input (project abuse): cap
        // title/body lengths and drop blank/whitespace-only values
        // to the defaults instead of rendering an empty or
        // screen-filling notification.
        val title = (message.notification?.title
            ?: message.data["title"]
            ?: message.data["updateTitle"])
            ?.trim()?.take(MAX_TITLE_CHARS)?.takeIf { it.isNotBlank() }
            ?: "DAK — Update Available"
        val body = (message.notification?.body
            ?: message.data["body"]
            ?: message.data["message"]
            ?: message.data["updateMessage"])
            ?.trim()?.take(MAX_BODY_CHARS)?.takeIf { it.isNotBlank() }
            ?: "Tap to update DAK on Google Play for the latest multiplayer and gameplay improvements."
        val targetUrl = message.data["clickUrl"]
            ?.takeIf { it.length <= MAX_CLICK_URL_CHARS && BluetoothProtocol.isAllowedClickUrl(it) }

        showUpdateNotification(
            context = applicationContext,
            title = title,
            body = body,
            customUrl = targetUrl,
        )
    }

    companion object {
        const val TOPIC_ALL_PLAYERS = "all_players"
        const val CHANNEL_ID = "dak_updates_channel"
        private const val CHANNEL_NAME = "DAK Updates & Announcements"
        private const val NOTIFICATION_ID = 4202
        private const val PACKAGE_ID = "com.barshon.dak"
        private const val MAX_TITLE_CHARS = 80
        private const val MAX_BODY_CHARS = 500
        private const val MAX_CLICK_URL_CHARS = 2048

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Notifications for new DAK game updates and multiplayer announcements"
                }
                nm.createNotificationChannel(channel)
            }
        }

        fun subscribeToAllPlayersTopic(context: Context? = null) {
            runCatching {
                if (context != null) {
                    ensureNotificationChannel(context)
                    if (FirebaseApp.getApps(context).isEmpty()) {
                        FirebaseApp.initializeApp(context)
                    }
                }
                FirebaseMessaging.getInstance().subscribeToTopic(TOPIC_ALL_PLAYERS)
            }
        }

        fun handleNotificationTapIntentIfPresent(context: Context, intent: Intent?): Boolean {
            val extras = intent?.extras ?: return false
            // MainActivity is exported, so ANY app can send it an intent
            // with forged extras. The old "dak_open_play_store" boolean
            // and "clickUrl" extra were therefore spoofable trust: both
            // are removed. A genuine FCM notification-payload tap carries
            // google.message_id / gcm.notification.body and now always
            // opens Dak's own Play Store listing; a custom clickUrl is
            // only honored on the server-sent data-payload path
            // (onMessageReceived), never from activity extras.
            val isFcmNotificationTap =
                extras.containsKey("google.message_id") ||
                    extras.containsKey("gcm.notification.body")
            if (!isFcmNotificationTap) return false

            intent.removeExtra("google.message_id")
            intent.removeExtra("gcm.notification.body")
            intent.removeExtra("dak_open_play_store")
            intent.removeExtra("clickUrl")
            openPlayStore(context)
            return true
        }

        fun buildPlayStoreIntent(context: Context, customUrl: String? = null): Intent {
            if (!customUrl.isNullOrBlank() && BluetoothProtocol.isAllowedClickUrl(customUrl)) {
                return Intent(Intent.ACTION_VIEW, Uri.parse(customUrl.trim())).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PACKAGE_ID")).apply {
                setPackage("com.android.vending")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return if (marketIntent.resolveActivity(context.packageManager) != null) {
                marketIntent
            } else {
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$PACKAGE_ID"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        }

        fun openPlayStore(context: Context, customUrl: String? = null) {
            runCatching {
                context.startActivity(buildPlayStoreIntent(context, customUrl))
            }.onFailure {
                runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://play.google.com/store/apps/details?id=$PACKAGE_ID"),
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
            ensureNotificationChannel(context)

            val tapIntent = buildPlayStoreIntent(context, customUrl)
            val pendingIntent = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val cappedTitle = title.trim().take(MAX_TITLE_CHARS)
                .ifBlank { "DAK — Update Available" }
            val cappedBody = body.trim().take(MAX_BODY_CHARS)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_dak_launcher)
                .setContentTitle(cappedTitle)
                .setContentText(cappedBody)
                .setStyle(NotificationCompat.BigTextStyle().bigText(cappedBody))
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
