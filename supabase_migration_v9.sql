-- SmartPatrol Supabase Migration v9
-- Run this on your Supabase SQL Editor to add support for new fields and tables.

-- 9.1: Add clientId, remoteId, reporterName, photoPaths to findings
ALTER TABLE findings ADD COLUMN IF NOT EXISTS "clientId" TEXT;
CREATE UNIQUE INDEX IF NOT EXISTS idx_findings_client_id ON findings("clientId") WHERE "clientId" IS NOT NULL;
ALTER TABLE findings ADD COLUMN IF NOT EXISTS "remoteId" TEXT;
ALTER TABLE findings ADD COLUMN IF NOT EXISTS "reporterName" TEXT;
ALTER TABLE findings ADD COLUMN IF NOT EXISTS "photoPaths" JSONB DEFAULT '[]';

-- 9.2: Add photoPathsJson to checkpoints
ALTER TABLE checkpoints ADD COLUMN IF NOT EXISTS "photoPathsJson" JSONB DEFAULT '[]';

-- 9.3: Create finding_updates table
CREATE TABLE IF NOT EXISTS finding_updates (
    id BIGSERIAL PRIMARY KEY,
    "clientId" TEXT NOT NULL UNIQUE,
    "findingClientId" TEXT NOT NULL,
    text TEXT NOT NULL,
    "photoPath" TEXT,
    "operatorName" TEXT NOT NULL,
    timestamp BIGINT NOT NULL,
    "isCloseAction" BOOLEAN DEFAULT false,
    "isSynced" BOOLEAN DEFAULT false,
    "vesselName" TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_finding_updates_finding_client_id ON finding_updates("findingClientId");

-- 9.4: RLS policies
ALTER TABLE findings ENABLE ROW LEVEL SECURITY;
ALTER TABLE finding_updates ENABLE ROW LEVEL SECURITY;

-- Policy: findings access for vessel crew + ADMIN/PIC
DROP POLICY IF EXISTS findings_vessel_access ON findings;
CREATE POLICY findings_vessel_access ON findings
    FOR ALL USING (
        auth.uid() IS NOT NULL AND (
            EXISTS (
                SELECT 1 FROM users 
                WHERE users.email = auth.email() 
                AND (users.role IN ('ADMIN','PIC') OR users."vesselName" = findings."vesselName")
            )
        )
    );

-- Policy: finding_updates access for vessel crew + ADMIN/PIC
DROP POLICY IF EXISTS finding_updates_vessel_access ON finding_updates;
CREATE POLICY finding_updates_vessel_access ON finding_updates
    FOR ALL USING (
        auth.uid() IS NOT NULL AND (
            EXISTS (
                SELECT 1 FROM users 
                WHERE users.email = auth.email() 
                AND (users.role IN ('ADMIN','PIC') OR users."vesselName" = finding_updates."vesselName")
            )
        )
    );
