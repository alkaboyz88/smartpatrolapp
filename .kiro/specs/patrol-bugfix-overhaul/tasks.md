# Implementation Plan: Patrol Bugfix Overhaul

## Overview

This plan implements the comprehensive overhaul of the SmartPatrol Android application across 10 phases: database migration, login persistence, vessel assignment sync, findings visibility, finding close/update workflow, camera documentation, realtime GPS, notification allowlist, Supabase schema updates, and testing.

## Tasks

### Phase 1: Database Schema & Migration

- [x] 1.1 Add `adminStateDirty` (Boolean, default false) and `adminStateUpdatedAt` (Long, default 0) fields to `UserEntity` in Entities.kt
- [x] 1.2 Add `clientId` (String?, default null), `remoteId` (String?, default null), `reporterName` (String?, default null), and `photoPathsJson` (String?, default null) fields to `FindingEntity` in Entities.kt
- [x] 1.3 Add `photoPathsJson` (String?, default null) field to `CheckpointEntity` in Entities.kt
- [x] 1.4 Create `FindingUpdateEntity` data class in Entities.kt with fields: id (PK autoGenerate), clientId (String), findingClientId (String), text (String), photoPath (String?), operatorName (String), timestamp (Long), isCloseAction (Boolean, default false), isSynced (Boolean, default false)
- [x] 1.5 Create `FindingUpdateDao` interface in Daos.kt with methods: insert, getUpdatesForFinding (Flow), getUnsynced, markSynced
- [x] 1.6 Add `getDirtyAdminUsers()` query to `UserDao` in Daos.kt: `SELECT * FROM users WHERE adminStateDirty = 1`
- [x] 1.7 Write `MIGRATION_8_9` object in AppDatabase.kt with ALTER TABLE statements for users, findings, checkpoints, and CREATE TABLE for finding_updates
- [x] 1.8 Update `AppDatabase` annotation to version 9, add `FindingUpdateEntity` to entities array, add abstract `findingUpdateDao()` method, register `MIGRATION_8_9` in the builder
- [x] 1.9 Export Room schema version 9 JSON by building the project and verifying `app/schemas/com.example.data.local.AppDatabase/9.json` is generated

### Phase 2: Login Session Persistence

- [x] 2.1 Add `getUserByEmail(email: String)` public method to PatrolRepository that delegates to `userDao.getUserByEmail()`
- [x] 2.2 Add `setCurrentUser(user: UserEntity)` and `clearCurrentUser()` public methods to PatrolRepository to update `_currentUser` StateFlow
- [x] 2.3 Add `refreshToken()` suspend method to PatrolRepository that calls SupabaseClient.authApi.refreshSession and saves the new session to SessionStore; returns Boolean success
- [x] 2.4 Implement `restoreSessionOrShowLogin()` private method in PatrolViewModel.init: check SessionStore.hasSession(), validate email exists in Room, attempt refresh if expired, set currentUser/activeVesselName/screen or clear and show login
- [x] 2.5 Modify `logout()` in PatrolViewModel to call `sessionStore.clear()`, `repository.stopInboxPolling()`, `repository.clearCurrentUser()`, and `setScreen("login")`
- [x] 2.6 Remove any existing code in PatrolViewModel.init that unconditionally sets screen to "login" — session restore must take priority

### Phase 3: Vessel Assignment Offline-First Sync

- [x] 3.1 Modify `assignUserToVessel()` in PatrolRepository to set `adminStateDirty = true` and `adminStateUpdatedAt = TimeSyncManager.getCurrentTimeMillis()` on the UserEntity before writing to Room
- [x] 3.2 Modify `unassignUserFromVessel()` in PatrolRepository to set `adminStateDirty = true` and `adminStateUpdatedAt`
- [x] 3.3 Modify `approveUser()` in PatrolRepository to set `adminStateDirty = true` and `adminStateUpdatedAt`
- [x] 3.4 Modify `setUserRole()` in PatrolRepository to set `adminStateDirty = true` and `adminStateUpdatedAt`
- [x] 3.5 Add `syncAdminStatesToServer()` method to PatrolRepository: query getDirtyAdminUsers(), iterate and PATCH each to Supabase, clear dirty flag only on individual success
- [x] 3.6 Add dirty-record protection in any user sync-from-server logic: skip overwriting vesselName, dutyStatus, role, isApproved when `adminStateDirty = true`
- [x] 3.7 Integrate `syncAdminStatesToServer()` into `syncLocalDataToServer()` method
- [x] 3.8 Implement exponential backoff retry: on sync failure, schedule retry starting at 10s, doubling up to 300s max; reset delay on success
- [x] 3.9 Trigger `syncLocalDataToServer()` within 10 seconds when connectivity is restored and dirty admin records exist (in the existing `setOnlineStatus(true)` path)

### Phase 4: Findings Visibility & Filtering

- [x] 4.1 Remove all mock/hardcoded finding data from PatrolViewModel and any screen composables
- [x] 4.2 Add `openFindings` and `closedFindings` StateFlows to PatrolViewModel: filter `findings` by `isResolved = false` and `isResolved = true` respectively, with count properties
- [x] 4.3 Add `selectedFindingsTab` MutableStateFlow (default "OPEN") and `selectedVesselFilter` MutableStateFlow (default null) to PatrolViewModel
- [x] 4.4 Create `filteredFindings` StateFlow that combines findings list with selectedFindingsTab and selectedVesselFilter to produce the displayed list
- [x] 4.5 Modify finding creation in `saveTemuanCheck()`, `submitLaporBaru()`, and SOS promotion to populate `reporterName` from `currentUser.value?.fullName`
- [x] 4.6 Modify finding creation to generate and assign a UUID `clientId` on every new FindingEntity (use `java.util.UUID.randomUUID().toString()`)
- [x] 4.7 Implement SOS-to-Finding promotion: when a local SOS is triggered or remote SOS is polled, create/upsert a FindingEntity with `source = "SOS"` using the SOS id as conflict key
- [x] 4.8 Create SOS detail view composable showing sender name, vessel name, NTP datetime, and GPS coordinates
- [~] 4.9 Add empty-state composable for findings list when filtered results are empty

### Phase 5: Finding Close & Update Workflow

- [~] 5.1 Add `closeFinding(findingId: Int, notes: String, operatorName: String)` method to PatrolRepository: set isResolved=true, pIcNotes=notes, insert FindingUpdateEntity with isCloseAction=true
- [~] 5.2 Ensure `closeFinding` uses `FindingEntity.id` (not CheckpointEntity.id) for the lookup and update
- [~] 5.3 Add `addFindingUpdate(findingClientId: String, text: String, operatorName: String, photoPath: String?)` method to PatrolRepository: insert FindingUpdateEntity with isCloseAction=false
- [~] 5.4 Add guard in `closeFinding`: if finding.isResolved is already true, return early with error result
- [~] 5.5 Create close-finding dialog composable: text input (1–500 chars), confirm button, visible only for PIC/ADMIN roles
- [~] 5.6 Create add-update dialog composable: text input (1–1000 chars), optional photo button, no OPEN/CLOSED radio buttons
- [~] 5.7 Implement role-based UI visibility: show close button only for PIC/ADMIN, show add-update button for all roles including PETUGAS
- [~] 5.8 Wire close and update dialogs to PatrolViewModel methods that delegate to PatrolRepository
- [~] 5.9 Remove the old JSON-file-based `FindingUpdate` system from PatrolViewModel (saveUpdates/loadUpdates using finding_updates.json) and replace with Room-backed FindingUpdateDao

### Phase 6: Camera & Photo Documentation

- [~] 6.1 Create `CameraHelper.kt` composable in ui/screens/ that wraps `ActivityResultContracts.TakePicture()`, creates a temp file via FileProvider, and returns the absolute path on success
- [~] 6.2 Add photo path JSON serialization helpers: `fun parsePhotoPathsJson(json: String?): List<String>` and `fun toPhotoPathsJson(paths: List<String>): String` using Moshi or JSONArray
- [~] 6.3 Modify AMAN detail screen: add camera button that uses CameraHelper, on capture create thumbnail via ImageUtils, append path to checkpoint's photoPathsJson, update Room
- [~] 6.4 Modify finding detail screen: add documentation button that uses CameraHelper, on capture create FindingUpdateEntity with photoPath
- [~] 6.5 Implement photo carousel/grid composable that reads from `photoPathsJson` (parsed list) and displays images using Coil
- [~] 6.6 Add photo limit check: before launching camera, parse photoPathsJson and if count >= 10, disable button and show "Maksimum 10 foto tercapai" message
- [~] 6.7 Handle camera cancellation: if TakePicture returns false, delete the temp file and do not modify any entity

### Phase 7: Realtime GPS & Permission Enforcement

- [x] 7.1 Create `LocationProvider.kt` in data/utils/ wrapping FusedLocationProviderClient with PRIORITY_HIGH_ACCURACY, 5s interval, 50m accuracy filter, and 60s staleness check
- [x] 7.2 Add `locationProvider` instance to PatrolRepository (or provide via ViewModel), expose `currentLocation: StateFlow<Location?>`
- [~] 7.3 Add location permission request in MainActivity using `rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions())` before navigating to operational screens
- [~] 7.4 Add GPS guard in PatrolViewModel's `submitAman()`, `submitTemuan()`, `triggerSos()`, and `submitLaporBaru()`: if permission not granted or LocationProvider.getCurrentFix() is null, emit toast "GPS diperlukan untuk mengirim laporan" and return early
- [~] 7.5 Remove all `Math.random()` coordinate generation and hardcoded `-6.x/106.x` fallback values from PatrolViewModel and PatrolRepository submit methods
- [~] 7.6 Replace removed coordinates with `locationProvider.getCurrentFix()?.let { Pair(it.latitude, it.longitude) }` in all submit paths
- [~] 7.7 Add null-coordinate display logic in detail screens: when latitude or longitude is null, show "GPS tidak tersedia" text instead of coordinate values
- [~] 7.8 Handle permanently-denied permission state: detect `shouldShowRequestPermissionRationale == false` after denial, show persistent Indonesian message directing user to Settings

### Phase 8: Notification Allowlist

- [x] 8.1 Create `NotificationAllowlist.kt` object in data/utils/ with the set of allowed types: SHIFT_CHANGE, PENDING_CHECKPOINT, FINDING_REPORT, FINDING_UPDATE, NEW_USER_REGISTRATION, NEW_USER_ASSIGNMENT
- [x] 8.2 Modify `insertNotification()` in PatrolRepository to check `NotificationAllowlist.isAllowed(type)` before inserting; discard if not allowed
- [x] 8.3 Modify SOS alert handling: trigger system-tray alarm via NotificationHelper but do NOT call insertNotification for SOS events
- [x] 8.4 Ensure SOS alerts are routed to findings page (via SOS-to-Finding promotion from Phase 4) rather than notification tab
- [x] 8.5 Add notification tab size limit: after each insertion, if count > 200, delete oldest records exceeding the limit (add `trimNotifications()` method to NotificationDao and call it after insert)

### Phase 9: Supabase Schema & Sync Updates

- [~] 9.1 Create SQL migration script for Supabase: ALTER findings table to add clientId (TEXT NOT NULL, UNIQUE INDEX), remoteId, reporterName, photoPaths (JSONB)
- [~] 9.2 Create SQL for Supabase: ALTER checkpoints table to add photoPathsJson (JSONB)
- [~] 9.3 Create SQL for Supabase: CREATE TABLE finding_updates with all specified columns and constraints
- [~] 9.4 Create SQL for Supabase: RLS policies on findings and finding_updates granting vessel-scoped access and full access for ADMIN/PIC roles
- [~] 9.5 Update `mapFindingToSupabase()` in PatrolRepository to include clientId, remoteId, reporterName, and photoPaths fields
- [~] 9.6 Add `syncFindingUpdatesToServer()` method to PatrolRepository: query unsynced FindingUpdateEntity records, POST to Supabase finding_updates table, mark synced on success
- [~] 9.7 Integrate `syncFindingUpdatesToServer()` into `syncLocalDataToServer()` method
- [~] 9.8 Update `mapCheckpointToSupabase()` to include photoPathsJson field

### Phase 10: Testing & Verification

- [~] 10.1 Add `kotest-property` dependency to app/build.gradle.kts testImplementation
- [~] 10.2 Write property test: Tab filter correctness (Property 9) — generate random FindingEntity lists, verify OPEN/CLOSED filter returns correct subsets
- [~] 10.3 Write property test: Compound vessel + tab filter (Property 10) — generate findings with various vessels and resolved states, verify intersection filter
- [~] 10.4 Write property test: Exponential backoff calculation (Property 7) — for N failures, verify delay = min(10 * 2^(N-1), 300)
- [~] 10.5 Write property test: Notification allowlist filter (Property 21) — generate random notification types, verify only allowed types pass
- [~] 10.6 Write property test: Notification bounded growth (Property 22) — generate lists of 195-210 notifications, insert new one, verify count <= 200
- [~] 10.7 Write property test: Photo append to JSON list (Property 16) — generate JSON lists of 0-9 paths, append one, verify length = N+1
- [~] 10.8 Write property test: Photo limit enforcement (Property 17) — generate lists of 10+ paths, verify camera disabled
- [~] 10.9 Write property test: Location fix staleness (Property 20) — generate fixes with various ages, verify null returned when > 60s
- [~] 10.10 Write property test: Logout clears all state (Property 2) — generate random session states, invoke logout, verify all fields null
- [~] 10.11 Write unit test: Room Migration(8,9) preserves existing data on a test database
- [~] 10.12 Write unit test: Session restore with valid/invalid/orphaned SessionStore states
- [~] 10.13 Write unit test: Close finding workflow — verify isResolved, pIcNotes, and FindingUpdateEntity creation
- [~] 10.14 Write unit test: Double-close prevention — attempt close on already-resolved finding
- [~] 10.15 Run all tests and verify passing

## Task Dependency Graph

```json
{
  "waves": [
    {
      "name": "Wave 1: Database Schema & Migration",
      "tasks": ["1.1", "1.2", "1.3", "1.4", "1.5", "1.6"],
      "description": "Entity and DAO changes (can be done in parallel)"
    },
    {
      "name": "Wave 2: Migration & DB Registration",
      "tasks": ["1.7", "1.8", "1.9"],
      "dependencies": ["1.1", "1.2", "1.3", "1.4", "1.5", "1.6"],
      "description": "Migration object and AppDatabase update depend on all entity/DAO changes"
    },
    {
      "name": "Wave 3: Repository Foundation",
      "tasks": ["2.1", "2.2", "2.3", "3.1", "3.2", "3.3", "3.4", "7.1", "8.1"],
      "dependencies": ["1.7", "1.8"],
      "description": "Repository methods and independent components that depend on schema being ready"
    },
    {
      "name": "Wave 4: ViewModel & Core Logic",
      "tasks": ["2.4", "2.5", "2.6", "3.5", "3.6", "3.7", "3.8", "3.9", "4.1", "4.5", "4.6", "7.2", "8.2", "8.3", "8.5"],
      "dependencies": ["2.1", "2.2", "2.3", "3.1", "3.2", "3.3", "3.4", "7.1", "8.1"],
      "description": "ViewModel session logic, sync integration, findings data prep, GPS provider wiring, notification filtering"
    },
    {
      "name": "Wave 5: Findings UI & Filtering",
      "tasks": ["4.2", "4.3", "4.4", "4.7", "4.8", "4.9", "6.1", "6.2"],
      "dependencies": ["4.1", "4.5", "4.6"],
      "description": "Findings filtering StateFlows, SOS promotion, camera helper, photo JSON utils"
    },
    {
      "name": "Wave 6: Close/Update Workflow & Camera Integration",
      "tasks": ["5.1", "5.2", "5.3", "5.4", "5.5", "5.6", "5.7", "5.8", "5.9", "6.3", "6.4", "6.5", "6.6", "6.7", "8.4"],
      "dependencies": ["4.2", "4.3", "4.4", "4.7", "6.1", "6.2"],
      "description": "Finding close/update workflow, camera integration in detail screens, SOS routing"
    },
    {
      "name": "Wave 7: GPS Enforcement & Display",
      "tasks": ["7.3", "7.4", "7.5", "7.6", "7.7", "7.8"],
      "dependencies": ["7.2"],
      "description": "Permission enforcement, remove dummy coordinates, null GPS display"
    },
    {
      "name": "Wave 8: Supabase Schema & Sync",
      "tasks": ["9.1", "9.2", "9.3", "9.4", "9.5", "9.6", "9.7", "9.8"],
      "dependencies": ["3.5", "4.6", "5.1", "5.3", "6.2"],
      "description": "Remote schema updates and sync method integration"
    },
    {
      "name": "Wave 9: Testing",
      "tasks": ["10.1", "10.2", "10.3", "10.4", "10.5", "10.6", "10.7", "10.8", "10.9", "10.10", "10.11", "10.12", "10.13", "10.14", "10.15"],
      "dependencies": ["9.1", "9.2", "9.3", "9.4", "9.5", "9.6", "9.7", "9.8", "7.3", "7.4", "7.5", "7.6", "7.7", "7.8", "5.1", "5.9", "8.4"],
      "description": "Property-based tests, unit tests, and verification"
    }
  ]
}
```

## Notes

- All phases assume the existing project compiles successfully before changes begin.
- Phase 1 (Database Migration) MUST be completed first as all other phases depend on the new schema.
- The exponential backoff in Phase 3 reuses the existing `syncRetryDelayMs` pattern already in PatrolRepository.
- Photo paths use absolute file paths to app-internal storage; no external storage or MediaStore is needed.
- The `clientId` UUID strategy ensures idempotent upsert to Supabase even after multiple retries.
- Supabase SQL scripts (Phase 9) should be applied to the remote database before testing sync features.
- The kotest-property library is chosen because it integrates well with JUnit4 (already in use) and supports Kotlin coroutines.
