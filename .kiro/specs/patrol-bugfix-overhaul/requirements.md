# Requirements Document

## Introduction

This document specifies the requirements for a comprehensive overhaul of the SmartPatrol Android application. The overhaul addresses critical bugs and missing functionality across seven areas: login persistence, vessel assignment synchronization, findings/SOS visibility, open/closed tab filtering, notification allowlist, camera documentation, and realtime GPS. All operational data follows an offline-first pattern: write to Room first, mark dirty, then auto-sync to Supabase when connectivity is available.

## Glossary

- **App**: The SmartPatrol Android application built with Kotlin, Jetpack Compose, Room, SQLCipher, and Supabase
- **Room**: The local SQLite database layer (encrypted via SQLCipher) used for offline-first persistence
- **Supabase**: The remote PostgreSQL backend providing authentication, storage, and row-level security
- **SessionStore**: Encrypted SharedPreferences singleton that persists Supabase JWT tokens and user email across app restarts
- **PatrolViewModel**: The main ViewModel coordinating UI state, user actions, and repository calls
- **PatrolRepository**: The data layer managing Room DAOs, Supabase sync, and connectivity monitoring
- **FindingEntity**: A Room entity representing a patrol finding (temuan) with source, resolution status, and sync state
- **FindingUpdateEntity**: A new Room entity representing incremental updates or close actions on a finding
- **SosAlertEntity**: A Room entity representing an emergency SOS alert with sender, GPS, and resolution state
- **CheckpointEntity**: A Room entity representing a patrol checkpoint with status, photo, and GPS data
- **UserEntity**: A Room entity representing an authenticated user with role, vessel assignment, and approval state
- **LocationProvider**: A new component wrapping FusedLocationProviderClient for realtime GPS acquisition
- **PIC**: Person In Charge — a supervisory role that can close findings and manage vessel operations
- **ADMIN**: Administrator role with full system access including user approval and role assignment
- **PETUGAS**: Field patrol officer role assigned to a specific vessel
- **Dirty Flag**: A boolean marker indicating local data has been modified but not yet synchronized to Supabase
- **NTP**: Network Time Protocol used via TimeSyncManager for tamper-resistant timestamps
- **AMAN**: Checkpoint status indicating the location has been verified as safe
- **TEMUAN**: Checkpoint status indicating a finding/incident was discovered at the location
- **Allowlist**: A defined set of notification types permitted to appear in the notification tab

## Requirements

### Requirement 1: Login Session Persistence

**User Story:** As a patrol officer, I want my login session to persist across app restarts, so that I do not have to re-authenticate every time the app is killed or the device reboots.

#### Acceptance Criteria

1. WHEN the App starts and SessionStore contains a valid session (non-null access token, refresh token, and stored user email), THE PatrolViewModel SHALL restore the session within 3 seconds by loading the corresponding UserEntity from Room, setting `currentUser`, setting `activeVesselName` to the user's assigned vessel, starting inbox polling, and navigating to the patrol screen
2. WHEN the App starts and SessionStore contains no valid session data (access token, refresh token, or stored email is null), THE App SHALL display the login screen
3. WHEN the user explicitly triggers the logout action, THE App SHALL clear the access token, refresh token, stored user email, and all other fields from SessionStore, stop inbox polling, set `currentUser` to null, and navigate to the login screen
4. THE App SHALL only clear the persisted session on explicit user logout action, not on app process termination or device reboot
5. IF SessionStore contains a stored email but the corresponding UserEntity does not exist in Room, THEN THE App SHALL clear all SessionStore fields and display the login screen within 3 seconds of app start
6. IF SessionStore contains a session with an expired access token (current time exceeds stored `expires_at`), THEN THE App SHALL attempt a token refresh using the stored refresh token before restoring the session; if the refresh fails, THE App SHALL clear SessionStore and display the login screen

### Requirement 2: Vessel Assignment Offline-First Sync

**User Story:** As an administrator, I want vessel assignments and user role changes to persist locally and sync to Supabase with retry logic, so that admin actions are never lost due to network failures.

#### Acceptance Criteria

1. WHEN an ADMIN calls `assignUserToVessel`, `unassignUserFromVessel`, `approveUser`, or updates a user role, THE PatrolRepository SHALL write the change to Room first, set `adminStateDirty = true` and record `adminStateUpdatedAt` with the current NTP-synced timestamp, then attempt Supabase sync immediately if online
2. WHILE a UserEntity has `adminStateDirty = true`, THE PatrolRepository SHALL not overwrite the local `vesselName`, `dutyStatus`, `role`, or `isApproved` fields with cloud data during login or sync operations
3. WHEN `syncLocalDataToServer()` executes, THE PatrolRepository SHALL send all UserEntity records where `adminStateDirty = true` to Supabase, and for each record that succeeds individually, set `adminStateDirty = false` while retaining the dirty flag on records that failed
4. WHEN Supabase acknowledges a successful admin state update, THE PatrolRepository SHALL set `adminStateDirty = false` for the corresponding UserEntity
5. IF Supabase sync fails for an admin state update, THEN THE PatrolRepository SHALL schedule a retry with exponential backoff starting at 10 seconds, doubling on each failure up to a maximum delay of 300 seconds, and retain the dirty flag until successful acknowledgment
6. IF the device regains network connectivity while dirty admin state records exist, THEN THE PatrolRepository SHALL trigger `syncLocalDataToServer()` within 10 seconds of connectivity restoration

### Requirement 3: Room Database Migration

**User Story:** As a developer, I want the Room database to migrate safely from version 8 to version 9, so that existing user data is preserved while new columns and tables are added.

#### Acceptance Criteria

1. THE AppDatabase SHALL increment the database version from 8 to 9 with an explicit Migration(8, 9) object registered via `addMigrations()` in the database builder
2. WHEN the migration executes, THE AppDatabase SHALL add columns `adminStateDirty` (INTEGER NOT NULL DEFAULT 0) and `adminStateUpdatedAt` (INTEGER NOT NULL DEFAULT 0) to the `users` table using ALTER TABLE statements
3. WHEN the migration executes, THE AppDatabase SHALL add columns `clientId` (TEXT DEFAULT NULL), `remoteId` (TEXT DEFAULT NULL), `reporterName` (TEXT DEFAULT NULL), and `photoPathsJson` (TEXT DEFAULT NULL) to the `findings` table using ALTER TABLE statements
4. WHEN the migration executes, THE AppDatabase SHALL add column `photoPathsJson` (TEXT DEFAULT NULL) to the `checkpoints` table using an ALTER TABLE statement
5. WHEN the migration executes, THE AppDatabase SHALL create the `finding_updates` table with columns: `id` (INTEGER PRIMARY KEY AUTOINCREMENT), `clientId` (TEXT NOT NULL), `findingClientId` (TEXT NOT NULL), `text` (TEXT NOT NULL), `photoPath` (TEXT DEFAULT NULL), `operatorName` (TEXT NOT NULL), `timestamp` (INTEGER NOT NULL), `isCloseAction` (INTEGER NOT NULL DEFAULT 0), `isSynced` (INTEGER NOT NULL DEFAULT 0)
6. WHEN the migration executes on an existing version-8 database, THE AppDatabase SHALL preserve all existing rows and column values in the `users`, `checkpoints`, `findings`, `sos_alerts`, `notifications`, `vessels`, `vessel_documents`, `history_shifts`, and `shift_state` tables, with new columns populated by their specified DEFAULT values
7. IF the migration fails due to a SQL execution error, THEN THE AppDatabase SHALL not open the database and SHALL propagate the exception to the caller without corrupting or deleting the existing database file

### Requirement 4: Findings Visibility and Filtering

**User Story:** As a patrol officer or PIC, I want to see real findings data filtered by open/closed status and vessel, so that I can track active incidents and review resolved ones.

#### Acceptance Criteria

1. THE App SHALL display only real FindingEntity records from Room in the findings list, with no mock or hardcoded data
2. WHEN the findings screen is opened, THE App SHALL display the OPEN tab as the default selected tab, showing findings where `isResolved = false` with a count badge showing the number of open findings
3. WHEN the CLOSED tab is selected, THE App SHALL display only findings where `isResolved = true`, with a count badge showing the number of closed findings
4. WHEN the user selects a vessel from the vessel filter, THE App SHALL display only findings whose `FindingEntity.vesselName` matches the selected vessel, applied in combination with the active open/closed tab filter
5. THE App SHALL store and display `reporterName` for each finding created via patrol checkpoint, lapor baru, or SOS promotion, populated from the current user's `fullName` at creation time
6. WHEN a local SOS alert is triggered or a remote SOS is polled from Supabase, THE App SHALL create or upsert both a SosAlertEntity and a FindingEntity with `source = "SOS"`, using the SosAlertEntity `id` field as the conflict-resolution key for upsert
7. WHEN a user taps an SOS item in the findings page or vessel SOS list, THE App SHALL open a detail view showing sender name, vessel name, NTP-synchronized datetime, and GPS coordinates (latitude and longitude)
8. IF the active tab filter and vessel filter combination yields zero findings, THEN THE App SHALL display an empty-state message indicating no findings match the current filters

### Requirement 5: Finding Close and Update Workflow

**User Story:** As a PIC or ADMIN, I want to close findings and add updates with documentation, so that incident resolution is tracked with an audit trail.

#### Acceptance Criteria

1. WHEN a PIC or ADMIN confirms the close action on an open finding, THE App SHALL set `FindingEntity.isResolved = true`, save the user-entered text (1–500 characters) to `FindingEntity.pIcNotes`, insert a FindingUpdateEntity with `isCloseAction = true` and the operator name, and move the finding to the CLOSED tab within 2 seconds
2. THE App SHALL use `FindingEntity.id` as the identifier for close operations, matching it against the finding record in the data store, not `CheckpointEntity.id`
3. THE App SHALL not include OPEN/CLOSED radio buttons in the add-update dialog; close status SHALL only be set via the dedicated PIC/ADMIN close button displayed in the update tab
4. WHEN a user adds an update to a finding, THE App SHALL save a FindingUpdateEntity containing the update text (1–1000 characters), the current user's fullName as operator name, the current timestamp in epoch milliseconds, and the current status string
5. WHEN a user attaches a photo to a finding update, THE App SHALL launch the device native camera, save the captured image file to the app's persistent internal storage directory, and store the absolute file path in the FindingUpdateEntity's photoPath field
6. WHILE a user has the role "PETUGAS", THE App SHALL display the add-update button allowing text updates and documentation on findings but SHALL hide the close button entirely
7. IF a PIC or ADMIN attempts to close a finding that is already resolved (isResolved = true), THEN THE App SHALL not perform the close operation and SHALL display a message indicating the finding is already closed
8. IF the close operation fails due to a data persistence error, THEN THE App SHALL retain the user-entered pIcNotes text in the dialog and display an error message indicating the close was unsuccessful

### Requirement 6: Camera and Photo Documentation

**User Story:** As a patrol officer, I want to capture and attach photos to AMAN checkpoints and finding details, so that visual evidence is persistently stored and viewable.

#### Acceptance Criteria

1. THE App SHALL provide a reusable camera helper composable that invokes the native `TakePicture()` ActivityResult contract for use in detail screens
2. WHEN the camera button is pressed in AMAN checkpoint detail, THE App SHALL open the native camera, save the original file to the app's persistent internal storage, create a thumbnail (300px max dimension, 70% JPEG quality), and append the file path to `CheckpointEntity.photoPathsJson` (a JSON-serialized list of file paths stored as a String field)
3. WHEN the documentation button is pressed in finding detail, THE App SHALL open the native camera, save the photo persistently to internal storage, and create a FindingUpdateEntity recording the photo path as a documentation update
4. THE App SHALL display photos in an image carousel or grid that reads from `CheckpointEntity.photoPathsJson` and associated FindingUpdateEntity photo paths stored in Room, not from temporary local state
5. IF the camera capture is cancelled by the user, THEN THE App SHALL not modify any entity or create any update record
6. THE App SHALL limit the total number of photos per checkpoint to 10; if the limit is reached, the camera button SHALL be disabled with a message indicating the maximum has been reached

### Requirement 7: Realtime GPS with Permission Enforcement

**User Story:** As a patrol officer, I want the app to use real GPS coordinates from my device, so that all reports contain accurate location data and dummy coordinates are eliminated.

#### Acceptance Criteria

1. THE App SHALL provide a LocationProvider component based on `FusedLocationProviderClient` with `Priority.PRIORITY_HIGH_ACCURACY`, requesting location updates at an interval of no more than 5 seconds and discarding any fix with horizontal accuracy worse than 50 meters
2. WHEN MainActivity starts, THE App SHALL request runtime location permission (ACCESS_FINE_LOCATION) from the user before navigating to any operational screen
3. IF a user attempts to submit an AMAN report, TEMUAN report, or SOS alert and location permission has not been granted or no GPS fix is available, THEN THE App SHALL prevent the submission and display an on-screen Indonesian-language message indicating that GPS access is required for submission
4. THE App SHALL not contain any `Math.random()` calls or fallback coordinates (such as `-6.x/106.x`) in submit or repository code paths for new submissions
5. WHEN displaying detail for historical data where latitude or longitude is null, THE App SHALL show the text "GPS tidak tersedia" in place of coordinate values
6. THE LocationProvider SHALL request location updates and provide the most recent fix no older than 60 seconds to callers, returning null when no fix within that threshold is available
7. IF the user has permanently denied location permission (system no longer shows the permission dialog), THEN THE App SHALL display a persistent Indonesian-language message directing the user to enable location permission in device Settings before submission is allowed

### Requirement 8: Notification Allowlist

**User Story:** As a patrol officer, I want to see only relevant notifications in the notification tab, so that important alerts are not buried under noise from routine system events.

#### Acceptance Criteria

1. THE App SHALL define a notification allowlist containing exactly these types: shift change, pending checkpoint, finding report, finding update, new user registration, new user assignment
2. WHEN an event of type AMAN status confirmation, sync success, profile update, delete log, role change, or vessel SOS toggle is generated, THE App SHALL discard the event without inserting a record into the notification tab and without displaying any in-app indicator for that event
3. WHEN an SOS alert is received, THE App SHALL trigger the system-tray alarm and haptic feedback via NotificationHelper but SHALL NOT insert a record into the in-app notification tab
4. WHEN an SOS alert is received, THE App SHALL route the alert to the findings page as an emergency report with source = "SOS" rather than to the notification tab
5. WHEN a notification type not present in the allowlist is generated internally, THE App SHALL skip the notification tab insertion for that event, treating the allowlist as a default-deny filter where only explicitly listed types are persisted
6. IF the notification tab contains more than 200 stored records, THEN THE App SHALL remove the oldest records exceeding that limit upon the next insertion to prevent unbounded growth

### Requirement 9: Supabase Schema Updates

**User Story:** As a developer, I want the Supabase remote schema to support the new fields and tables, so that offline-first data syncs correctly with proper access control.

#### Acceptance Criteria

1. THE Supabase schema SHALL add a `clientId` column of type TEXT (NOT NULL) with a unique index to the `findings` table, used as the conflict target for idempotent upsert during sync
2. THE Supabase schema SHALL add columns `remoteId` (TEXT, nullable), `reporterName` (TEXT, nullable), and `photoPaths` (JSONB, nullable, default empty array) to the `findings` table
3. THE Supabase schema SHALL create a `finding_updates` table with columns: `id` (BIGSERIAL PRIMARY KEY), `clientId` (TEXT NOT NULL, UNIQUE), `findingClientId` (TEXT NOT NULL referencing `findings.clientId`), `text` (TEXT NOT NULL), `photoPath` (TEXT, nullable), `operatorName` (TEXT NOT NULL), `timestamp` (BIGINT NOT NULL), `isCloseAction` (BOOLEAN DEFAULT false), `isSynced` (BOOLEAN DEFAULT false), and `vesselName` (TEXT NOT NULL) for RLS filtering
4. THE Supabase schema SHALL define Row Level Security policies on `findings` and `finding_updates` that grant SELECT and INSERT/UPDATE access to authenticated users whose `vesselName` in the `users` table matches the row's `vesselName`, and grant full SELECT/INSERT/UPDATE access to users with role ADMIN or PIC regardless of vessel assignment
5. THE Supabase schema SHALL add a `photoPathsJson` (JSONB, nullable, default empty array) column to the `checkpoints` table for storing multiple photo references per checkpoint
6. IF an unauthenticated request attempts to access `findings` or `finding_updates`, THEN THE Supabase RLS policies SHALL deny the request with no rows returned for SELECT and a permission error for INSERT/UPDATE
