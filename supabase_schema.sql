-- =============================================================================
-- SmartPatrol — Supabase PostgreSQL Schema (DEV/BOOTSTRAP ONLY)
-- =============================================================================
--
-- ⛔ STOP — JANGAN JALANKAN FILE INI KALAU SUPABASE PROJECT SUDAH AKTIF ⛔
--
-- File ini HANYA untuk bootstrap schema awal di Supabase project KOSONG.
-- Bagian RLS di file ini menggunakan policy PERMISSIVE (anon_all_*) yang
-- TIDAK AMAN untuk production — siapa pun dengan publishable/anon key bisa
-- baca, tulis, hapus seluruh data, termasuk tabel users.
--
-- KALAU SUPABASE PROJECT ANDA SUDAH PERNAH DIJALANKAN supabase_auth_migration.sql
-- (RLS strict + Supabase Auth aktif), JANGAN re-run file ini — akan mereset RLS
-- ke permissive dan undo seluruh security hardening.
--
-- ALUR YANG BENAR untuk project baru:
--   1. Run file ini SEKALI untuk bootstrap tabel + seed dev data.
--   2. SEGERA run supabase_auth_migration.sql untuk migrasi ke Supabase Auth
--      + RLS strict. SETELAH itu, file ini "frozen" — tidak boleh di-run lagi.
--
-- VERIFIKASI status RLS Anda saat ini (jalankan di SQL Editor):
--   SELECT polname FROM pg_policy WHERE polrelid = 'public.users'::regclass;
--   -- Kalau muncul "users_self_select" → RLS strict aktif → JANGAN run file ini.
--   -- Kalau muncul "anon_all_users"    → masih permissive → segera jalankan
--   --   supabase_auth_migration.sql untuk hardening.
--
-- =============================================================================
--
-- CARA PAKAI (HANYA untuk Supabase project baru/kosong):
--   1. Buka Supabase Dashboard → SQL Editor
--   2. Paste seluruh isi file ini
--   3. Klik "Run"
--   4. Verifikasi di Table Editor: harus muncul 6 tabel (users, vessels,
--      checkpoints, findings, sos_alerts, notifications)
--   5. LANJUTKAN dengan supabase_auth_migration.sql untuk RLS strict.
--
-- CATATAN PENTING tentang IDENTIFIER:
--   Aplikasi Android menulis payload dengan camelCase (vesselName, isResolved,
--   findingDescription, dst.) — bukan snake_case standar PostgreSQL. Oleh karena
--   itu semua nama kolom DI-QUOTE supaya case-sensitive. JANGAN ubah quoting-nya
--   atau payload dari Retrofit akan ditolak Supabase dengan error "column does
--   not exist".
--
-- =============================================================================


-- =============================================================================
-- 1. USERS
-- =============================================================================
-- Tabel akun (PETUGAS, PIC, ADMIN). Saat ini app pakai login custom yang
-- query langsung kolom "password" (plaintext). TODO untuk produksi: migrasi
-- ke Supabase Auth dan hapus kolom "password" dari sini.

CREATE TABLE IF NOT EXISTS public.users (
    id          bigserial PRIMARY KEY,
    "fullName"  text        NOT NULL,
    "instansi"  text        NOT NULL DEFAULT 'BUJP',
    "workerId"  text        NOT NULL,
    "email"     text        NOT NULL UNIQUE,
    "password"  text        NOT NULL,
    "phone"     text,
    "photoPath" text,
    "isApproved" boolean    NOT NULL DEFAULT false,
    "role"       text       NOT NULL DEFAULT 'PETUGAS',
    "vesselName" text,
    "dutyStatus" text       NOT NULL DEFAULT 'PENDING',
    created_at   timestamptz NOT NULL DEFAULT now()
);

-- Pastikan kolom-kolom baru sudah ada bila tabel sudah pernah dibuat dengan
-- skema lama (idempotent migration).
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS "role"       text NOT NULL DEFAULT 'PETUGAS';
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS "vesselName" text;
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS "dutyStatus" text NOT NULL DEFAULT 'PENDING';
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS "photoPath"  text;

CREATE INDEX IF NOT EXISTS idx_users_email      ON public.users ("email");
CREATE INDEX IF NOT EXISTS idx_users_duty       ON public.users ("dutyStatus", "role");
CREATE INDEX IF NOT EXISTS idx_users_vessel     ON public.users ("vesselName");


-- =============================================================================
-- 2. VESSELS
-- =============================================================================
-- Master kapal/armada. Primary key = name (sesuai VesselEntity di Room).
-- Field "receiveSos" jadi switch apakah kapal ini menerima SOS antar-kapal.

CREATE TABLE IF NOT EXISTS public.vessels (
    "name"           text        PRIMARY KEY,
    "type"           text        NOT NULL DEFAULT 'Crude Oil Product Cargo Carrier',
    "portOfRegistry" text        NOT NULL DEFAULT 'Jakarta, Indonesia',
    "breadthLength"  text        NOT NULL DEFAULT '82.4 m / 18.5 m',
    "imoNumber"      text        NOT NULL DEFAULT 'IMO 9726359',
    "yearBuilt"      text        NOT NULL DEFAULT '2018',
    "receiveSos"     boolean     NOT NULL DEFAULT true,
    created_at       timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE public.vessels ADD COLUMN IF NOT EXISTS "receiveSos" boolean NOT NULL DEFAULT true;


-- =============================================================================
-- 3. CHECKPOINTS
-- =============================================================================
-- Titik patroli per kapal. Status: PENDING, AMAN, TEMUAN, MISSED.

CREATE TABLE IF NOT EXISTS public.checkpoints (
    "id"                  bigint      PRIMARY KEY,  -- pakai id Room (auto-increment di client)
    "vesselName"          text        NOT NULL DEFAULT 'MT SINDANG',
    "title"               text        NOT NULL,
    "status"              text        NOT NULL DEFAULT 'PENDING',
    "timestamp"           bigint,
    "photoPath"           text,
    "latitude"            double precision,
    "longitude"           double precision,
    "isOfflineSubmit"     boolean     NOT NULL DEFAULT false,
    "findingDescription"  text,
    "findingCause"        text,
    "findingFollowup"     text,
    created_at            timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE public.checkpoints ADD COLUMN IF NOT EXISTS "findingDescription" text;
ALTER TABLE public.checkpoints ADD COLUMN IF NOT EXISTS "findingCause"       text;
ALTER TABLE public.checkpoints ADD COLUMN IF NOT EXISTS "findingFollowup"    text;
ALTER TABLE public.checkpoints ADD COLUMN IF NOT EXISTS "isOfflineSubmit"    boolean NOT NULL DEFAULT false;

CREATE INDEX IF NOT EXISTS idx_checkpoints_vessel ON public.checkpoints ("vesselName");
CREATE INDEX IF NOT EXISTS idx_checkpoints_status ON public.checkpoints ("status");


-- =============================================================================
-- 4. FINDINGS
-- =============================================================================
-- Laporan temuan. Field "source" baru ditambahkan untuk membedakan asal temuan
-- di UI: PATROL (kuning) | LAPOR_BARU (ungu) | SOS (merah).

CREATE TABLE IF NOT EXISTS public.findings (
    id            bigserial PRIMARY KEY,
    "checkpointId" bigint,                 -- -1 bila finding tidak terikat ke titik patroli (LAPOR_BARU / SOS)
    "title"        text       NOT NULL,
    "description"  text       NOT NULL,
    "cause"        text       NOT NULL,
    "followup"     text       NOT NULL,
    "photoPath"    text,
    "latitude"     double precision,
    "longitude"    double precision,
    "timestamp"    bigint     NOT NULL,
    "isOffline"    boolean    NOT NULL DEFAULT false,
    "vesselName"   text       NOT NULL DEFAULT 'MT SINDANG',
    "isResolved"   boolean    NOT NULL DEFAULT false,
    "pIcNotes"     text,
    "source"       text       NOT NULL DEFAULT 'PATROL',
    created_at     timestamptz NOT NULL DEFAULT now()
);

-- Migrasi kolom-kolom baru
ALTER TABLE public.findings ADD COLUMN IF NOT EXISTS "vesselName" text       NOT NULL DEFAULT 'MT SINDANG';
ALTER TABLE public.findings ADD COLUMN IF NOT EXISTS "isResolved" boolean    NOT NULL DEFAULT false;
ALTER TABLE public.findings ADD COLUMN IF NOT EXISTS "pIcNotes"   text;
ALTER TABLE public.findings ADD COLUMN IF NOT EXISTS "source"     text       NOT NULL DEFAULT 'PATROL';

CREATE INDEX IF NOT EXISTS idx_findings_vessel    ON public.findings ("vesselName");
CREATE INDEX IF NOT EXISTS idx_findings_source    ON public.findings ("source");
CREATE INDEX IF NOT EXISTS idx_findings_resolved  ON public.findings ("isResolved");
CREATE INDEX IF NOT EXISTS idx_findings_id_desc   ON public.findings (id DESC);  -- untuk polling watermark


-- =============================================================================
-- 5. SOS_ALERTS
-- =============================================================================
-- Alarm darurat. Polling Android pakai filter id > watermark untuk push notif
-- inter-device, jadi index DESC pada id penting.

CREATE TABLE IF NOT EXISTS public.sos_alerts (
    id           bigserial   PRIMARY KEY,
    "senderName" text        NOT NULL,
    "timestamp"  bigint      NOT NULL,
    "latitude"   double precision NOT NULL,
    "longitude"  double precision NOT NULL,
    "vesselName" text        NOT NULL DEFAULT 'MT SINDANG',
    "isResolved" boolean     NOT NULL DEFAULT false,
    created_at   timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_sos_vessel   ON public.sos_alerts ("vesselName");
CREATE INDEX IF NOT EXISTS idx_sos_resolved ON public.sos_alerts ("isResolved");
CREATE INDEX IF NOT EXISTS idx_sos_id_desc  ON public.sos_alerts (id DESC);


-- =============================================================================
-- 6. NOTIFICATIONS
-- =============================================================================
-- Log in-app notifications (PENDING, TEMUAN, SOS, INFO).

CREATE TABLE IF NOT EXISTS public.notifications (
    id          bigserial   PRIMARY KEY,
    "type"      text        NOT NULL,
    "title"     text        NOT NULL,
    "message"   text        NOT NULL,
    "timestamp" bigint      NOT NULL,
    "isRead"    boolean     NOT NULL DEFAULT false,
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_notifications_type ON public.notifications ("type");
CREATE INDEX IF NOT EXISTS idx_notifications_read ON public.notifications ("isRead");


-- =============================================================================
-- 7. ROW LEVEL SECURITY (RLS)
-- =============================================================================
--
-- App menggunakan anon key untuk semua request (lihat .env). Tanpa RLS,
-- siapa pun yang punya anon key bisa baca/tulis/hapus semua data.
--
-- DUA OPSI policy di bawah — pilih SALAH SATU:
--   [A] PERMISSIVE (default): cocok untuk DEMO/dev — allow all dari anon.
--       Aman bila aplikasi sudah validasi role di sisi client, tapi
--       TIDAK AMAN untuk produksi (siapa pun bisa SELECT users → password).
--
--   [B] STRICT: butuh migrasi ke Supabase Auth dulu. Allow hanya bila
--       request membawa JWT user yang valid dan role-nya sesuai.
--
-- Sekarang di-set ke [A] karena app belum pakai Supabase Auth.
-- Saat siap pindah ke [B], drop policy lama lalu uncomment blok [B].
--
-- =============================================================================

-- Enable RLS untuk semua tabel (idempoten)
ALTER TABLE public.users          ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.vessels        ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.checkpoints    ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.findings       ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.sos_alerts     ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.notifications  ENABLE ROW LEVEL SECURITY;

-- Drop policy lama supaya idempoten
DROP POLICY IF EXISTS "anon_all_users"         ON public.users;
DROP POLICY IF EXISTS "anon_all_vessels"       ON public.vessels;
DROP POLICY IF EXISTS "anon_all_checkpoints"   ON public.checkpoints;
DROP POLICY IF EXISTS "anon_all_findings"      ON public.findings;
DROP POLICY IF EXISTS "anon_all_sos_alerts"    ON public.sos_alerts;
DROP POLICY IF EXISTS "anon_all_notifications" ON public.notifications;

-- [A] PERMISSIVE: anon boleh SELECT/INSERT/UPDATE/DELETE di semua tabel.
CREATE POLICY "anon_all_users"         ON public.users         FOR ALL TO anon USING (true) WITH CHECK (true);
CREATE POLICY "anon_all_vessels"       ON public.vessels       FOR ALL TO anon USING (true) WITH CHECK (true);
CREATE POLICY "anon_all_checkpoints"   ON public.checkpoints   FOR ALL TO anon USING (true) WITH CHECK (true);
CREATE POLICY "anon_all_findings"      ON public.findings      FOR ALL TO anon USING (true) WITH CHECK (true);
CREATE POLICY "anon_all_sos_alerts"    ON public.sos_alerts    FOR ALL TO anon USING (true) WITH CHECK (true);
CREATE POLICY "anon_all_notifications" ON public.notifications FOR ALL TO anon USING (true) WITH CHECK (true);

-- ----------------------------------------------------------------------------
-- [B] STRICT (PRODUKSI) — comment blok [A] di atas, uncomment di bawah.
-- Prasyarat: aplikasi sudah migrasi ke Supabase Auth (signInWithPassword)
-- dan tabel users punya kolom id = auth.uid().
-- ----------------------------------------------------------------------------
--
-- -- users: hanya pemilik yang boleh SELECT/UPDATE; admin boleh semua
-- CREATE POLICY "users_self_select" ON public.users FOR SELECT TO authenticated
--   USING (auth.uid()::text = id::text OR (SELECT role FROM public.users WHERE id::text = auth.uid()::text) = 'ADMIN');
-- CREATE POLICY "users_self_update" ON public.users FOR UPDATE TO authenticated
--   USING (auth.uid()::text = id::text);
--
-- -- findings: PETUGAS hanya bisa lihat kapalnya; ADMIN/PIC semua
-- CREATE POLICY "findings_role_select" ON public.findings FOR SELECT TO authenticated
--   USING (
--     EXISTS (
--       SELECT 1 FROM public.users u
--       WHERE u.id::text = auth.uid()::text
--         AND (u.role IN ('ADMIN','PIC') OR u."vesselName" = public.findings."vesselName")
--     )
--   );
-- CREATE POLICY "findings_insert" ON public.findings FOR INSERT TO authenticated WITH CHECK (true);
--
-- -- sos_alerts: semua authenticated bisa INSERT, SELECT, UPDATE
-- CREATE POLICY "sos_authenticated_all" ON public.sos_alerts FOR ALL TO authenticated USING (true) WITH CHECK (true);
--
-- -- vessels, checkpoints, notifications: read open; write hanya ADMIN
-- CREATE POLICY "vessels_read"  ON public.vessels FOR SELECT TO authenticated USING (true);
-- CREATE POLICY "vessels_admin" ON public.vessels FOR INSERT,UPDATE,DELETE TO authenticated
--   USING ((SELECT role FROM public.users WHERE id::text = auth.uid()::text) = 'ADMIN');
--


-- =============================================================================
-- 8. SEED DATA (opsional — hapus blok ini kalau tidak butuh)
-- =============================================================================
-- Insert 2 kapal default dan akun admin demo supaya app langsung bisa dites
-- setelah fresh install. ON CONFLICT memastikan idempoten.

INSERT INTO public.vessels ("name", "type", "portOfRegistry", "breadthLength", "imoNumber", "yearBuilt", "receiveSos")
VALUES
    ('MT SINDANG', 'Crude Oil Product Cargo Carrier', 'Jakarta, Indonesia', '82.4 m / 18.5 m', 'IMO 9726359', '2018', true),
    ('MT WAYAME',  'LPG Carrier',                     'Surabaya, Indonesia', '74.2 m / 16.5 m', 'IMO 9817263', '2020', false)
ON CONFLICT ("name") DO NOTHING;

INSERT INTO public.users ("fullName", "instansi", "workerId", "email", "password", "phone", "isApproved", "role", "dutyStatus")
VALUES
    ('Administrator Pusat', 'INTERNAL', 'PKJ-00001', 'admin@smartpatrol.local', 'admin123', '0800000000', true, 'ADMIN', 'ON_DUTY')
ON CONFLICT ("email") DO NOTHING;


-- =============================================================================
-- VERIFIKASI
-- =============================================================================
-- Jalankan query di bawah untuk pastikan semua siap:
--
--   SELECT table_name FROM information_schema.tables
--   WHERE table_schema = 'public' ORDER BY table_name;
--   -- harus return: checkpoints, findings, notifications, sos_alerts, users, vessels
--
--   SELECT "name", "receiveSos" FROM public.vessels;
--   -- harus return MT SINDANG (true) dan MT WAYAME (false)
--
--   SELECT "email", "role" FROM public.users;
--   -- harus return admin@smartpatrol.local | ADMIN
--
-- =============================================================================
