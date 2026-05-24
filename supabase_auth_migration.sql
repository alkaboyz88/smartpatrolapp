-- =============================================================================
-- SmartPatrol — Migrasi ke Supabase Auth (Fase 2 Security Hardening)
-- =============================================================================
--
-- File ini menyelesaikan transisi dari login custom (password plaintext di
-- public.users) ke Supabase Auth (JWT + bcrypt managed). Setelah dijalankan:
--   • public.users.password DIHAPUS
--   • Semua user existing punya entry di auth.users dengan bcrypt hash
--   • RLS STRICT aktif: PETUGAS hanya lihat kapalnya, ADMIN/PIC bebas
--   • Trigger handle_new_auth_user() auto-create profile saat ada signup baru
--
-- CARA PAKAI:
--   1. PRE-FLIGHT (WAJIB): Supabase Dashboard → Database → Backups → trigger
--      manual backup. Atau jalankan: pg_dump $SUPABASE_DB_URL > backup.sql
--   2. Buka SQL Editor di Supabase Dashboard
--   3. Paste seluruh isi file ini → klik Run
--   4. Verifikasi pakai query di bagian "VERIFIKASI" di akhir file
--   5. Di Dashboard → Authentication → Providers → Email → uncheck
--      "Confirm email" (supaya user yang baru daftar bisa langsung login
--      tanpa konfirmasi email; karena flow approval ada di admin app).
--   6. Di Dashboard → Settings → API → Reset anon key → update .env lokal
--
-- ROLLBACK: lihat blok di akhir file.
--
-- Idempoten: aman dijalankan ulang.
-- =============================================================================


-- =============================================================================
-- STEP 1. Migrasi user existing ke auth.users
-- =============================================================================
-- Strategi: pakai kolom temporer `auth_uid` untuk simpan uuid baru, supaya
-- type change kolom id (bigint → uuid) bisa dilakukan di STEP 2 setelah
-- semua nilai uuid sudah siap.
--
-- ⚠ FIX dari versi sebelumnya: dulu UPDATE id langsung gagal karena tipe
--   masih bigint pada saat migrasi. Sekarang pakai kolom temporer dulu.

-- 1a. Tambah kolom temporer untuk simpan uuid dari auth.users
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS auth_uid uuid;

-- 1b. Loop semua user, insert ke auth.users + isi kolom auth_uid
DO $$
DECLARE
    u RECORD;
    new_uid uuid;
BEGIN
    FOR u IN SELECT * FROM public.users LOOP
        -- Kalau email sudah ada di auth.users (rerun atau di-create manual),
        -- ambil uuid existing dan link saja.
        IF EXISTS (SELECT 1 FROM auth.users WHERE email = u."email") THEN
            UPDATE public.users
            SET auth_uid = (SELECT id FROM auth.users WHERE email = u."email")
            WHERE "email" = u."email";
            CONTINUE;
        END IF;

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
            crypt(u."password", gen_salt('bf')),
            now(),
            now(), now(),
            jsonb_build_object('provider', 'email', 'providers', array['email']),
            jsonb_build_object(
                'fullName', u."fullName",
                'instansi', u."instansi",
                'workerId', u."workerId",
                'phone',    u."phone",
                'role',     u."role"
            ),
            'authenticated',
            'authenticated'
        );

        UPDATE public.users SET auth_uid = new_uid WHERE "email" = u."email";
    END LOOP;
END $$;


-- =============================================================================
-- STEP 2. Ubah schema public.users — id = uuid, drop kolom password
-- =============================================================================

-- 2a. Pastikan semua row punya auth_uid (kalau ada NULL, ada bug di STEP 1)
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM public.users WHERE auth_uid IS NULL) THEN
        RAISE EXCEPTION 'STEP 1 incomplete: ada row di public.users dengan auth_uid NULL. Cek log STEP 1.';
    END IF;
END $$;

-- 2b. Ganti tipe kolom id dari bigint ke uuid pakai value dari auth_uid
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'users'
          AND column_name = 'id' AND data_type <> 'uuid'
    ) THEN
        ALTER TABLE public.users DROP CONSTRAINT IF EXISTS users_pkey CASCADE;
        ALTER TABLE public.users ALTER COLUMN id DROP DEFAULT;
        ALTER TABLE public.users ALTER COLUMN id TYPE uuid USING auth_uid;
        ALTER TABLE public.users ADD PRIMARY KEY (id);
    END IF;
END $$;

-- 2c. Drop kolom temporer (sudah tidak dibutuhkan)
ALTER TABLE public.users DROP COLUMN IF EXISTS auth_uid;

-- 2d. Drop sequence lama bigserial (sudah tidak dipakai)
DROP SEQUENCE IF EXISTS public.users_id_seq CASCADE;

-- 2e. Foreign key ke auth.users (idempoten — drop dulu kalau sudah ada)
ALTER TABLE public.users DROP CONSTRAINT IF EXISTS users_auth_fk;
ALTER TABLE public.users
    ADD CONSTRAINT users_auth_fk FOREIGN KEY (id)
    REFERENCES auth.users(id) ON DELETE CASCADE;

-- 2f. HAPUS kolom password (sudah pindah ke auth.users.encrypted_password)
ALTER TABLE public.users DROP COLUMN IF EXISTS "password";


-- =============================================================================
-- STEP 3. Trigger auto-create profile saat ada signup baru
-- =============================================================================
-- Setiap kali aplikasi mobile call /auth/v1/signup, Supabase insert ke
-- auth.users. Trigger ini menangkapnya dan otomatis bikin row di public.users
-- dengan isApproved=false (perlu approval admin) dan dutyStatus=PENDING.

CREATE OR REPLACE FUNCTION public.handle_new_auth_user()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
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
        false,                                      -- perlu approval admin
        COALESCE(NEW.raw_user_meta_data->>'role', 'PETUGAS'),
        'PENDING'
    )
    ON CONFLICT (id) DO NOTHING;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS on_auth_user_created ON auth.users;
CREATE TRIGGER on_auth_user_created
    AFTER INSERT ON auth.users
    FOR EACH ROW EXECUTE FUNCTION public.handle_new_auth_user();


-- =============================================================================
-- STEP 4. Helper functions untuk RLS
-- =============================================================================

CREATE OR REPLACE FUNCTION public.current_user_role()
RETURNS text
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
    SELECT "role" FROM public.users WHERE id = auth.uid()
$$;

CREATE OR REPLACE FUNCTION public.current_user_vessel()
RETURNS text
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
    SELECT "vesselName" FROM public.users WHERE id = auth.uid()
$$;


-- =============================================================================
-- STEP 5. RLS STRICT — drop policy permissive lama, pasang strict
-- =============================================================================

-- Drop semua policy permissive [A] dari supabase_schema.sql
DROP POLICY IF EXISTS "anon_all_users"         ON public.users;
DROP POLICY IF EXISTS "anon_all_vessels"       ON public.vessels;
DROP POLICY IF EXISTS "anon_all_checkpoints"   ON public.checkpoints;
DROP POLICY IF EXISTS "anon_all_findings"      ON public.findings;
DROP POLICY IF EXISTS "anon_all_sos_alerts"    ON public.sos_alerts;
DROP POLICY IF EXISTS "anon_all_notifications" ON public.notifications;

-- USERS — self-access untuk authenticated; admin/pic boleh semua
DROP POLICY IF EXISTS "users_self_select" ON public.users;
DROP POLICY IF EXISTS "users_self_update" ON public.users;
DROP POLICY IF EXISTS "users_admin_insert" ON public.users;

CREATE POLICY "users_self_select" ON public.users FOR SELECT TO authenticated
    USING (id = auth.uid() OR public.current_user_role() IN ('ADMIN','PIC'));

CREATE POLICY "users_self_update" ON public.users FOR UPDATE TO authenticated
    USING (id = auth.uid() OR public.current_user_role() = 'ADMIN')
    WITH CHECK (id = auth.uid() OR public.current_user_role() = 'ADMIN');

CREATE POLICY "users_admin_insert" ON public.users FOR INSERT TO authenticated
    WITH CHECK (public.current_user_role() = 'ADMIN' OR id = auth.uid());

-- VESSELS — semua authenticated boleh baca; tulis hanya ADMIN
DROP POLICY IF EXISTS "vessels_read_all"    ON public.vessels;
DROP POLICY IF EXISTS "vessels_admin_write" ON public.vessels;

CREATE POLICY "vessels_read_all" ON public.vessels FOR SELECT TO authenticated USING (true);
CREATE POLICY "vessels_admin_write" ON public.vessels FOR ALL TO authenticated
    USING (public.current_user_role() = 'ADMIN')
    WITH CHECK (public.current_user_role() = 'ADMIN');

-- CHECKPOINTS — PETUGAS hanya kapalnya
DROP POLICY IF EXISTS "checkpoints_select" ON public.checkpoints;
DROP POLICY IF EXISTS "checkpoints_insert" ON public.checkpoints;
DROP POLICY IF EXISTS "checkpoints_update" ON public.checkpoints;

CREATE POLICY "checkpoints_select" ON public.checkpoints FOR SELECT TO authenticated
    USING (
        public.current_user_role() IN ('ADMIN','PIC')
        OR "vesselName" = public.current_user_vessel()
    );
CREATE POLICY "checkpoints_insert" ON public.checkpoints FOR INSERT TO authenticated
    WITH CHECK (
        public.current_user_role() IN ('ADMIN','PIC')
        OR "vesselName" = public.current_user_vessel()
    );
CREATE POLICY "checkpoints_update" ON public.checkpoints FOR UPDATE TO authenticated
    USING (
        public.current_user_role() IN ('ADMIN','PIC')
        OR "vesselName" = public.current_user_vessel()
    );

-- FINDINGS — PETUGAS hanya kapalnya
DROP POLICY IF EXISTS "findings_select" ON public.findings;
DROP POLICY IF EXISTS "findings_insert" ON public.findings;
DROP POLICY IF EXISTS "findings_update" ON public.findings;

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

-- SOS_ALERTS — semua authenticated boleh (kebutuhan inter-device)
DROP POLICY IF EXISTS "sos_all_authenticated" ON public.sos_alerts;
CREATE POLICY "sos_all_authenticated" ON public.sos_alerts FOR ALL TO authenticated
    USING (true) WITH CHECK (true);

-- NOTIFICATIONS — semua authenticated boleh
DROP POLICY IF EXISTS "notifications_all_authenticated" ON public.notifications;
CREATE POLICY "notifications_all_authenticated" ON public.notifications FOR ALL TO authenticated
    USING (true) WITH CHECK (true);


-- =============================================================================
-- VERIFIKASI
-- =============================================================================
-- Jalankan query di bawah satu per satu untuk memastikan migrasi sukses:
--
--   -- 1. Pastikan kolom password sudah dihapus:
--   SELECT column_name FROM information_schema.columns
--   WHERE table_schema='public' AND table_name='users';
--   -- Tidak boleh ada baris 'password'
--
--   -- 2. Pastikan semua user di public.users punya pasangan di auth.users:
--   SELECT u."email", au.email IS NOT NULL AS has_auth
--   FROM public.users u LEFT JOIN auth.users au ON au.id = u.id;
--   -- Semua has_auth harus true
--
--   -- 3. Cek trigger sudah aktif:
--   SELECT trigger_name FROM information_schema.triggers
--   WHERE event_object_schema='auth' AND event_object_table='users';
--   -- Harus return 'on_auth_user_created'
--
--   -- 4. Test RLS dengan anon role (harus return 0 rows):
--   SET ROLE anon;
--   SELECT * FROM public.users LIMIT 1;
--   -- Harus error atau return 0 rows (RLS block anon)
--   RESET ROLE;


-- =============================================================================
-- ROLLBACK PLAN (kalau perlu balik ke kondisi pre-migrasi)
-- =============================================================================
-- 1. Drop trigger:
--    DROP TRIGGER IF EXISTS on_auth_user_created ON auth.users;
--    DROP FUNCTION IF EXISTS public.handle_new_auth_user();
--    DROP FUNCTION IF EXISTS public.current_user_role();
--    DROP FUNCTION IF EXISTS public.current_user_vessel();
--
-- 2. Drop policy strict, restore permissive (jalankan supabase_schema.sql).
--
-- 3. Tambah balik kolom password (dari backup yang dibuat di STEP 0):
--    ALTER TABLE public.users ADD COLUMN "password" text;
--    -- Lalu restore data dari backup.sql via psql.
--
-- 4. Drop FK ke auth.users:
--    ALTER TABLE public.users DROP CONSTRAINT IF EXISTS users_auth_fk;
--
-- 5. Hapus akun auth.users (opsional):
--    DELETE FROM auth.users
--    WHERE email NOT IN (SELECT email FROM public.users);
--
-- 6. Di Android, revert ke commit sebelum security audit fix dan rebuild APK.
-- =============================================================================
