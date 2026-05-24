package com.example.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.local.AppDatabase
import com.example.notify.NotificationHelper
import java.util.Calendar

/**
 * Worker yang dijalankan ~30 menit sebelum batas shift untuk memeriksa
 * checkpoint yang masih PENDING. Bila ada → push notif ke system tray
 * agar petugas tahu masih ada pos yang belum dipatrolikan.
 *
 * Dipakai untuk requirement H1.b, H2.a, H3.a.
 */
class PendingCheckpointWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val db = AppDatabase.getDatabase(applicationContext)
            val vessels = db.vesselDao().getAllVessels()
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

            // Pesan shift saat ini supaya muncul di body notif
            val (shiftLabel, range) = when (hour) {
                in 6..11 -> "Shift 1" to "06.00 – 12.00"
                in 12..17 -> "Shift 2" to "12.00 – 18.00"
                else -> "Shift 3" to "18.00 – 06.00"
            }

            val summary = StringBuilder()
            var totalPending = 0
            for (v in vessels) {
                val pending = db.checkpointDao().countPendingForVessel(v.name)
                if (pending > 0) {
                    totalPending += pending
                    summary.append("• ${v.name}: $pending titik pending\n")
                }
            }

            if (totalPending > 0) {
                NotificationHelper.showShift(
                    applicationContext,
                    title = "⏰ Pending Checkpoint — $shiftLabel ($range)",
                    body = "Shift hampir berakhir. Masih ada $totalPending titik belum dipatrolikan:\n$summary",
                    idOffset = 100
                )
            }
            // Re-schedule untuk hari berikutnya
            ShiftScheduler.scheduleAll(applicationContext)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
