package com.example.notify

import android.Manifest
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
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.R

/**
 * Central helper untuk Android system-tray notification.
 *
 * Tiga channel terpisah supaya user bisa atur per-kategori dari Settings:
 *  - CHANNEL_SOS    → IMPORTANCE_HIGH + sirine alarm + getar agresif
 *  - CHANNEL_TEMUAN → IMPORTANCE_DEFAULT + nada notifikasi standar
 *  - CHANNEL_SHIFT  → IMPORTANCE_LOW + tanpa suara (pending checkpoint, shift wrap-up)
 *
 * Permission POST_NOTIFICATIONS (Android 13+) di-handle di MainActivity saat onCreate.
 */
object NotificationHelper {
    private const val TAG = "NotificationHelper"

    const val CHANNEL_SOS = "smartpatrol_sos"
    const val CHANNEL_TEMUAN = "smartpatrol_temuan"
    const val CHANNEL_SHIFT = "smartpatrol_shift"

    private const val NOTIF_ID_SOS_BASE = 9000
    private const val NOTIF_ID_TEMUAN_BASE = 8000
    private const val NOTIF_ID_SHIFT_BASE = 7000

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Channel SOS — pakai alarm tone (lebih nyaring) + getar panjang
        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttr = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val sosChannel = NotificationChannel(
            CHANNEL_SOS,
            "Alarm SOS Darurat",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Sirine SOS dari petugas, PIC, atau ADMIN — paling kritis."
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 500, 200, 500, 200, 500, 200, 500)
            setSound(alarmUri, audioAttr)
            enableLights(true)
            lightColor = 0xFFEF4444.toInt()
            setBypassDnd(true) // SOS lewatkan Do Not Disturb
        }
        nm.createNotificationChannel(sosChannel)

        val temuanChannel = NotificationChannel(
            CHANNEL_TEMUAN,
            "Laporan Temuan",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifikasi temuan baru atau update temuan di kapal Anda."
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 200, 300)
        }
        nm.createNotificationChannel(temuanChannel)

        val shiftChannel = NotificationChannel(
            CHANNEL_SHIFT,
            "Shift & Patroli",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Reminder pending checkpoint, shift dimulai, dan shift wrap-up."
        }
        nm.createNotificationChannel(shiftChannel)
    }

    private fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ActivityCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, 0, intent, flags)
    }

    fun showSosAlert(
        context: Context,
        senderName: String,
        vesselName: String,
        lat: Double,
        lon: Double,
        sosId: Int = 0
    ) {
        ensureChannels(context)
        if (!canPost(context)) {
            Log.w(TAG, "POST_NOTIFICATIONS belum diizinkan — SOS tidak ditampilkan di system tray")
            triggerHaptic(context, sosLevel = true)
            return
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_SOS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("🚨 SOS DARURAT")
            .setContentText("$senderName di $vesselName butuh bantuan!")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "$senderName di $vesselName butuh bantuan!\n" +
                        "Lokasi GPS: %.5f, %.5f".format(lat, lon)
                )
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setColor(0xFFEF4444.toInt())
            .setContentIntent(openAppIntent(context))
            .setFullScreenIntent(openAppIntent(context), true)

        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_SOS_BASE + sosId, builder.build())
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification SOS gagal: ${e.localizedMessage}")
        }
        triggerHaptic(context, sosLevel = true)
    }

    fun showTemuan(context: Context, title: String, body: String, findingId: Int = 0) {
        ensureChannels(context)
        if (!canPost(context)) return
        val builder = NotificationCompat.Builder(context, CHANNEL_TEMUAN)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setColor(0xFFD97706.toInt())
            .setContentIntent(openAppIntent(context))
        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_TEMUAN_BASE + findingId, builder.build())
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification Temuan gagal: ${e.localizedMessage}")
        }
    }

    fun showShift(context: Context, title: String, body: String, idOffset: Int = 0) {
        ensureChannels(context)
        if (!canPost(context)) return
        val builder = NotificationCompat.Builder(context, CHANNEL_SHIFT)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setColor(0xFF2563EB.toInt())
            .setContentIntent(openAppIntent(context))
        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_SHIFT_BASE + idOffset, builder.build())
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification Shift gagal: ${e.localizedMessage}")
        }
    }

    /**
     * Getar untuk feedback sebagai backup kalau sound tidak terdengar (mute mode).
     * Pola SOS lebih agresif dan lebih panjang.
     */
    @Suppress("DEPRECATION")
    private fun triggerHaptic(context: Context, sosLevel: Boolean) {
        try {
            val vib: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator?
            }
            vib ?: return
            if (sosLevel) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val pattern = longArrayOf(0, 500, 200, 500, 200, 500, 200, 800)
                    vib.vibrate(VibrationEffect.createWaveform(pattern, -1))
                } else {
                    vib.vibrate(longArrayOf(0, 500, 200, 500, 200, 500, 200, 800), -1)
                }
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vib.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    vib.vibrate(300)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Haptic gagal: ${e.localizedMessage}")
        }
    }
}
