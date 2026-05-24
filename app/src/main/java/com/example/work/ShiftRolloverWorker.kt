package com.example.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.repository.PatrolRepository
import java.util.Calendar

/**
 * Worker yang dijalankan tepat di batas shift (06.00, 12.00, 18.00) untuk:
 *   1. Tandai checkpoint PENDING → MISSED untuk semua kapal
 *   2. Simpan riwayat shift per kapal dengan breakdown
 *   3. Reset checkpoint ke PENDING (siap shift berikutnya)
 *   4. Kirim notifikasi SHIFT WRAP UP dengan format detail per kapal
 *
 * Dipakai untuk requirement H2.d, H3.d, B.2/B.3 (auto rollover).
 */
class ShiftRolloverWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val repo = PatrolRepository(applicationContext)
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val (shiftLabel, range) = when (hour) {
                in 6..11 -> "Shift 1" to "06.00 – 12.00"
                in 12..17 -> "Shift 2" to "12.00 – 18.00"
                else -> "Shift 3" to "18.00 – 06.00"
            }
            repo.rolloverAllVessels(shiftLabel, range, "SYSTEM AUTO ROLLOVER")
            // Re-schedule untuk hari berikutnya
            ShiftScheduler.scheduleAll(applicationContext)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
