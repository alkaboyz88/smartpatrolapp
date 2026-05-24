package com.example.work

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Scheduler tunggal yang dipanggil saat app start (MainActivity.onCreate).
 * Menjadwalkan dua tipe worker:
 *
 *  1. PendingCheckpointWorker — dijalankan 1 jam sebelum batas shift
 *     (jam 05:00, 11:00, 17:00). Setelah jalan, worker tersebut akan re-schedule
 *     dirinya sendiri lewat trigger di sini (idempoten via REPLACE policy).
 *
 *  2. ShiftRolloverWorker — dijalankan tepat di batas shift (06:00, 12:00, 18:00)
 *     untuk auto-rollover semua kapal.
 *
 * Kita pakai OneTimeWorkRequest dengan initialDelay menuju waktu target berikutnya,
 * lalu worker tersebut memanggil scheduler ini lagi untuk hari berikutnya. Pola
 * ini lebih akurat dari PeriodicWorkRequest (yang punya jitter 15 menit).
 */
object ShiftScheduler {

    private const val WORK_PENDING_06 = "pending_checkpoint_05"
    private const val WORK_PENDING_12 = "pending_checkpoint_11"
    private const val WORK_PENDING_18 = "pending_checkpoint_17"

    private const val WORK_ROLLOVER_06 = "rollover_06"
    private const val WORK_ROLLOVER_12 = "rollover_12"
    private const val WORK_ROLLOVER_18 = "rollover_18"

    fun scheduleAll(context: Context) {
        val wm = WorkManager.getInstance(context)

        // 1 jam sebelum batas shift
        schedulePending(wm, WORK_PENDING_06, targetHour = 5)
        schedulePending(wm, WORK_PENDING_12, targetHour = 11)
        schedulePending(wm, WORK_PENDING_18, targetHour = 17)

        // Tepat di batas shift
        scheduleRollover(wm, WORK_ROLLOVER_06, targetHour = 6)
        scheduleRollover(wm, WORK_ROLLOVER_12, targetHour = 12)
        scheduleRollover(wm, WORK_ROLLOVER_18, targetHour = 18)
    }

    private fun schedulePending(wm: WorkManager, uniqueName: String, targetHour: Int) {
        val delay = millisUntilNext(targetHour)
        val req = OneTimeWorkRequestBuilder<PendingCheckpointWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        wm.enqueueUniqueWork(uniqueName, ExistingWorkPolicy.REPLACE, req)
    }

    private fun scheduleRollover(wm: WorkManager, uniqueName: String, targetHour: Int) {
        val delay = millisUntilNext(targetHour)
        val req = OneTimeWorkRequestBuilder<ShiftRolloverWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        wm.enqueueUniqueWork(uniqueName, ExistingWorkPolicy.REPLACE, req)
    }

    /** Hitung berapa millis dari sekarang sampai jam targetHour:00 berikutnya. */
    private fun millisUntilNext(targetHour: Int): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, targetHour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now.timeInMillis) {
                // sudah lewat, target = besok jam tersebut
                add(Calendar.DAY_OF_MONTH, 1)
            }
        }
        return target.timeInMillis - now.timeInMillis
    }
}
