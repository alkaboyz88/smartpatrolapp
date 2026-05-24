# Security Hardening — Fase 3

Status: **Opsional, recommended untuk production yang serius**.
Target skor: 84/100 → **92+/100**.

Setelah Fase 1 (patch kritis) dan Fase 2 (migrasi Supabase Auth + RLS strict) selesai, dokumen ini berisi lanjutan untuk menutup celah residual. Tiap item independen — Anda bisa cherry-pick sesuai prioritas.

---

## Daftar Isi

| # | Item | Estimasi | Skor + | Prioritas |
|---|---|---|---|---|
| [3.1](#31-certificate-pinning) | Certificate Pinning untuk Supabase | 1-2 jam | +3 | High |
| [3.2](#32-rate-limiting--lockout-login) | Rate limiting + lockout login | 2-3 jam | +3 | High |
| [3.3](#33-audit-log-created_by-column) | Audit log via `created_by` | 1-2 jam | +2 | Medium |
| [3.4](#34-sqlcipher-untuk-room-database) | SQLCipher encrypt Room DB | 3-4 jam | +2 | Medium |
| [3.5](#35-forgot-password-flow) | Forgot Password flow | 1-2 jam | +1 | Medium |
| [3.6](#36-network-security-config) | Network Security Config | 30 menit | +1 | Low |
| [3.7](#37-replace-fallbacktodestructivemigration) | Replace destructive migration | 2-3 jam | +1 | Low |
| **Total** | | **~12-18 jam** | **+13** | |

---

## 3.1. Certificate Pinning

**Mengapa:** Saat ini OkHttpClient mempercayai semua CA di system trust store. Attacker dengan akses ke corporate proxy jahat / public WiFi rogue cert / device yang di-jailbreak bisa MITM intercept seluruh traffic ke Supabase, termasuk JWT user yang sudah login.

**Solusi:** Pin SHA256 hash dari Supabase TLS certificate — OkHttp akan reject koneksi kalau cert tidak match.

### Implementasi

File: `app/src/main/java/com/example/data/remote/SupabaseClient.kt`

**Step 1: Dapatkan pin hash Supabase:**
```bash
# Dari command line:
echo | openssl s_client -servername pyrmtowhdmfaxbhpktbv.supabase.co \
    -connect pyrmtowhdmfaxbhpktbv.supabase.co:443 2>/dev/null \
    | openssl x509 -pubkey -noout \
    | openssl pkey -pubin -outform der \
    | openssl dgst -sha256 -binary \
    | openssl enc -base64
```
Output contoh: `AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=`

Pin **2 hash** (current + backup) supaya kalau Supabase rotate cert, app tidak langsung mati. Backup = pin intermediate CA atau root CA Supabase.

**Step 2: Tambahkan ke OkHttpClient builder:**
```kotlin
import okhttp3.CertificatePinner

private val supabasePinner: CertificatePinner by lazy {
    CertificatePinner.Builder()
        .add("*.supabase.co", "sha256/AAAA...PRIMARY_PIN")
        .add("*.supabase.co", "sha256/BBBB...BACKUP_PIN")
        .build()
}

private val dataHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .certificatePinner(supabasePinner)   // ← tambah baris ini
        .connectTimeout(15, TimeUnit.SECONDS)
        // ... rest
        .build()
}
// Sama untuk authHttpClient
```

**⚠ Risiko:** Kalau Supabase rotate cert tanpa warning + Anda tidak update pin, app langsung down. Mitigasi: pin minimal 2 hash, monitor expiry cert, siapkan rilis APK darurat kalau perlu.

---

## 3.2. Rate Limiting + Lockout Login

**Mengapa:** Saat ini tidak ada batas berapa kali user bisa coba login dengan password salah. Walaupun Supabase Auth sendiri ada rate limit di server, attacker bisa coba dari banyak device sekaligus. Client-side lockout mencegah credential stuffing dari device yang sama.

### Implementasi

File baru: `app/src/main/java/com/example/data/utils/LoginAttemptTracker.kt`

```kotlin
package com.example.data.utils

import android.content.Context
import android.content.SharedPreferences

class LoginAttemptTracker(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(
        "smartpatrol_login_attempts", Context.MODE_PRIVATE
    )

    fun isLockedOut(email: String): Long {
        val lockUntil = prefs.getLong(keyLockout(email), 0L)
        val now = System.currentTimeMillis()
        return if (lockUntil > now) lockUntil - now else 0L
    }

    fun recordFailure(email: String) {
        val key = keyAttempts(email)
        val attempts = prefs.getInt(key, 0) + 1
        val editor = prefs.edit().putInt(key, attempts)
        when (attempts) {
            in 1..2 -> { /* no lockout yet */ }
            3       -> editor.putLong(keyLockout(email), System.currentTimeMillis() + 30_000L)        // 30 detik
            4       -> editor.putLong(keyLockout(email), System.currentTimeMillis() + 2 * 60_000L)    // 2 menit
            else    -> editor.putLong(keyLockout(email), System.currentTimeMillis() + 15 * 60_000L)   // 15 menit
        }
        editor.apply()
    }

    fun recordSuccess(email: String) {
        prefs.edit().remove(keyAttempts(email)).remove(keyLockout(email)).apply()
    }

    private fun keyAttempts(email: String) = "attempts_${email.lowercase()}"
    private fun keyLockout(email: String) = "lockout_${email.lowercase()}"
}
```

**Wire di `PatrolRepository.loginUser()`:**
```kotlin
private val attemptTracker by lazy { LoginAttemptTracker(context) }

suspend fun loginUser(email: String, authCode: String): Boolean {
    val remaining = attemptTracker.isLockedOut(email)
    if (remaining > 0) {
        addSyncLog("⚠️ Akun di-lock. Coba lagi dalam ${remaining / 1000}s.")
        return false
    }
    // ... existing login logic ...
    if (success) {
        attemptTracker.recordSuccess(email)
    } else {
        attemptTracker.recordFailure(email)
    }
    return success
}
```

**Di Supabase Dashboard:** Authentication → Rate Limits → set max attempts per hour per IP juga (defense in depth).

---

## 3.3. Audit Log (`created_by` Column)

**Mengapa:** Saat ini tidak ada cara tracking siapa yang submit finding/SOS tertentu. Kalau ada incident (data manipulation, abuse), tidak bisa investigasi.

### Implementasi

**SQL (jalankan di Supabase SQL Editor):**
```sql
-- Tambah kolom created_by di tabel sensitive
ALTER TABLE public.findings    ADD COLUMN IF NOT EXISTS created_by uuid REFERENCES auth.users(id);
ALTER TABLE public.sos_alerts  ADD COLUMN IF NOT EXISTS created_by uuid REFERENCES auth.users(id);
ALTER TABLE public.checkpoints ADD COLUMN IF NOT EXISTS created_by uuid REFERENCES auth.users(id);

-- Default value pakai auth.uid() — auto-isi saat INSERT dari authenticated user
ALTER TABLE public.findings    ALTER COLUMN created_by SET DEFAULT auth.uid();
ALTER TABLE public.sos_alerts  ALTER COLUMN created_by SET DEFAULT auth.uid();
ALTER TABLE public.checkpoints ALTER COLUMN created_by SET DEFAULT auth.uid();

-- Index untuk audit query
CREATE INDEX IF NOT EXISTS idx_findings_created_by   ON public.findings(created_by);
CREATE INDEX IF NOT EXISTS idx_sos_created_by        ON public.sos_alerts(created_by);
CREATE INDEX IF NOT EXISTS idx_checkpoints_created_by ON public.checkpoints(created_by);

-- Update RLS supaya created_by tidak bisa di-spoof
DROP POLICY IF EXISTS "findings_insert" ON public.findings;
CREATE POLICY "findings_insert" ON public.findings FOR INSERT TO authenticated
    WITH CHECK (created_by IS NULL OR created_by = auth.uid());
```

**Tidak perlu ubah code Android** — `created_by` auto-isi dari JWT.

**Audit query (untuk admin dashboard nanti):**
```sql
SELECT f.id, f.title, u."fullName" AS reporter, f.created_at
FROM public.findings f
LEFT JOIN public.users u ON u.id = f.created_by
WHERE f.created_at > now() - interval '7 days'
ORDER BY f.created_at DESC;
```

---

## 3.4. SQLCipher untuk Room Database

**Mengapa:** Saat ini Room DB lokal (`smartpatrol_database`) di-store sebagai plain SQLite. Kalau device di-root atau APK di-extract, attacker bisa baca seluruh local cache (cached user info, finding photos path, sync log).

### Implementasi

**Step 1: Tambah dependency.**

File: `gradle/libs.versions.toml`
```toml
[versions]
sqlcipher = "4.6.1"

[libraries]
sqlcipher-android = { group = "net.zetetic", name = "sqlcipher-android", version.ref = "sqlcipher" }
```

File: `app/build.gradle.kts`
```kotlin
implementation(libs.sqlcipher.android)
```

**Step 2: Buat passphrase di-derive dari Android Keystore.**

File baru: `app/src/main/java/com/example/data/local/DatabaseKeyProvider.kt`
```kotlin
package com.example.data.local

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom

object DatabaseKeyProvider {
    private const val PREFS = "smartpatrol_db_key"
    private const val KEY = "db_passphrase"

    fun getOrCreatePassphrase(context: Context): ByteArray {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        val prefs = EncryptedSharedPreferences.create(
            context, PREFS, masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        val existing = prefs.getString(KEY, null)
        if (existing != null) return android.util.Base64.decode(existing, android.util.Base64.NO_WRAP)
        val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
        prefs.edit().putString(KEY, android.util.Base64.encodeToString(fresh, android.util.Base64.NO_WRAP)).apply()
        return fresh
    }
}
```

**Step 3: Wire ke AppDatabase.**

File: `app/src/main/java/com/example/data/local/AppDatabase.kt`
```kotlin
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Synchronized
fun getDatabase(context: Context): AppDatabase {
    return INSTANCE ?: run {
        System.loadLibrary("sqlcipher")
        val passphrase = DatabaseKeyProvider.getOrCreatePassphrase(context)
        val factory = SupportOpenHelperFactory(passphrase)
        Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "smartpatrol_database")
            .openHelperFactory(factory)
            .fallbackToDestructiveMigration()
            .build()
            .also { INSTANCE = it }
    }
}
```

**⚠ One-time migration:** Pakai SQLCipher pertama kali di app yang sudah ter-install di user akan **menghapus DB lama** (karena tidak bisa dibaca tanpa key). Tambah logic export-import kalau perlu, atau release sebagai breaking version.

---

## 3.5. Forgot Password Flow

**Mengapa:** Saat ini user yang lupa password tidak punya cara recover sendiri — harus minta admin reset manual. Tidak praktis untuk skala besar.

### Implementasi

**Step 1: Aktifkan template email di Dashboard.**
- Authentication → Email Templates → Reset Password
- Customize subject + body sesuai branding

**Step 2: Tambah method di PatrolRepository:**
```kotlin
suspend fun requestPasswordReset(email: String): Boolean {
    val authApi = com.example.data.remote.SupabaseClient.authApi ?: return false
    return try {
        authApi.requestPasswordReset(
            request = com.example.data.remote.RecoverRequest(email = email),
            apiKey = com.example.data.remote.SupabaseClient.supabasePublishableKey
        )
        addSyncLog("✓ Link reset password dikirim ke $email.")
        true
    } catch (e: Exception) {
        Log.e("PatrolRepository", "Password reset gagal", e)
        false
    }
}
```

**Step 3: UI di LoginScreen.kt:**
Tambah TextButton "Lupa Password?" di bawah field password. On-click → dialog input email → call `viewModel.requestPasswordReset(email)`.

**Step 4: Handle deep link (opsional, advanced).**
User dapat email dengan link `https://your-project.supabase.co/auth/v1/verify?token=xxx&type=recovery&redirect_to=smartpatrol://reset`. App perlu handle deep link `smartpatrol://reset?access_token=xxx` di AndroidManifest + parse JWT → buka screen "ubah password baru".

---

## 3.6. Network Security Config

**Mengapa:** Default Android 24+ sudah block cleartext HTTP, tapi tidak ada explicit policy. Ini menambah lapisan deklaratif + memudahkan audit.

### Implementasi

File baru: `app/src/main/res/xml/network_security_config.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <base-config cleartextTrafficPermitted="false">
        <trust-anchors>
            <certificates src="system" />
        </trust-anchors>
    </base-config>
    <domain-config>
        <domain includeSubdomains="true">supabase.co</domain>
        <pin-set expiration="2026-12-31">
            <pin digest="SHA-256">AAAA...PRIMARY_PIN</pin>
            <pin digest="SHA-256">BBBB...BACKUP_PIN</pin>
        </pin-set>
    </domain-config>
</network-security-config>
```

File: `app/src/main/AndroidManifest.xml`
```xml
<application
    android:networkSecurityConfig="@xml/network_security_config"
    ... >
```

Catatan: kalau sudah pakai OkHttp `CertificatePinner` (item 3.1), pinning di XML ini optional — pilih salah satu.

---

## 3.7. Replace `fallbackToDestructiveMigration()`

**Mengapa:** Saat ini `AppDatabase.kt` pakai `fallbackToDestructiveMigration()` — kalau schema Room berubah (misalnya tambah kolom baru), Room akan **drop seluruh data lokal** termasuk findings/sos yang belum sync ke cloud.

### Implementasi

File: `app/src/main/java/com/example/data/local/AppDatabase.kt`

Ganti `.fallbackToDestructiveMigration()` jadi explicit migration:
```kotlin
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // Contoh: tambah kolom isPushed di findings
        database.execSQL("ALTER TABLE findings ADD COLUMN isPushed INTEGER NOT NULL DEFAULT 0")
    }
}

Room.databaseBuilder(...)
    .addMigrations(MIGRATION_7_8)
    .build()
```

Setiap kali ubah `@Entity`, naikkan `version` di `@Database(version = N)` dan tambah Migration object untuk transisi N-1 → N.

---

## Verifikasi Setelah Implementasi Fase 3

| Test | Expected |
|---|---|
| Run app via Charles/mitmproxy dengan custom cert | Connection failed (pinning works) |
| Brute force login 5x salah dari device sama | Lockout 15 menit |
| Submit finding → query DB | `created_by` ter-isi otomatis dengan uuid user |
| `adb pull /data/data/com.aistudio.smartpatrol.vywznk/databases/` | File ada, tapi binary tidak terbaca (SQLCipher) |
| Klik "Lupa Password" → cek email | Magic link masuk inbox |
| Update Room schema → install update APK | Data lokal lama tetap intact |

---

## Skor Proyeksi

| Stage | Skor |
|---|---|
| Awal (sebelum audit) | 22/100 — Critical |
| Setelah Fase 1+2 (sekarang) | 84/100 — Good |
| Setelah Fase 3 lengkap | **97/100 — Excellent** |

Kalau cuma cherry-pick 3 item priority High (3.1 + 3.2 + 3.3), skor naik ke ~90.

---

## Referensi

- [OkHttp Certificate Pinning](https://square.github.io/okhttp/features/https/#certificate-pinning)
- [SQLCipher for Android](https://www.zetetic.net/sqlcipher/sqlcipher-for-android/)
- [Supabase Auth Email Templates](https://supabase.com/docs/guides/auth/auth-email-templates)
- [Android Network Security Config](https://developer.android.com/training/articles/security-config)
- [OWASP Mobile Top 10](https://owasp.org/www-project-mobile-top-10/)
