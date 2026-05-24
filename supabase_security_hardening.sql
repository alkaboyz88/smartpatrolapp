-- =============================================================================
-- SmartPatrol - Security hardening production
-- =============================================================================
-- Jalankan file ini SETELAH supabase_auth_migration.sql.
-- Target:
--   1. Hapus policy anon/permissive.
--   2. Tambah audit ownership pada tabel operasional.
--   3. Kunci RLS berbasis role dan vessel assignment.
--   4. Cegah user non-admin mengubah field privilege di public.users.
--
-- Catatan: certificate pinning tidak dikerjakan di SQL. Itu tetap keputusan
-- operasional Android setelah proses monitoring/rotasi sertifikat siap.
-- =============================================================================

BEGIN;

DO $$
DECLARE
    user_id_type text;
BEGIN
    SELECT data_type INTO user_id_type
    FROM information_schema.columns
    WHERE table_schema = 'public'
      AND table_name = 'users'
      AND column_name = 'id';

    IF user_id_type IS DISTINCT FROM 'uuid' THEN
        RAISE EXCEPTION
            'public.users.id harus uuid. Jalankan supabase_auth_migration.sql sebelum hardening ini.';
    END IF;
END $$;

-- -----------------------------------------------------------------------------
-- Helper RLS
-- -----------------------------------------------------------------------------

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

CREATE OR REPLACE FUNCTION public.set_updated_at()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION public.prevent_user_security_field_tamper()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    actor_role text;
BEGIN
    actor_role := public.current_user_role();

    IF auth.uid() = OLD.id AND actor_role IS DISTINCT FROM 'ADMIN' THEN
        IF NEW.id IS DISTINCT FROM OLD.id
            OR NEW."email" IS DISTINCT FROM OLD."email"
            OR NEW."isApproved" IS DISTINCT FROM OLD."isApproved"
            OR NEW."role" IS DISTINCT FROM OLD."role"
            OR NEW."vesselName" IS DISTINCT FROM OLD."vesselName"
            OR NEW."dutyStatus" IS DISTINCT FROM OLD."dutyStatus"
        THEN
            RAISE EXCEPTION 'User non-admin tidak boleh mengubah field privilege akun.';
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

-- -----------------------------------------------------------------------------
-- Audit columns
-- -----------------------------------------------------------------------------

ALTER TABLE public.findings
    ADD COLUMN IF NOT EXISTS created_by uuid REFERENCES auth.users(id),
    ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

ALTER TABLE public.sos_alerts
    ADD COLUMN IF NOT EXISTS created_by uuid REFERENCES auth.users(id),
    ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

ALTER TABLE public.checkpoints
    ADD COLUMN IF NOT EXISTS created_by uuid REFERENCES auth.users(id),
    ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

ALTER TABLE public.notifications
    ADD COLUMN IF NOT EXISTS created_by uuid REFERENCES auth.users(id),
    ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

ALTER TABLE public.users
    ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

ALTER TABLE public.vessels
    ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

ALTER TABLE public.findings      ALTER COLUMN created_by SET DEFAULT auth.uid();
ALTER TABLE public.sos_alerts    ALTER COLUMN created_by SET DEFAULT auth.uid();
ALTER TABLE public.checkpoints   ALTER COLUMN created_by SET DEFAULT auth.uid();
ALTER TABLE public.notifications ALTER COLUMN created_by SET DEFAULT auth.uid();

CREATE INDEX IF NOT EXISTS idx_findings_created_by      ON public.findings(created_by);
CREATE INDEX IF NOT EXISTS idx_sos_alerts_created_by    ON public.sos_alerts(created_by);
CREATE INDEX IF NOT EXISTS idx_checkpoints_created_by   ON public.checkpoints(created_by);
CREATE INDEX IF NOT EXISTS idx_notifications_created_by ON public.notifications(created_by);

DROP TRIGGER IF EXISTS set_users_updated_at ON public.users;
CREATE TRIGGER set_users_updated_at
    BEFORE UPDATE ON public.users
    FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

DROP TRIGGER IF EXISTS set_vessels_updated_at ON public.vessels;
CREATE TRIGGER set_vessels_updated_at
    BEFORE UPDATE ON public.vessels
    FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

DROP TRIGGER IF EXISTS set_checkpoints_updated_at ON public.checkpoints;
CREATE TRIGGER set_checkpoints_updated_at
    BEFORE UPDATE ON public.checkpoints
    FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

DROP TRIGGER IF EXISTS set_findings_updated_at ON public.findings;
CREATE TRIGGER set_findings_updated_at
    BEFORE UPDATE ON public.findings
    FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

DROP TRIGGER IF EXISTS set_sos_alerts_updated_at ON public.sos_alerts;
CREATE TRIGGER set_sos_alerts_updated_at
    BEFORE UPDATE ON public.sos_alerts
    FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

DROP TRIGGER IF EXISTS set_notifications_updated_at ON public.notifications;
CREATE TRIGGER set_notifications_updated_at
    BEFORE UPDATE ON public.notifications
    FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

DROP TRIGGER IF EXISTS prevent_user_security_field_tamper ON public.users;
CREATE TRIGGER prevent_user_security_field_tamper
    BEFORE UPDATE ON public.users
    FOR EACH ROW EXECUTE FUNCTION public.prevent_user_security_field_tamper();

-- -----------------------------------------------------------------------------
-- RLS strict
-- -----------------------------------------------------------------------------

ALTER TABLE public.users         ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.vessels       ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.checkpoints   ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.findings      ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.sos_alerts    ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.notifications ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "anon_all_users"         ON public.users;
DROP POLICY IF EXISTS "anon_all_vessels"       ON public.vessels;
DROP POLICY IF EXISTS "anon_all_checkpoints"   ON public.checkpoints;
DROP POLICY IF EXISTS "anon_all_findings"      ON public.findings;
DROP POLICY IF EXISTS "anon_all_sos_alerts"    ON public.sos_alerts;
DROP POLICY IF EXISTS "anon_all_notifications" ON public.notifications;

DROP POLICY IF EXISTS "users_self_select" ON public.users;
DROP POLICY IF EXISTS "users_self_update" ON public.users;
DROP POLICY IF EXISTS "users_admin_insert" ON public.users;
DROP POLICY IF EXISTS "users_select_self_or_management" ON public.users;
DROP POLICY IF EXISTS "users_update_self_profile_or_admin" ON public.users;
DROP POLICY IF EXISTS "users_insert_self_or_admin" ON public.users;
DROP POLICY IF EXISTS "users_delete_admin" ON public.users;

CREATE POLICY "users_select_self_or_management" ON public.users
FOR SELECT TO authenticated
USING (id = auth.uid() OR public.current_user_role() IN ('ADMIN', 'PIC'));

CREATE POLICY "users_update_self_profile_or_admin" ON public.users
FOR UPDATE TO authenticated
USING (id = auth.uid() OR public.current_user_role() = 'ADMIN')
WITH CHECK (id = auth.uid() OR public.current_user_role() = 'ADMIN');

CREATE POLICY "users_insert_self_or_admin" ON public.users
FOR INSERT TO authenticated
WITH CHECK (id = auth.uid() OR public.current_user_role() = 'ADMIN');

CREATE POLICY "users_delete_admin" ON public.users
FOR DELETE TO authenticated
USING (public.current_user_role() = 'ADMIN');

DROP POLICY IF EXISTS "vessels_read_all" ON public.vessels;
DROP POLICY IF EXISTS "vessels_admin_write" ON public.vessels;
DROP POLICY IF EXISTS "vessels_select_authenticated" ON public.vessels;
DROP POLICY IF EXISTS "vessels_insert_admin" ON public.vessels;
DROP POLICY IF EXISTS "vessels_update_admin" ON public.vessels;
DROP POLICY IF EXISTS "vessels_delete_admin" ON public.vessels;

CREATE POLICY "vessels_select_authenticated" ON public.vessels
FOR SELECT TO authenticated
USING (true);

CREATE POLICY "vessels_insert_admin" ON public.vessels
FOR INSERT TO authenticated
WITH CHECK (public.current_user_role() = 'ADMIN');

CREATE POLICY "vessels_update_admin" ON public.vessels
FOR UPDATE TO authenticated
USING (public.current_user_role() = 'ADMIN')
WITH CHECK (public.current_user_role() = 'ADMIN');

CREATE POLICY "vessels_delete_admin" ON public.vessels
FOR DELETE TO authenticated
USING (public.current_user_role() = 'ADMIN');

DROP POLICY IF EXISTS "checkpoints_select" ON public.checkpoints;
DROP POLICY IF EXISTS "checkpoints_insert" ON public.checkpoints;
DROP POLICY IF EXISTS "checkpoints_update" ON public.checkpoints;
DROP POLICY IF EXISTS "checkpoints_delete_admin" ON public.checkpoints;

CREATE POLICY "checkpoints_select" ON public.checkpoints
FOR SELECT TO authenticated
USING (
    public.current_user_role() IN ('ADMIN', 'PIC')
    OR "vesselName" = public.current_user_vessel()
);

CREATE POLICY "checkpoints_insert" ON public.checkpoints
FOR INSERT TO authenticated
WITH CHECK (
    (created_by IS NULL OR created_by = auth.uid())
    AND (
        public.current_user_role() IN ('ADMIN', 'PIC')
        OR "vesselName" = public.current_user_vessel()
    )
);

CREATE POLICY "checkpoints_update" ON public.checkpoints
FOR UPDATE TO authenticated
USING (
    public.current_user_role() IN ('ADMIN', 'PIC')
    OR "vesselName" = public.current_user_vessel()
)
WITH CHECK (
    public.current_user_role() IN ('ADMIN', 'PIC')
    OR "vesselName" = public.current_user_vessel()
);

CREATE POLICY "checkpoints_delete_admin" ON public.checkpoints
FOR DELETE TO authenticated
USING (public.current_user_role() = 'ADMIN');

DROP POLICY IF EXISTS "findings_select" ON public.findings;
DROP POLICY IF EXISTS "findings_insert" ON public.findings;
DROP POLICY IF EXISTS "findings_update" ON public.findings;
DROP POLICY IF EXISTS "findings_delete_admin" ON public.findings;

CREATE POLICY "findings_select" ON public.findings
FOR SELECT TO authenticated
USING (
    public.current_user_role() IN ('ADMIN', 'PIC')
    OR "vesselName" = public.current_user_vessel()
    OR created_by = auth.uid()
);

CREATE POLICY "findings_insert" ON public.findings
FOR INSERT TO authenticated
WITH CHECK (
    (created_by IS NULL OR created_by = auth.uid())
    AND "source" IN ('PATROL', 'LAPOR_BARU', 'SOS')
    AND (
        public.current_user_role() IN ('ADMIN', 'PIC')
        OR "vesselName" = public.current_user_vessel()
    )
);

CREATE POLICY "findings_update" ON public.findings
FOR UPDATE TO authenticated
USING (
    public.current_user_role() IN ('ADMIN', 'PIC')
    OR (created_by = auth.uid() AND "vesselName" = public.current_user_vessel())
)
WITH CHECK (
    (created_by IS NULL OR created_by = auth.uid() OR public.current_user_role() IN ('ADMIN', 'PIC'))
    AND "source" IN ('PATROL', 'LAPOR_BARU', 'SOS')
    AND (
        public.current_user_role() IN ('ADMIN', 'PIC')
        OR "vesselName" = public.current_user_vessel()
    )
);

CREATE POLICY "findings_delete_admin" ON public.findings
FOR DELETE TO authenticated
USING (public.current_user_role() = 'ADMIN');

DROP POLICY IF EXISTS "sos_all_authenticated" ON public.sos_alerts;
DROP POLICY IF EXISTS "sos_select_role_or_recipient" ON public.sos_alerts;
DROP POLICY IF EXISTS "sos_insert_own_vessel" ON public.sos_alerts;
DROP POLICY IF EXISTS "sos_update_role_or_vessel" ON public.sos_alerts;
DROP POLICY IF EXISTS "sos_delete_admin" ON public.sos_alerts;

CREATE POLICY "sos_select_role_or_recipient" ON public.sos_alerts
FOR SELECT TO authenticated
USING (
    public.current_user_role() IN ('ADMIN', 'PIC')
    OR "vesselName" = public.current_user_vessel()
    OR EXISTS (
        SELECT 1
        FROM public.vessels v
        WHERE v."name" = public.current_user_vessel()
          AND v."receiveSos" = true
    )
);

CREATE POLICY "sos_insert_own_vessel" ON public.sos_alerts
FOR INSERT TO authenticated
WITH CHECK (
    (created_by IS NULL OR created_by = auth.uid())
    AND (
        public.current_user_role() IN ('ADMIN', 'PIC')
        OR "vesselName" = public.current_user_vessel()
    )
);

CREATE POLICY "sos_update_role_or_vessel" ON public.sos_alerts
FOR UPDATE TO authenticated
USING (
    public.current_user_role() IN ('ADMIN', 'PIC')
    OR "vesselName" = public.current_user_vessel()
)
WITH CHECK (
    public.current_user_role() IN ('ADMIN', 'PIC')
    OR "vesselName" = public.current_user_vessel()
);

CREATE POLICY "sos_delete_admin" ON public.sos_alerts
FOR DELETE TO authenticated
USING (public.current_user_role() = 'ADMIN');

DROP POLICY IF EXISTS "notifications_all_authenticated" ON public.notifications;
DROP POLICY IF EXISTS "notifications_select_own_or_management" ON public.notifications;
DROP POLICY IF EXISTS "notifications_insert_own" ON public.notifications;
DROP POLICY IF EXISTS "notifications_update_own_or_management" ON public.notifications;
DROP POLICY IF EXISTS "notifications_delete_admin" ON public.notifications;

CREATE POLICY "notifications_select_own_or_management" ON public.notifications
FOR SELECT TO authenticated
USING (
    public.current_user_role() IN ('ADMIN', 'PIC')
    OR created_by = auth.uid()
);

CREATE POLICY "notifications_insert_own" ON public.notifications
FOR INSERT TO authenticated
WITH CHECK (created_by IS NULL OR created_by = auth.uid());

CREATE POLICY "notifications_update_own_or_management" ON public.notifications
FOR UPDATE TO authenticated
USING (
    public.current_user_role() IN ('ADMIN', 'PIC')
    OR created_by = auth.uid()
)
WITH CHECK (
    public.current_user_role() IN ('ADMIN', 'PIC')
    OR created_by = auth.uid()
);

CREATE POLICY "notifications_delete_admin" ON public.notifications
FOR DELETE TO authenticated
USING (public.current_user_role() = 'ADMIN');

COMMIT;
