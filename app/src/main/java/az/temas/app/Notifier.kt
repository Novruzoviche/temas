package az.temas.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notifier {
    private const val CH_ALERT_OLD = "temas_alerts"
    private const val CH_ALERT = "birmarket_alerts_v2"
    private const val CH_SERVICE = "temas_service"
    const val SERVICE_ID = 1

    private fun alertSoundUri(ctx: Context): Uri {
        val rawId = ctx.resources.getIdentifier("alert_sound", "raw", ctx.packageName)
        return if (rawId != 0) {
            Uri.parse("android.resource://${ctx.packageName}/$rawId")
        } else {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }
    }

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.deleteNotificationChannel(CH_ALERT_OLD)

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val alertChannel = NotificationChannel(
            CH_ALERT, "Bildirişlər", NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Sifarişlər və mesajlar üçün səsli bildirişlər"
            enableLights(true)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 150, 250)
            setSound(alertSoundUri(ctx), audioAttrs)
        }

        nm.createNotificationChannel(alertChannel)
        nm.createNotificationChannel(
            NotificationChannel(CH_SERVICE, "Arxa fon izləmə", NotificationManager.IMPORTANCE_LOW)
        )
    }

    fun idFor(key: String): Int = when (key) {
        "orders" -> 2
        "messages" -> 3
        else -> 4
    }

    fun serviceNotification(ctx: Context): Notification {
        ensureChannels(ctx)
        return NotificationCompat.Builder(ctx, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("BirMarketApp")
            .setContentText("Sifarişlər və mesajlar izlənilir")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent(ctx, null))
            .build()
    }

    fun alert(ctx: Context, tab: Config.Tab) {
        val text = tab.alertText ?: return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannels(ctx)
        val n = NotificationCompat.Builder(ctx, CH_ALERT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("BirMarketApp")
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSound(alertSoundUri(ctx))
            .setVibrate(longArrayOf(0, 250, 150, 250))
            .setDefaults(Notification.DEFAULT_LIGHTS)
            .setContentIntent(openIntent(ctx, tab.key))
            .build()
        NotificationManagerCompat.from(ctx).notify(idFor(tab.key), n)
    }

    fun cancel(ctx: Context, key: String) {
        NotificationManagerCompat.from(ctx).cancel(idFor(key))
    }

    private fun openIntent(ctx: Context, key: String?): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (key != null) i.putExtra("tab", key)
        return PendingIntent.getActivity(
            ctx, idFor(key ?: "none"), i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}