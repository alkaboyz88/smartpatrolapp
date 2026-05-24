# Performance Audit SmartPatrol

## Ringkasan Nilai

**Skor performance awal: 62/100**

Kategori: **cukup, tetapi belum optimal untuk operasi mobile lapangan**.

Aplikasi sudah memiliki fondasi yang baik: Room untuk penyimpanan lokal, Flow/StateFlow untuk state reaktif, LazyColumn untuk beberapa daftar, batch sync ke Supabase, dan mekanisme waktu berbasis monotonic clock. Namun, skor tertahan oleh risiko main-thread blocking, network over-sync, release build yang belum dioptimalkan, coroutine background yang tidak terikat lifecycle, serta area recomposition Compose yang terlalu besar.

Rincian skor:

| Area | Nilai | Catatan |
| --- | ---: | --- |
| Build dan ukuran release | 12/20 | Release belum minify/R8, body logging masih aktif melalui client Supabase. |
| Runtime dan threading | 15/25 | Ada pekerjaan bitmap dan file I/O yang berpotensi berjalan di main thread. |
| Sync dan data layer | 14/25 | Batch sync ada, tetapi polling dan query full-table masih boros. |
| UI Compose | 13/20 | LazyColumn sudah digunakan, tetapi dashboard terlalu besar dan state terlalu terpusat. |
| Observability dan test performance | 8/10 | Ada test dasar, belum ada baseline startup, jank, sync latency, atau macrobenchmark. |

Batasan audit:

- Audit ini berbasis kode aktual Android/Kotlin/Jetpack Compose/Room/Supabase, bukan target PWA/Firebase.
- Audit dilakukan secara statik. Build/test belum dijalankan karena proyek tidak memiliki `gradlew`, perintah `gradle` tidak tersedia di PATH, dan folder ini bukan git repository.
- Skor dapat direvisi setelah profiling runtime di emulator atau perangkat fisik.

## Temuan Utama

### P0 - Release build belum siap produksi

- `app/build.gradle.kts:42` menetapkan `isMinifyEnabled = false` pada build `release`. Dampaknya APK/AAB lebih besar, startup lebih berat, dan dead code tidak dipangkas.
- `app/src/main/java/com/example/data/remote/SupabaseClient.kt:81-88` mengaktifkan `HttpLoggingInterceptor.Level.BODY` untuk semua build. Dampaknya payload HTTP besar dapat diproses dan ditulis ke log, menambah overhead CPU/I/O, serta berisiko mengekspos data operasional.

### P1 - Background job dan sinkronisasi masih boros

- `app/src/main/java/com/example/data/repository/PatrolRepository.kt:87-95` menjalankan countdown dengan `CoroutineScope(Dispatchers.IO).launch { while (true) ... }` tanpa owner lifecycle.
- `app/src/main/java/com/example/data/repository/PatrolRepository.kt:107-113` menjalankan auto-sync polling setiap 10 detik selama online. Ini berpotensi menguras baterai, radio jaringan, dan CPU pada perangkat petugas.
- `app/src/main/java/com/example/data/repository/PatrolRepository.kt:257-263` mengambil semua checkpoint lalu mengirim semua checkpoint aktif ke Supabase, bukan hanya checkpoint yang berubah. Ini membuat payload dan frekuensi write lebih besar dari kebutuhan audit trail.
- `app/src/main/java/com/example/data/repository/PatrolRepository.kt:390-399`, `458-470`, `491-499`, `514-536`, `632-640`, `664-677`, `838-847`, `870-877`, dan `893-903` membuat coroutine IO baru dari repository secara langsung. Pola ini sulit dibatalkan, sulit dites, dan dapat menumpuk saat jaringan buruk.

### P1 - Potensi main-thread blocking pada gambar dan file lokal

- `app/src/main/java/com/example/ui/screens/PatrolDashboardScreen.kt:75-87` memanggil `ImageUtils.createThumbnail(...)` langsung dari callback kamera. Fungsi tersebut melakukan decode dan compress bitmap.
- `app/src/main/java/com/example/data/utils/ImageUtils.kt:33-63` membaca file, decode bitmap, compress JPEG, dan menulis file secara sinkron.
- `app/src/main/java/com/example/ui/screens/PatrolDashboardScreen.kt:966-968` memanggil `ImageUtils.getOrCreateThumbnail(...)` di dalam `remember`. Jika thumbnail belum ada, `ImageUtils.kt:90-91` akan membuat thumbnail secara sinkron saat composition.
- `app/src/main/java/com/example/ui/viewmodel/PatrolViewModel.kt:173-187` menulis `finding_updates.json` dengan `writeText`, dan `192-215` membaca file dengan `readText`. Pemanggilan `saveUpdates(...)` dari `addFindingUpdate(...)` terjadi sebelum `viewModelScope.launch`, sehingga berpotensi berjalan di main thread.

### P2 - Compose recomposition dan struktur UI terlalu berat

- `app/src/main/java/com/example/ui/screens/PatrolDashboardScreen.kt` memiliki 3.589 baris. Ukuran file ini membuat perubahan state kecil lebih sulit diisolasi dan meningkatkan risiko recomposition luas.
- `app/src/main/java/com/example/ui/screens/PatrolDashboardScreen.kt:50-56` mengumpulkan banyak state di parent screen, termasuk timer shift, status sync, unread notification, dan SOS. Perubahan state yang sering, terutama timer per detik, dapat menyentuh parent composable yang besar.
- `app/src/main/java/com/example/ui/screens/PatrolDashboardScreen.kt:1038`, `1995`, `2722`, `2852`, dan `3499` membuat `SimpleDateFormat` atau formatting tanggal di area UI. Ini kecil per item, tetapi menjadi mahal saat daftar bertambah atau recomposition sering.

### P2 - Query Room masih terlalu umum

- `app/src/main/java/com/example/data/local/Daos.kt:26-30` menyediakan query semua checkpoint, lalu beberapa caller memfilter di Kotlin.
- `app/src/main/java/com/example/data/local/Daos.kt:56-69` mengambil findings full-table atau unsynced tanpa limit/batch size.
- `app/src/main/java/com/example/data/local/Daos.kt:98-108` mengambil seluruh notifikasi dan count unread, tetapi belum ada paging/limit untuk daftar notifikasi.
- `app/src/main/java/com/example/data/repository/PatrolRepository.kt:367` dan `412` memakai `getCheckpoints().find { ... }`. Untuk data kecil masih aman, tetapi pola ini akan memburuk saat jumlah checkpoint/vessel bertambah.

## Rekomendasi Perbaikan

1. **Optimalkan release build**
   - Aktifkan `isMinifyEnabled = true` untuk `release`.
   - Pertahankan `proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")`.
   - Evaluasi `isShrinkResources = true` jika resource shrink tersedia dan aman untuk pipeline saat ini.

2. **Batasi HTTP body logging hanya untuk debug**
   - Gunakan `if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BODY else HttpLoggingInterceptor.Level.NONE`.
   - Hindari logging payload audit, user, lokasi, foto path, atau token pada release.

3. **Ganti polling sync menjadi dirty queue event-driven**
   - Tambahkan flag/kolom dirty untuk checkpoint yang berubah, atau tabel sync queue lokal.
   - Trigger sync saat online kembali, saat user menekan sync manual, dan setelah write lokal yang penting.
   - Gunakan exponential backoff saat gagal, misalnya 10 detik, 30 detik, 2 menit, 5 menit.
   - Kirim hanya item dirty/unsynced dalam batch terbatas.

4. **Rapikan lifecycle coroutine repository**
   - Hindari `CoroutineScope(Dispatchers.IO)` ad-hoc di repository.
   - Inject `CoroutineScope` dari ViewModel atau gunakan worker/scheduler untuk pekerjaan background yang perlu bertahan.
   - Simpan `Job` untuk loop periodik dan batalkan saat tidak diperlukan.

5. **Pindahkan bitmap dan file I/O ke `Dispatchers.IO`**
   - Ubah thumbnail generation menjadi suspend function, misalnya `createThumbnail(...)` dipanggil melalui `withContext(Dispatchers.IO)`.
   - Jangan membuat thumbnail dari composition. UI cukup menampilkan placeholder/loading lalu observe path thumbnail yang sudah dibuat.
   - Pindahkan `readText/writeText` JSON ke `withContext(Dispatchers.IO)` atau migrasikan `finding_updates.json` ke Room.

6. **Tambah DAO spesifik dan batasi query**
   - Tambahkan `getCheckpointById(id)`.
   - Tambahkan `getDirtyCheckpoints()` atau `getChangedCheckpointsSince(lastSync)`.
   - Tambahkan `getLatestNotifications(limit)` dan paging/limit untuk findings/history.
   - Hindari full-table query untuk operasi detail atau sync parsial.

7. **Kurangi broad recomposition dashboard**
   - Pecah dashboard menjadi composable per area: header, tabs, checkpoint list, sync panel, notification panel, admin panel.
   - Kumpulkan state sedekat mungkin dengan composable yang memakainya.
   - Pisahkan timer shift dari parent dashboard besar.
   - Gunakan `remember`/precomputed UI model untuk date formatting dan data turunan.

8. **Gunakan lifecycle-aware state collection**
   - Tambahkan dependency `androidx.lifecycle:lifecycle-runtime-compose` sudah ada.
   - Ganti `collectAsState()` di screen menjadi `collectAsStateWithLifecycle()` untuk mengurangi collection saat lifecycle tidak aktif.

9. **Tambahkan baseline performance**
   - Ukur cold start, warm start, frame jank saat scroll dashboard, latency submit AMAN/TEMUAN, durasi image compression, durasi query Room, dan durasi sync.
   - Simpan baseline angka sebelum dan sesudah optimisasi agar perbaikan tidak subjektif.

## Quick Wins 1-2 Hari

- Aktifkan R8/minify release dan nonaktifkan HTTP BODY logging pada release.
- Pindahkan `ImageUtils.createThumbnail(...)` dari callback UI/composition ke coroutine IO.
- Pindahkan `saveUpdates(...)` dan `loadUpdates(...)` ke IO dispatcher.
- Tambahkan DAO `getCheckpointById(id)` dan gunakan di `saveAmanCheck(...)` serta `saveTemuanCheck(...)`.
- Ganti `collectAsState()` di Compose screen utama menjadi `collectAsStateWithLifecycle()`.
- Tambahkan catatan teknis di README bahwa build harus memakai Gradle wrapper agar audit dan CI bisa direproduksi.

## Roadmap

### Target 1 Minggu

- Implement dirty queue untuk checkpoint dan findings.
- Ganti sync polling 10 detik dengan trigger event-driven plus backoff.
- Tambahkan batch limit untuk sync dan retry.
- Pecah `PatrolDashboardScreen.kt` menjadi beberapa composable utama agar state timer, sync, dan list tidak saling memicu recomposition luas.
- Tambahkan unit test coroutine untuk backoff, cancellation, dan queue drain.

### Target 2-3 Minggu

- Tambahkan Macrobenchmark untuk cold start dan dashboard scroll.
- Tambahkan Android Studio Profiler baseline untuk memory, network, dan CPU.
- Tambahkan paging/limit untuk daftar history, findings, dan notification.
- Migrasikan JSON lokal progress update ke Room agar I/O, query, dan backup data lebih konsisten.
- Tambahkan monitoring metrik internal: sync latency, count unsynced, retry count, image compression duration, dan DB query duration.

## Acceptance Criteria

- Build release memakai R8/minify dan tidak memakai BODY logging.
- Tidak ada decode/compress bitmap dan `readText/writeText` yang berjalan di main thread.
- Sync hanya mengirim data dirty/unsynced, bukan semua checkpoint aktif.
- Loop background bisa dibatalkan atau dimiliki lifecycle/scheduler yang jelas.
- Dashboard tidak melakukan broad recomposition hanya karena timer shift berubah per detik.
- Query detail memakai DAO spesifik, bukan full-table query lalu filter di Kotlin.
- Profiling menunjukkan scroll dashboard stabil, tidak ada jank berat pada perangkat target.
- Offline-online flow tetap benar: submit AMAN/TEMUAN offline, reconnect, sync otomatis, dan tidak ada duplikasi data.

## Test Plan

Jalankan setelah Gradle tersedia:

```powershell
.\gradlew testDebugUnitTest
.\gradlew assembleRelease
```

Validasi runtime:

- Android Studio Profiler untuk startup, memory, network, dan jank.
- Macrobenchmark untuk cold start dan scroll dashboard checkpoint.
- Manual offline-online test:
  - Matikan koneksi.
  - Submit AMAN dan TEMUAN.
  - Pastikan data tersimpan lokal.
  - Hidupkan koneksi.
  - Pastikan hanya item pending yang tersinkron.
  - Pastikan tidak ada duplikasi notifikasi, findings, atau checkpoint update.

Tambahkan test otomatis:

- Unit test dirty queue: enqueue, drain, mark synced, retry saat gagal.
- Coroutine test untuk exponential backoff dan cancellation.
- DAO test untuk `getCheckpointById`, `getDirtyCheckpoints`, dan limit query.
- Test thumbnail generation memastikan fungsi berjalan di dispatcher IO dan tidak dipanggil dari composition.

## Assumptions

- Audit fokus pada kode Android aktual di repository saat ini.
- Skor 62/100 adalah skor statik awal dan bukan hasil profiler runtime.
- Rekomendasi tidak mengubah arsitektur ke PWA/Firebase karena basis audit yang dipilih adalah kode aktual Android/Kotlin/Compose/Room/Supabase.
