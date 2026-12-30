package com.echo.loomi

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.graphics.drawable.IconCompat
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.Base64
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes

object NotificationHelper {
    private const val ICON_SIZE = 384
    private const val CHANNEL_ID = "loomi_messages"
    private const val CHANNEL_NAME = "Loomi Messages"
    private const val CALL_CHANNEL_ID = "loomi_calls_silent"
    private const val CALL_CHANNEL_NAME = "Loomi Calls"
    private const val SERVICE_CHANNEL_ID = "loomi_system_sync"
    private const val SERVICE_CHANNEL_NAME = "Sync Process"
    private const val SOS_CHANNEL_ID = "loomi_sos_alerts"
    private const val SOS_CHANNEL_NAME = "Emergency SOS Alerts"
    const val MUSIC_CHANNEL_ID = "loomi_music_playback"
    private const val MUSIC_CHANNEL_NAME = "Music playback"
    const val KEY_TEXT_REPLY = "key_text_reply"

    /** The chat that is on screen now. No notification is shown for it. */
    @Volatile
    var openChatUid: String? = null

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            
            // 1. Channel for messages
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for new messages in Loomi"
            }
            manager.createNotificationChannel(channel)

            // 2. Channel for calls
            val callChannel = NotificationChannel(
                CALL_CHANNEL_ID,
                CALL_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for incoming calls"
                setSound(null, null) // CallRinger plays the ringtone
                enableVibration(true)
            }
            manager.createNotificationChannel(callChannel)

            // 3. Invisible background sync channel (Root Persistence)
            val serviceChannel = NotificationChannel(
                SERVICE_CHANNEL_ID,
                SERVICE_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_MIN // MIN importance is safer for keeping service alive while staying quiet
            ).apply {
                description = "System Synchronization"
                setShowBadge(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_SECRET
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
            }
            manager.createNotificationChannel(serviceChannel)

            // 4. SOS Alerts Channel (High Importance)
            val sosChannel = NotificationChannel(
                SOS_CHANNEL_ID,
                SOS_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Emergency SOS Alerts"
                enableVibration(true)
                setBypassDnd(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                enableLights(true)
                lightColor = android.graphics.Color.RED
            }
            manager.createNotificationChannel(sosChannel)

            // 5. Music playback transport controls (play/pause/next/previous)
            val musicChannel = NotificationChannel(
                MUSIC_CHANNEL_ID,
                MUSIC_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW // shows without a sound/heads-up popup
            ).apply {
                description = "Playback controls for the in-app music player"
                setShowBadge(false)
                setSound(null, null)
            }
            manager.createNotificationChannel(musicChannel)
        }
    }

    fun showSecurityNotification(context: Context, body: String) {
        val notification = NotificationCompat.Builder(context, SOS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("") // Empty title
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(2002, notification)
    }

    fun showSOSNotification(
        context: Context,
        senderName: String,
        email: String,
        battery: String,
        deviceModel: String,
        lat: Double,
        lon: Double,
        timestamp: Long
    ) {
        val notificationId = 3003
        val timeStr = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(timestamp))
        val bigText = """
        Name: $senderName
        Mail: $email
        Battery: $battery
        Device: $deviceModel
        Time: $timeStr
        """.trimIndent()
        
        val mapIntent = Intent(Intent.ACTION_VIEW).apply {
            data = android.net.Uri.parse("google.navigation:q=$lat,$lon")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        
        val pendingIntent = PendingIntent.getActivity(
            context, notificationId, mapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, SOS_CHANNEL_ID)
            .setSmallIcon(R.drawable.heart)
            .setStyle(NotificationCompat.BigTextStyle()
                .bigText(bigText)
                .setSummaryText("Emergency Required"))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true) // Now closes when tapped
            .setOngoing(false)   // Now can be swiped away/closed
            .setVibrate(longArrayOf(0, 1000, 500, 1000, 500, 1000))
            .setLights(0xFFFF0000.toInt(), 3000, 3000)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendingIntent) // Tapping the notification opens maps
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(notificationId, notification)
    }

    fun getServiceNotification(context: Context): android.app.Notification {
        val builder = NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setSilent(true)
            .setLocalOnly(true)
            .setOngoing(true)
            .setContentTitle(null) 
            .setContentText(null)
            .setGroup("loomi_sync_group") // Grouping helps hide it further
            .setGroupSummary(false)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // This is the key for Android 12+: hides notification for the first 10 seconds, 
            // and if the task is stable, it often stays hidden/minimized.
            builder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
        }

        return builder.build()
    }

    fun showMessageNotification(
        context: Context,
        senderId: String,
        senderName: String,
        senderImage: String,
        messageText: String,
        chatId: String
    ) {
        // which of my accounts is this message for? (chatId = "uidA_uidB")
        val currentUid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
        val receiver = LoomiAccounts.receiverOf(chatId, senderId) ?: currentUid
        val isCurrent = receiver == currentUid
        if (isCurrent && senderId == openChatUid) return
        createNotificationChannel(context)
        // one notification per sender AND account
        val notificationId = "$senderId|$receiver".hashCode()
        val otherAccount = if (isCurrent) null else LoomiAccounts.email(context, receiver)

        // app is open: show the in-app card only, no system notification
        if (isAppInForeground) {
            val account = if (isCurrent) null else (otherAccount ?: "your other account")
            MessageOverlay.show(context, senderId, senderName, EncryptionUtils.decrypt(senderImage), messageText, account)
            return
        }

        val plain = EncryptionUtils.decrypt(messageText)
        val displayText = if (plain.startsWith("img:")) "Sent a photo" else plain

        // another account: open the home screen, so you can switch first
        val target = if (isCurrent) MessageActivity::class.java else MainActivity::class.java
        val intent = Intent(context, target).apply {
            putExtra("receiverUid", senderId)
            putExtra("receiverName", senderName)
            putExtra("receiverImage", senderImage)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context, notificationId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val remoteInput = RemoteInput.Builder(KEY_TEXT_REPLY).run {
            setLabel("Type your message...")
            build()
        }

        val replyIntent = Intent(context, DirectReplyReceiver::class.java).apply {
            putExtra("receiverUid", senderId)
            putExtra("chatId", chatId)
            putExtra("notificationId", notificationId)
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context, notificationId, replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val replyAction = NotificationCompat.Action.Builder(
            R.drawable.send, "Reply", replyPendingIntent
        ).addRemoteInput(remoteInput).build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        fun buildNotification(largeIcon: Bitmap?): android.app.Notification {
            val user = Person.Builder()
                .setName(senderName)
                .apply {
                    largeIcon?.let { setIcon(IconCompat.createWithBitmap(it)) }
                }
                .build()

            // "me" must be a different person from the sender, or the sender shows as "You"
            val me = Person.Builder().setName("You").build()
            val messagingStyle = NotificationCompat.MessagingStyle(me)
                .addMessage(displayText, System.currentTimeMillis(), user)

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setStyle(messagingStyle)
                .setLargeIcon(largeIcon)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(pendingIntent)

            // reply only works for the account that is signed in now
            if (isCurrent) builder.addAction(replyAction)
            else builder.setSubText("To ${otherAccount ?: "your other account"}")
            return builder.build()
        }

        // Post before optional image loading: FCM may stop this process as soon as its
        // callback returns, so notification delivery must not depend on avatar I/O.
        manager.notify(notificationId, buildNotification(null))
        if (senderImage.isNotBlank()) {
            CoroutineScope(Dispatchers.IO).launch {
                val largeIcon = getLargeIcon(context, EncryptionUtils.decrypt(senderImage))
                    ?.let { cloverBitmap(it) } ?: return@launch
                manager.notify(notificationId, buildNotification(largeIcon))
            }
        }
    }

    fun showCallNotification(
        context: Context,
        callerId: String,
        callerName: String,
        callerImage: String
    ) {
        // a late push must not ring during a call
        val state = currentCallStateGlobal.value
        if (state == CallState.ONGOING || state == CallState.OUTGOING) return

        val notificationId = 1001
        createNotificationChannel(context)
        CallRinger.start(context)

        val intent = Intent(context, CallActivity::class.java).apply {
            putExtra("receiverUid", callerId)
            putExtra("receiverName", callerName)
            putExtra("receiverImage", callerImage)
            putExtra("isIncoming", true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context, notificationId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CALL_CHANNEL_ID)
            .setSmallIcon(R.drawable.call)
            .setContentTitle("Incoming Call")
            .setContentText("$callerName is calling you...")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(pendingIntent, true)
            .setAutoCancel(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true) // posted again: do not ring again
            .setTimeoutAfter(40_000)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // show on lock screen
            .setVibrate(longArrayOf(0, 1000, 500, 1000))
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(notificationId, notification)
    }

    fun cancelCallNotification(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(1001)
        CallRinger.stop()
    }

    private suspend fun getLargeIcon(context: Context, senderImage: String): Bitmap? {
        return try {
            when {
                senderImage.startsWith("data:image") -> {
                    val bytes = Base64.decode(senderImage.substringAfter("base64,"), Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
                senderImage.startsWith("http") -> {
                    val request = ImageRequest.Builder(context)
                        .data(senderImage)
                        .size(ICON_SIZE)
                        .allowHardware(false)
                        .build()
                    val result = (ImageLoader(context).execute(request) as? SuccessResult)?.drawable
                    (result as? android.graphics.drawable.BitmapDrawable)?.bitmap
                }
                else -> context.assets.open(senderImage).use { BitmapFactory.decodeStream(it) }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Sharp square photo cut into the 8-leaf clover shape. Also used by MusicNotificationService. */
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    fun cloverBitmap(source: Bitmap): Bitmap {
        val side = minOf(source.width, source.height)
        val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(square, ICON_SIZE, ICON_SIZE, true)

        val s = ICON_SIZE.toFloat()
        val path = Path()
        MaterialShapes.Clover8Leaf.cubics.forEachIndexed { i, c ->
            if (i == 0) path.moveTo(c.anchor0X * s, c.anchor0Y * s)
            path.cubicTo(
                c.control0X * s, c.control0Y * s,
                c.control1X * s, c.control1Y * s,
                c.anchor1X * s, c.anchor1Y * s
            )
        }
        path.close()

        val output = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        Canvas(output).drawPath(path, paint)
        return output
    }
}

/** Gmail accounts used on this phone. Logout clears echo_prefs, so it clears this too. */
object LoomiAccounts {
    private fun prefs(context: Context) = context.getSharedPreferences("echo_prefs", Context.MODE_PRIVATE)

    fun add(context: Context, uid: String, email: String?) {
        val all = prefs(context).getStringSet("my_uids", emptySet()).orEmpty() + uid
        prefs(context).edit().putStringSet("my_uids", all).putString("email_$uid", email).apply()
    }

    fun isMine(context: Context, uid: String) =
        uid in prefs(context).getStringSet("my_uids", emptySet()).orEmpty()

    fun email(context: Context, uid: String?) = prefs(context).getString("email_$uid", null)

    fun receiverOf(chatId: String, senderId: String): String? {
        val ids = chatId.split("_")
        return if (ids.size == 2 && senderId in ids) ids.first { it != senderId } else null
    }
}
