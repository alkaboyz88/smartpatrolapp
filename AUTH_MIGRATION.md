# Panduan Migrasi ke Supabase Auth

Dokumen ini memandu migrasi SmartPatrol dari **login custom dengan password plaintext** ke **Supabase Auth** dengan JWT proper. Setelah migrasi:

- Password disimpan sebagai bcrypt hash di `auth.users` (managed Supabase)
- Setiap request bawa JWT token sesuai user yang login
- RLS bisa enforce row-level access (PETUGAS hanya lihat kapalnya, PIC/ADMIN bebas)
- Anon key yang ter-leak di repo tidak lagi membahayakan (cuma bisa baca data publik via RLS)

---

## 1. Kondisi Sekarang (yang akan diubah)

### Schema
- Tabel `public.users` menyimpan kolom `password` plaintext
- Login: app `SELECT * FROM users WHERE email = X` lalu compare `password == authCode` di client

### Code
- [`PatrolRepository.kt:660-737`](app/src/main/java/com/example/data/repository/PatrolRepository.kt) — `loginUser(email, authCode)` query langsung tabel users
- [`PatrolRepository.kt:739-770`](app/src/main/java/com/example/data/repository/PatrolRepository.kt) — `registerUser()` insert password ke kolom users
- [`SupabaseClient.kt:90-101`](app/src/main/java/com/example/data/remote/SupabaseClient.kt) — semua request pakai header `Authorization: Bearer <anon_key>`

### Risiko utama
1. **Anon key sudah ter-leak** di [`.env`](.env) (commit history) → siapa pun bisa `SELECT * FROM users` → dapat semua password
2. Tidak ada token per-user → RLS strict mustahil
3. Password tidak bisa di-rotate / di-reset oleh user sendiri

---

## 2. Arsitektur Setelah Migrasi

```
┌─────────────────┐   1. signInWithPassword(email, pwd)
│  Android App    │ ─────────────────────────────────►  ┌──────────────────┐
│  (Kotlin)       │                                      │  Supabase Auth   │
│                 │ ◄─────────────────────────────────  │  (managed)       │
│                 │   2. JWT access_token + refresh     └──────────────────┘
│                 │                                              │
│                 │   3. GET /rest/v1/findings                   │
│                 │      Authorization: Bearer <JWT>             │
│                 │ ────────────────────────────────►  ┌─────────▼────────┐
│                 │                                     │  PostgREST       │
│                 │   4. RLS check: JWT.user_id valid? │  (Supabase)      │
│                 │      User's role allow this row?   │                  │
│                 │ ◄─────────────────────────────────  └──────────────────┘
└─────────────────┘
```

Kolom `public.users.password` **dihapus**. Yang tersisa di `public.users` hanya **profil aplikasi** (role, vesselName, dutyStatus, dll.), di-link ke `auth.users(id)` via foreign key.

---

## 3. Pilihan SDK

### Opsi A — supabase-kt Official (Recommended)

Library resmi Supabase untuk Kotlin/Android. Handle JWT refresh otomatis, support Realtime, Storage, dll.

**Dependency** ([`gradle/libs.versions.toml`](gradle/libs.versions.toml)):
```toml
[versions]
supabaseKt = "3.0.3"
ktor = "3.0.1"

[libraries]
supabase-bom = { group = "io.github.jan-tennert.supabase", name = "bom", version.ref = "supabaseKt" }
supabase-auth = { group = "io.github.jan-tennert.supabase", name = "auth-kt" }
supabase-postgrest = { group = "io.github.jan-tennert.supabase", name = "postgrest-kt" }
ktor-client-android = { group = "io.ktor", name = "ktor-client-android", version.ref = "ktor" }
```

**`app/build.gradle.kts`:**
```kotlin
dependencies {
    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.auth)
    implementation(libs.supabase.postgrest)
    implementation(libs.ktor.client.android)
}
```

**Konsekuensi:** +Ktor (~1.2 MB), tapi paling reliable & maintained.

### Opsi B — Tetap pakai Retrofit (DIY JWT)

Tidak nambah library, tapi harus tulis sendiri logic refresh token + interceptor yang ganti Bearer header per request.

**Trade-off:** lebih ringan, tapi error-prone untuk token refresh. Pilih ini hanya kalau benar-benar ingin ukuran APK minimal.

Panduan di bawah pakai **Opsi A**.

---

## 4. Step-by-Step Migrasi

### STEP 1 — Backup database

Sebelum apapun, di Supabase Dashboard → Database → Backups → trigger manual backup. Atau:

```bash
pg_dump $SUPABASE_DB_URL > backup_pre_auth_migration.sql
```

### STEP 2 — Migrasi user existing ke `auth.users`

Jalankan di SQL Editor (Supabase Dashboard):

```sql
-- Untuk setiap user di public.users, buat akun auth.users dengan
-- password lama yang di-hash bcrypt. Pakai email sebagai key.
DO $$
DECLARE
    u RECORD;
    new_uid uuid;
BEGIN
    FOR u IN SELECT * FROM public.users LOOP
        -- Skip kalau sudah ada di auth.users
        IF EXISTS (SELECT 1 FROM auth.users WHERE email = u."email") THEN
            CONTINUE;
        END IF;

        -- Insert ke auth.users (Supabase akan auto-hash password)
        new_uid := gen_random_uuid();
        INSERT INTO auth.users (
            id, instance_id, email, encrypted_password,
            email_confirmed_at, created_at, updated_at,
            raw_app_meta_data, raw_user_meta_data,
            aud, role
        ) VALUES (
            new_uid,
            '00000000-0000-0000-0000-000000000000',
            u."email",
            crypt(u."password", gen_salt('bf')),  -- bcrypt hash
            now(),                                 -- auto-confirm
            now(), now(),
            jsonb_build_object('provider', 'email', 'providers', array['email']),
            jsonb_build_object('fullName', u."fullName", 'role', u."role"),
            'authenticated',
            'authenticated'
        );

        -- Update public.users.id supaya match dengan auth.uid()
        -- (akan kita pakai untuk RLS join)
        UPDATE public.users SET id = new_uid WHERE "email" = u."email";
    END LOOP;
END $$;
```

### STEP 3 — Ubah schema `public.users`

```sql
-- 1. Ubah primary key dari bigint serial ke uuid (match auth.users.id)
ALTER TABLE public.users DROP CONSTRAINT users_pkey;
ALTER TABLE public.users ALTER COLUMN id TYPE uuid USING id::text::uuid;
ALTER TABLE public.users ADD PRIMARY KEY (id);

-- 2. Foreign key ke auth.users
ALTER TABLE public.users
    ADD CONSTRAINT users_auth_fk FOREIGN KEY (id)
    REFERENCES auth.users(id) ON DELETE CASCADE;

-- 3. HAPUS kolom password (sudah pindah ke auth.users.encrypted_password)
ALTER TABLE public.users DROP COLUMN "password";

-- 4. Trigger auto-create profile row saat ada user baru di auth.users
CREATE OR REPLACE FUNCTION public.handle_new_auth_user()
RETURNS trigger AS $$
BEGIN
    INSERT INTO public.users (
        id, "email", "fullName", "instansi", "workerId",
        "phone", "isApproved", "role", "dutyStatus"
    ) VALUES (
        NEW.id,
        NEW.email,
        COALESCE(NEW.raw_user_meta_data->>'fullName', 'Petugas Baru'),
        COALESCE(NEW.raw_user_meta_data->>'instansi', 'BUJP'),
        COALESCE(NEW.raw_user_meta_data->>'workerId', 'PKJ-NEW'),
        COALESCE(NEW.raw_user_meta_data->>'phone', ''),
        false,                                                -- perlu approval admin
        COALESCE(NEW.raw_user_meta_data->>'role', 'PETUGAS'),
        'PENDING'
    )
    ON CONFLICT (id) DO NOTHING;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql SECURITY DEFINER;

DROP TRIGGER IF EXISTS on_auth_user_created ON auth.users;
CREATE TRIGGER on_auth_user_created
    AFTER INSERT ON auth.users
    FOR EACH ROW EXECUTE FUNCTION public.handle_new_auth_user();
```

### STEP 4 — Aktifkan RLS strict

```sql
-- Drop policy permissive lama
DROP POLICY IF EXISTS "anon_all_users"         ON public.users;
DROP POLICY IF EXISTS "anon_all_vessels"       ON public.vessels;
DROP POLICY IF EXISTS "anon_all_checkpoints"   ON public.checkpoints;
DROP POLICY IF EXISTS "anon_all_findings"      ON public.findings;
DROP POLICY IF EXISTS "anon_all_sos_alerts"    ON public.sos_alerts;
DROP POLICY IF EXISTS "anon_all_notifications" ON public.notifications;

-- Helper function: cek role current user
CREATE OR REPLACE FUNCTION public.current_user_role()
RETURNS text LANGUAGE sql STABLE AS $$
    SELECT "role" FROM public.users WHERE id = auth.uid()
$$;

CREATE OR REPLACE FUNCTION public.current_user_vessel()
RETURNS text LANGUAGE sql STABLE AS $$
    SELECT "vesselName" FROM public.users WHERE id = auth.uid()
$$;

-- USERS
CREATE POLICY "users_self_select" ON public.users FOR SELECT TO authenticated
    USING (id = auth.uid() OR public.current_user_role() IN ('ADMIN','PIC'));
CREATE POLICY "users_self_update" ON public.users FOR UPDATE TO authenticated
    USING (id = auth.uid() OR public.current_user_role() = 'ADMIN');
CREATE POLICY "users_admin_insert" ON public.users FOR INSERT TO authenticated
    WITH CHECK (public.current_user_role() = 'ADMIN' OR id = auth.uid());

-- VESSELS
CREATE POLICY "vessels_read_all" ON public.vessels FOR SELECT TO authenticated USING (true);
CREATE POLICY "vessels_admin_write" ON public.vessels FOR ALL TO authenticated
    USING (public.current_user_role() = 'ADMIN')
    WITH CHECK (public.current_user_role() = 'ADMIN');

-- CHECKPOINTS — petugas hanya kapalnya
CREATE POLICY "checkpoints_select" ON public.checkpoints FOR SELECT TO authenticated
    USING (
        public.current_user_role() IN ('ADMIN','PIC')
        OR "vesselName" = public.current_user_vessel()
    );
CREATE POLICY "checkpoints_write" ON public.checkpoints FOR INSERT, UPDATE TO authenticated
    WITH CHECK (
        public.current_user_role() IN ('ADMIN','PIC')
        OR "vesselName" = public.current_user_vessel()
    );

-- FINDINGS — PETUGAS hanya kapalnya
CREATE POLICY "findings_select" ON public.findings FOR SELECT TO authenticated
    USING (
        public.current_user_role() IN ('ADMIN','PIC')
        OR "vesselName" = public.current_user_vessel()
    );
CREATE POLICY "findings_insert" ON public.findings FOR INSERT TO authenticated WITH CHECK (true);
CREATE POLICY "findings_update" ON public.findings FOR UPDATE TO authenticated
    USING (
        public.current_user_role() IN ('ADMIN','PIC')
        OR "vesselName" = public.current_user_vessel()
    );

-- SOS_ALERTS — semua authenticated bisa, recipient ditentukan di client + receiveSos
CREATE POLICY "sos_all_authenticated" ON public.sos_alerts FOR ALL TO authenticated
    USING (true) WITH CHECK (true);

-- NOTIFICATIONS — read open untuk authenticated, write open (audit log)
CREATE POLICY "notifications_all_authenticated" ON public.notifications FOR ALL TO authenticated
    USING (true) WITH CHECK (true);
```

### STEP 5 — Refactor Android code

#### 5.1 Setup SupabaseClient pakai supabase-kt

Ganti [`SupabaseClient.kt`](app/src/main/java/com/example/data/remote/SupabaseClient.kt) dengan:

```kotlin
package com.example.data.remote

import com.example.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest

object SmartPatrolSupabase {
    val client: SupabaseClient by lazy {
        createSupabaseClient(
            supabaseUrl = BuildConfig.SUPABASE_URL.trim().removeSuffix("/"),
            supabaseKey = BuildConfig.SUPABASE_ANON_KEY.trim()
        ) {
            install(Auth) {
                // Token auto-refresh; persist session di EncryptedSharedPreferences
                alwaysAutoRefresh = true
                autoLoadFromStorage = true
            }
            install(Postgrest)
        }
    }

    val auth: Auth get() = client.auth
    val postgrest: Postgrest get() = client.postgrest
}
```

#### 5.2 Refactor `loginUser` di [`PatrolRepository.kt`](app/src/main/java/com/example/data/repository/PatrolRepository.kt)

```kotlin
suspend fun loginUser(email: String, authCode: String): Boolean {
    return try {
        // 1. Supabase Auth handle password verification + JWT issuance
        SmartPatrolSupabase.auth.signInWith(Email) {
            this.email = email
            this.password = authCode
        }
        val uid = SmartPatrolSupabase.auth.currentUserOrNull()?.id ?: return false

        // 2. Fetch profile dari public.users (JWT sudah otomatis dipakai postgrest)
        val profile = SmartPatrolSupabase.postgrest["users"]
            .select { filter { eq("id", uid) } }
            .decodeSingleOrNull<UserProfile>() ?: return false

        // 3. Validasi role + dutyStatus
        if (profile.role == "PETUGAS") {
            if (!profile.isApproved) {
                addSyncLog("⚠️ Akun belum disetujui Admin.")
                SmartPatrolSupabase.auth.signOut()
                return false
            }
            if (profile.dutyStatus != "ON_DUTY" || profile.vesselName == null) {
                addSyncLog("⚠️ Akun belum diassign ke kapal.")
                SmartPatrolSupabase.auth.signOut()
                return false
            }
        }

        // 4. Cache ke Room untuk offline (TANPA password)
        val localUser = UserEntity(
            fullName = profile.fullName,
            instansi = profile.instansi,
            workerId = profile.workerId,
            email = profile.email,
            password = "",                          // tidak lagi disimpan local
            phone = profile.phone ?: "",
            photoPath = profile.photoPath,
            isApproved = profile.isApproved,
            role = profile.role,
            vesselName = profile.vesselName,
            dutyStatus = profile.dutyStatus
        )
        userDao.insertUser(localUser)
        _currentUser.value = localUser
        startInboxPolling()
        true
    } catch (e: Exception) {
        Log.e("PatrolRepository", "Login gagal", e)
        addSyncLog("⚠️ Login gagal: ${e.localizedMessage}")
        false
    }
}
```

#### 5.3 Refactor `registerUser`

```kotlin
suspend fun registerUser(user: UserEntity): Boolean {
    return try {
        SmartPatrolSupabase.auth.signUpWith(Email) {
            this.email = user.email
            this.password = user.password   // password mentah dikirim, Supabase hash
            data = buildJsonObject {
                put("fullName", user.fullName)
                put("instansi", user.instansi)
                put("workerId", user.workerId)
                put("phone", user.phone)
                put("role", "PETUGAS")
            }
        }
        // Trigger handle_new_auth_user() di DB akan auto-buat row di public.users
        // dengan isApproved=false dan dutyStatus=PENDING.
        addSyncLog("✓ Akun '${user.fullName}' didaftarkan. Menunggu approval admin.")
        true
    } catch (e: Exception) {
        Log.e("PatrolRepository", "Register gagal", e)
        addSyncLog("⚠️ Registrasi gagal: ${e.localizedMessage}")
        false
    }
}
```

#### 5.4 Refactor semua call REST yang lain

Setiap `supabase!!.insert(...)` lama harus diganti dengan postgrest-kt syntax:

```kotlin
// Sebelum
supabase!!.insert("findings", mapFindingToSupabase(finding))

// Sesudah
SmartPatrolSupabase.postgrest["findings"].insert(finding)
```

Catatan: postgrest-kt pakai `kotlinx-serialization`. Tambahkan `@Serializable` ke `FindingEntity` dan rekan-rekannya, atau buat DTO terpisah supaya tidak coupling Room dengan serialization.

#### 5.5 Hapus mapper `mapUserToSupabase`

Setelah migrasi, **HAPUS** [`PatrolRepository.kt:158-167`](app/src/main/java/com/example/data/repository/PatrolRepository.kt) `mapUserToSupabase()` — kolom password tidak ada lagi di public.users.

#### 5.6 Update `logout()`

```kotlin
fun logout() {
    runBlocking { SmartPatrolSupabase.auth.signOut() }
    _currentUser.value = null
    stopInboxPolling()
}
```

### STEP 6 — Rotate anon key

Walaupun anon key sekarang tidak lagi bisa baca password (karena tabel password sudah di-hash & RLS strict), anon key yang ter-leak tetap bisa dipakai untuk **brute force signup** atau **spam INSERT** ke tabel public yang RLS-nya allow-all (sos_alerts, notifications).

1. Supabase Dashboard → Settings → API → **Reset anon key**
2. Update `.env` lokal dengan key baru
3. Pastikan `.env` sudah di `.gitignore`:
   ```
   .env
   .env.local
   ```
4. **Force-push** untuk hapus old key dari git history (kalau memang sudah pernah commit):
   ```bash
   git filter-repo --invert-paths --path .env
   git push origin --force --all
   ```
   ⚠️ destruktif, tim lain harus re-clone.

### STEP 7 — Test end-to-end

Checklist verifikasi setelah deploy:

- [ ] **Register baru** — user baru muncul di `auth.users` + auto-created profile di `public.users` dengan `isApproved=false`
- [ ] **Login petugas un-approved** — gagal dengan pesan "belum disetujui"
- [ ] **Admin approve via UI** — `dutyStatus` jadi OFF_DUTY
- [ ] **Admin assign ke kapal** — `dutyStatus` jadi ON_DUTY
- [ ] **Login petugas ON_DUTY** — sukses, dapat JWT, profil ter-fetch
- [ ] **PETUGAS kapal A query findings** — hanya dapat row dengan `vesselName='Kapal A'` (RLS enforced di server, bukan client filter)
- [ ] **PETUGAS kapal A coba INSERT finding `vesselName='Kapal B'`** — gagal (RLS violation)
- [ ] **PIC login** — dapat semua findings dari semua kapal
- [ ] **Trigger SOS** — INSERT sukses, polling device lain dapat notif
- [ ] **Manipulasi JWT (decode + ubah role di payload)** — request ditolak (signature invalid)
- [ ] **Anon key dipakai langsung** — `SELECT * FROM users` return empty (RLS block)

### STEP 8 — Monitoring

Setelah migrasi:
- Supabase Dashboard → Auth → Users — pantau pendaftaran baru
- Supabase Dashboard → Database → Logs — cek error RLS (sering muncul saat ada query yang lupa di-policy)
- Set up alert email di Auth → Email Templates untuk welcome / reset password

---

## 5. Rollback Plan

Bila ada masalah serius pasca-migrasi, rollback:

```sql
-- 1. Drop trigger auto-create
DROP TRIGGER IF EXISTS on_auth_user_created ON auth.users;
DROP FUNCTION IF EXISTS public.handle_new_auth_user();

-- 2. Drop helper functions
DROP FUNCTION IF EXISTS public.current_user_role();
DROP FUNCTION IF EXISTS public.current_user_vessel();

-- 3. Drop RLS strict policies, kembalikan permissive
DROP POLICY IF EXISTS "users_self_select" ON public.users;
DROP POLICY IF EXISTS "users_self_update" ON public.users;
DROP POLICY IF EXISTS "users_admin_insert" ON public.users;
-- ... dst untuk semua tabel
CREATE POLICY "anon_all_users" ON public.users FOR ALL TO anon USING (true) WITH CHECK (true);
-- ... dst

-- 4. Tambah balik kolom password (dari backup)
ALTER TABLE public.users ADD COLUMN "password" text;
-- Restore dari backup SQL yang dibuat di STEP 1:
UPDATE public.users u
SET "password" = b."password"
FROM (SELECT * FROM backup_users) b
WHERE u.email = b.email;

-- 5. Drop FK ke auth.users
ALTER TABLE public.users DROP CONSTRAINT users_auth_fk;

-- 6. Hapus akun di auth.users yang tidak ada di backup
DELETE FROM auth.users
WHERE email NOT IN (SELECT email FROM public.users);
```

Lalu di Android, revert ke code lama (git revert commit migrasi auth) dan rebuild APK.

---

## 6. Estimasi Waktu

| Task | Estimasi |
|---|---|
| Backup + migrasi schema (STEP 1-4) | 30 menit |
| Setup supabase-kt + refactor SupabaseClient | 1 jam |
| Refactor loginUser + registerUser | 2 jam |
| Refactor semua REST call lain (sync, polling) | 3-4 jam |
| Testing end-to-end checklist | 2 jam |
| Rotate key + cleanup git history | 30 menit |
| **TOTAL** | **~9-10 jam** |

---

## 7. Catatan Tambahan

### Password Reset

Setelah Supabase Auth aktif, tambah fitur "Lupa Password" di [`LoginScreen.kt`](app/src/main/java/com/example/ui/screens/LoginScreen.kt):

```kotlin
suspend fun requestPasswordReset(email: String) {
    SmartPatrolSupabase.auth.resetPasswordForEmail(email)
}
```

User akan dapat email magic link dari Supabase. Konfigurasi template di Dashboard → Auth → Email Templates.

### Email Confirmation

Default: Supabase mengirim email konfirmasi sebelum user bisa login. Untuk app patroli yang akun dibuat oleh admin → matikan di Dashboard → Auth → Providers → Email → uncheck "Confirm email".

### Phone Auth (opsional)

Untuk petugas yang tidak punya email, bisa pakai OTP via SMS:
- Dashboard → Auth → Providers → Phone → enable Twilio/MessageBird
- Ganti `signInWith(Email)` jadi `signInWith(OTP)`

### Audit Log

Setelah pakai JWT, tambah column `created_by uuid REFERENCES auth.users(id)` di tabel `findings`, `sos_alerts`, dst untuk track siapa yang submit:

```sql
ALTER TABLE public.findings ADD COLUMN created_by uuid REFERENCES auth.users(id) DEFAULT auth.uid();
```

Sekarang tiap INSERT auto-record user yang nyubmit, tanpa perlu client kirim manual.

---

## 8. Referensi

- [Supabase Auth Docs](https://supabase.com/docs/guides/auth)
- [supabase-kt GitHub](https://github.com/jan-tennert/supabase-kt)
- [RLS Best Practices](https://supabase.com/docs/guides/auth/row-level-security)
- [Auth migration from custom](https://supabase.com/docs/guides/auth/migrating-to-supabase)
