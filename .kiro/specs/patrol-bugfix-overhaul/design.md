# Design Document: Patrol Bugfix Overhaul

## Overview

This design addresses a comprehensive overhaul of the SmartPatrol Android application, fixing critical bugs and adding missing functionality across seven areas: login persistence, vessel assignment sync, findings/SOS visibility, open/closed tab filtering, notification allowlist, camera documentation, and realtime GPS.

The architecture follows the existing MVVM pattern with offline-first data flow: UI → ViewModel → Repository → Room (local) → Supabase (remote). All changes maintain backward compatibility with the existing database (via explicit migration) and preserve the single-Activity Compose navigation model.

### Key Design Decisions

1. **Room Migration over Destructive Rebuild**: Explicit Migration(8,9) preserves user data on upgrade.
2. **FindingUpdateEntity as a separate table**: Provides audit trail without bloating FindingEntity.
3. **clientId (UUID) for idempotent sync**: Prevents duplicate findings on retry after network failure.
4. **LocationProvider as a standalone component**: Decouples GPS logic from ViewModel, enabling testability and reuse.
5. **Notification allowlist as a constant set**: Simple default-deny filter evaluated at insertion time.
6. **photoPathsJson as serialized JSON string**: Room doesn't support List<String> natively; JSON serialization in a TEXT column is the standard pattern with Moshi TypeConverters.

## Architecture

```mermaid
graph TD
    subgraph UI Layer
        A[MainActivity] --> B[Compose Screens]
        B --> C[PatrolViewModel]
        A --> LP[LocationProvider]
        B --> CH[CameraHelper Composable]
    end

    subgraph Data Layer
        C --> D[PatrolRepository]
        D --> E[Room DAOs]
        D --> F[SupabaseClient]
        D --> G[SessionStore]
        D --> H[TimeSyncManager]
        E --> I[(SQLCipher DB v9)]
    end

    subgraph Background
        J[ShiftRolloverWorker]
        K[PendingCheckpointWorker]
        L[AdminSyncWorker]
        J --> D
        K --> D
        L --> D
    end

    subgraph Remote
        F --> M[(Supabase PostgreSQL)]
    end
```

### Data Flow: Offline-First Write

```mermaid
sequenceDiagram
    participant UI
    participant VM as PatrolViewModel
    participant Repo as PatrolRepository
    participant Room
    participant Supabase

    UI->>VM: User action (e.g., close finding)
    VM->>Repo: closeFinding(findingId, notes)
    Repo->>Room: Update FindingEntity (isResolved=true, dirty=true)
    Repo->>Room: Insert FindingUpdateEntity (isCloseAction=true)
    Room-->>Repo: Success
    Repo-->>VM: Result.Success
    VM-->>UI: Update UI state

    alt Online
        Repo->>Supabase: PATCH findings, POST finding_updates
        Supabase-->>Repo: 200 OK
        Repo->>Room: Clear dirty flags
    else Offline
        Note over Repo: Retry on connectivity restore
    end
```

## Components and Interfaces

### 1. SessionStore (Modified)

No structural changes needed. The existing `SessionStore` already persists access_token, refresh_token, expires_at, user_id, and user_email via EncryptedSharedPreferences. The fix is in **PatrolViewModel.init** which must read from SessionStore on startup.

### 2. PatrolViewModel (Modified)

```kotlin
// New init block behavior:
class PatrolViewModel(application: Application) : AndroidViewModel(application) {
    init {
        viewModelScope.launch {
            restoreSessionOrShowLogin()
        }
    }

    private suspend fun restoreSessionOrShowLogin() {
        val sessionStore = SessionStore.getInstance(getApplication())
        if (!sessionStore.hasSession()) {
            setScreen("login")
            return
        }
        val email = sessionStore.userEmail ?: run {
            sessionStore.clear()
            setScreen("login")
            return
        }
        // Attempt token refresh if expired
        if (sessionStore.isExpiringSoon(thresholdMs = 0L)) {
            val refreshed = repository.refreshToken()
            if (!refreshed) {
                sessionStore.clear()
                setScreen("login")
                return
            }
        }
        val user = repository.getUserByEmail(email)
        if (user == null) {
            sessionStore.clear()
            setScreen("login")
            return
        }
        repository.setCurrentUser(user)
        activeVesselName.value = user.vesselName ?: "MT SINDANG"
        repository.startInboxPolling()
        setScreen("patrol")
    }

    fun logout() {
        val sessionStore = SessionStore.getInstance(getApplication())
        sessionStore.clear()
        repository.stopInboxPolling()
        repository.clearCurrentUser()
        setScreen("login")
    }
}
```

### 3. PatrolRepository (Modified)

New methods and modifications:

```kotlin
// Admin state dirty flag support
suspend fun assignUserToVessel(email: String, vessel: String) {
    val user = userDao.getUserByEmail(email) ?: return
    val updated = user.copy(
        vesselName = vessel,
        adminStateDirty = true,
        adminStateUpdatedAt = TimeSyncManager.getCurrentTimeMillis()
    )
    userDao.updateUser(updated)
    if (isOnline.value) syncAdminState(updated)
}

// Sync with per-record success/failure
suspend fun syncAdminStatesToServer() {
    val dirtyUsers = userDao.getDirtyAdminUsers()
    for (user in dirtyUsers) {
        try {
            supabase.update("users", mapUserAdminStateToSupabase(user), mapOf("email" to "eq.${user.email}"))
            userDao.updateUser(user.copy(adminStateDirty = false))
        } catch (e: Exception) {
            // Retain dirty flag, schedule retry
        }
    }
}

// Protect dirty records during sync
suspend fun syncUsersFromServer() {
    val remoteUsers = supabase.query("users")
    for (remoteUser in remoteUsers) {
        val local = userDao.getUserByEmail(remoteUser.email)
        if (local != null && local.adminStateDirty) {
            // Skip overwriting admin-managed fields
            continue
        }
        userDao.insertUser(remoteUser) // REPLACE strategy
    }
}
```

### 4. LocationProvider (New Component)

```kotlin
class LocationProvider(private val context: Context) {
    private val fusedClient = LocationServices.getFusedLocationProviderClient(context)
    private val _lastLocation = MutableStateFlow<Location?>(null)
    val lastLocation: StateFlow<Location?> = _lastLocation

    private val locationRequest = LocationRequest.Builder(
        Priority.PRIORITY_HIGH_ACCURACY, 5000L // 5 second interval
    ).setMinUpdateIntervalMillis(2000L).build()

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            if (loc.accuracy <= 50f) { // Discard fixes worse than 50m
                _lastLocation.value = loc
            }
        }
    }

    fun startUpdates() { /* Request location updates */ }
    fun stopUpdates() { /* Remove callback */ }

    fun getCurrentFix(): Location? {
        val loc = _lastLocation.value ?: return null
        val ageMs = System.currentTimeMillis() - loc.time
        return if (ageMs <= 60_000L) loc else null
    }
}
```

### 5. FindingUpdateEntity (New Entity)

```kotlin
@Entity(
    tableName = "finding_updates",
    indices = [Index(value = ["findingClientId"])]
)
data class FindingUpdateEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val clientId: String, // UUID for idempotent sync
    val findingClientId: String, // References FindingEntity.clientId
    val text: String,
    val photoPath: String? = null,
    val operatorName: String,
    val timestamp: Long,
    val isCloseAction: Boolean = false,
    val isSynced: Boolean = false
)
```

### 6. FindingUpdateDao (New DAO)

```kotlin
@Dao
interface FindingUpdateDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(update: FindingUpdateEntity): Long

    @Query("SELECT * FROM finding_updates WHERE findingClientId = :findingClientId ORDER BY timestamp DESC")
    fun getUpdatesForFinding(findingClientId: String): Flow<List<FindingUpdateEntity>>

    @Query("SELECT * FROM finding_updates WHERE isSynced = 0 LIMIT :limit")
    suspend fun getUnsynced(limit: Int = 100): List<FindingUpdateEntity>

    @Query("UPDATE finding_updates SET isSynced = 1 WHERE id = :id")
    suspend fun markSynced(id: Int)
}
```

### 7. NotificationAllowlist (New Object)

```kotlin
object NotificationAllowlist {
    private val ALLOWED_TYPES = setOf(
        "SHIFT_CHANGE",
        "PENDING_CHECKPOINT",
        "FINDING_REPORT",
        "FINDING_UPDATE",
        "NEW_USER_REGISTRATION",
        "NEW_USER_ASSIGNMENT"
    )

    fun isAllowed(type: String): Boolean = type in ALLOWED_TYPES
}
```

### 8. CameraHelper Composable (New)

```kotlin
@Composable
fun rememberCameraLauncher(
    onPhotoCaptured: (String) -> Unit
): ManagedActivityResultLauncher<Uri, Boolean> {
    val context = LocalContext.current
    var photoUri by remember { mutableStateOf<Uri?>(null) }

    return rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success && photoUri != null) {
            onPhotoCaptured(photoUri!!.path!!)
        }
    }
}
```

### 9. Database Migration (New)

```kotlin
private val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // Users table: admin state tracking
        db.execSQL("ALTER TABLE users ADD COLUMN adminStateDirty INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE users ADD COLUMN adminStateUpdatedAt INTEGER NOT NULL DEFAULT 0")

        // Findings table: sync identity and multi-photo
        db.execSQL("ALTER TABLE findings ADD COLUMN clientId TEXT DEFAULT NULL")
        db.execSQL("ALTER TABLE findings ADD COLUMN remoteId TEXT DEFAULT NULL")
        db.execSQL("ALTER TABLE findings ADD COLUMN reporterName TEXT DEFAULT NULL")
        db.execSQL("ALTER TABLE findings ADD COLUMN photoPathsJson TEXT DEFAULT NULL")

        // Checkpoints table: multi-photo
        db.execSQL("ALTER TABLE checkpoints ADD COLUMN photoPathsJson TEXT DEFAULT NULL")

        // Finding updates table
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS finding_updates (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                clientId TEXT NOT NULL,
                findingClientId TEXT NOT NULL,
                text TEXT NOT NULL,
                photoPath TEXT DEFAULT NULL,
                operatorName TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                isCloseAction INTEGER NOT NULL DEFAULT 0,
                isSynced INTEGER NOT NULL DEFAULT 0
            )
        """)
    }
}
```

## Data Models

### Modified Entities

**UserEntity** — add fields:
| Field | Type | Default | Purpose |
|-------|------|---------|---------|
| adminStateDirty | Boolean | false | Marks locally-modified admin state pending sync |
| adminStateUpdatedAt | Long | 0 | NTP timestamp of last admin state change |

**FindingEntity** — add fields:
| Field | Type | Default | Purpose |
|-------|------|---------|---------|
| clientId | String? | null (generated UUID on creation) | Idempotent sync key |
| remoteId | String? | null | Supabase row ID after first sync |
| reporterName | String? | null | Display name of the user who created the finding |
| photoPathsJson | String? | null | JSON array of photo file paths |

**CheckpointEntity** — add field:
| Field | Type | Default | Purpose |
|-------|------|---------|---------|
| photoPathsJson | String? | null | JSON array of photo file paths for AMAN reports |

### New Entity

**FindingUpdateEntity**:
| Field | Type | Purpose |
|-------|------|---------|
| id | Int (PK, autoGenerate) | Local primary key |
| clientId | String | UUID for idempotent sync |
| findingClientId | String | FK to FindingEntity.clientId |
| text | String | Update or close note text |
| photoPath | String? | Optional photo documentation |
| operatorName | String | User who created the update |
| timestamp | Long | NTP-synced epoch millis |
| isCloseAction | Boolean | True if this update closes the finding |
| isSynced | Boolean | Sync state flag |

### Supabase Schema Additions

```sql
-- findings table modifications
ALTER TABLE findings ADD COLUMN "clientId" TEXT NOT NULL DEFAULT '';
CREATE UNIQUE INDEX idx_findings_clientId ON findings("clientId");
ALTER TABLE findings ADD COLUMN "remoteId" TEXT;
ALTER TABLE findings ADD COLUMN "reporterName" TEXT;
ALTER TABLE findings ADD COLUMN "photoPaths" JSONB DEFAULT '[]';

-- checkpoints table modification
ALTER TABLE checkpoints ADD COLUMN "photoPathsJson" JSONB DEFAULT '[]';

-- finding_updates table
CREATE TABLE finding_updates (
    id BIGSERIAL PRIMARY KEY,
    "clientId" TEXT NOT NULL UNIQUE,
    "findingClientId" TEXT NOT NULL REFERENCES findings("clientId"),
    text TEXT NOT NULL,
    "photoPath" TEXT,
    "operatorName" TEXT NOT NULL,
    timestamp BIGINT NOT NULL,
    "isCloseAction" BOOLEAN DEFAULT false,
    "isSynced" BOOLEAN DEFAULT false,
    "vesselName" TEXT NOT NULL
);

-- RLS policies
ALTER TABLE findings ENABLE ROW LEVEL SECURITY;
ALTER TABLE finding_updates ENABLE ROW LEVEL SECURITY;

CREATE POLICY findings_vessel_access ON findings
    FOR ALL USING (
        auth.uid() IS NOT NULL AND (
            EXISTS (SELECT 1 FROM users WHERE users.email = auth.email() AND (users.role IN ('ADMIN','PIC') OR users."vesselName" = findings."vesselName"))
        )
    );

CREATE POLICY finding_updates_vessel_access ON finding_updates
    FOR ALL USING (
        auth.uid() IS NOT NULL AND (
            EXISTS (SELECT 1 FROM users WHERE users.email = auth.email() AND (users.role IN ('ADMIN','PIC') OR users."vesselName" = finding_updates."vesselName"))
        )
    );
```

## Correctness Properties

*A property is a characteristic or behavior that should hold true across all valid executions of a system — essentially, a formal statement about what the system should do. Properties serve as the bridge between human-readable specifications and machine-verifiable correctness guarantees.*

### Property 1: Session Restore Correctness

*For any* valid SessionStore state (non-null access token, refresh token, and stored email) where the corresponding UserEntity exists in Room, restoring the session SHALL result in `currentUser` being set to that UserEntity, `activeVesselName` matching the user's vesselName, and navigation target being "patrol".

**Validates: Requirements 1.1**

### Property 2: Logout Clears All Session State

*For any* active session state, invoking logout SHALL result in SessionStore having null accessToken, null refreshToken, null userEmail, currentUser being null, inbox polling stopped, and navigation target being "login".

**Validates: Requirements 1.3**

### Property 3: Expired Token Triggers Refresh or Logout

*For any* session where the access token has expired (current time >= expires_at), the app SHALL attempt a token refresh; if the refresh succeeds, the session is restored with updated tokens; if the refresh fails, SessionStore is cleared and navigation goes to "login".

**Validates: Requirements 1.6**

### Property 4: Admin Actions Write Local-First with Dirty Flag

*For any* admin action (assignUserToVessel, unassignUserFromVessel, approveUser, setUserRole) on any UserEntity, the Room record SHALL be updated with `adminStateDirty = true` and `adminStateUpdatedAt` set to a non-zero NTP timestamp before any network call is attempted.

**Validates: Requirements 2.1**

### Property 5: Dirty Records Protected from Cloud Overwrite

*For any* UserEntity where `adminStateDirty = true`, a sync operation that receives different values for vesselName, dutyStatus, role, or isApproved from the cloud SHALL NOT overwrite the local values of those fields.

**Validates: Requirements 2.2**

### Property 6: Per-Record Sync Success Clears Only Successful Records

*For any* set of UserEntity records with `adminStateDirty = true`, after sync execution where a subset succeeds and the rest fail, only the successfully synced records SHALL have `adminStateDirty = false`; failed records SHALL retain `adminStateDirty = true`.

**Validates: Requirements 2.3**

### Property 7: Exponential Backoff Retry Delay

*For any* sequence of N consecutive sync failures (N >= 1), the retry delay SHALL equal min(10 × 2^(N-1), 300) seconds.

**Validates: Requirements 2.5**

### Property 8: Migration Preserves Existing Data

*For any* valid version-8 database containing rows in users, checkpoints, findings, sos_alerts, notifications, vessels, vessel_documents, history_shifts, and shift_state tables, after executing Migration(8,9), all existing rows SHALL be preserved with identical column values, and new columns SHALL contain their specified DEFAULT values.

**Validates: Requirements 3.6**

### Property 9: Tab Filter Returns Correct Subset

*For any* list of FindingEntity records, filtering by OPEN tab SHALL return exactly those where `isResolved = false`, and filtering by CLOSED tab SHALL return exactly those where `isResolved = true`, with count badges matching the respective subset sizes.

**Validates: Requirements 4.2, 4.3**

### Property 10: Compound Vessel and Tab Filter

*For any* list of FindingEntity records, any selected vessel name V, and any active tab T (OPEN or CLOSED), the filtered result SHALL contain exactly those findings where `vesselName == V` AND `isResolved` matches the tab selection.

**Validates: Requirements 4.4**

### Property 11: Reporter Name Populated from Current User

*For any* finding created via patrol checkpoint, lapor baru, or SOS promotion, the `reporterName` field SHALL equal the `fullName` of the currently logged-in user at creation time.

**Validates: Requirements 4.5**

### Property 12: SOS Promotes to Finding

*For any* SOS alert (local trigger or remote poll), the system SHALL create both a SosAlertEntity and a FindingEntity with `source = "SOS"`, where the FindingEntity contains the SOS sender name, vessel, timestamp, and GPS coordinates.

**Validates: Requirements 4.6**

### Property 13: Close Finding Workflow

*For any* open FindingEntity (isResolved = false) and any valid close text (1–500 characters), invoking the close action SHALL set `isResolved = true`, store the text in `pIcNotes`, and insert a FindingUpdateEntity with `isCloseAction = true`, the operator's fullName, and the current timestamp.

**Validates: Requirements 5.1**

### Property 14: Finding Update Creation

*For any* valid update text (1–1000 characters) and any authenticated user, adding an update to a finding SHALL create a FindingUpdateEntity with the text, the user's fullName as operatorName, the current NTP timestamp, and `isCloseAction = false`.

**Validates: Requirements 5.4**

### Property 15: Role-Based Close Button Visibility

*For any* user with role "PETUGAS", the close button SHALL be hidden; for any user with role "PIC" or "ADMIN", the close button SHALL be visible.

**Validates: Requirements 5.6**

### Property 16: Photo Append to JSON List

*For any* CheckpointEntity with an existing `photoPathsJson` containing N paths (0 <= N < 10), capturing a new photo SHALL result in `photoPathsJson` containing N+1 paths, with the new path appended at the end.

**Validates: Requirements 6.2**

### Property 17: Photo Limit Enforcement

*For any* CheckpointEntity where `photoPathsJson` contains 10 or more paths, the camera button SHALL be disabled and no additional photos can be appended.

**Validates: Requirements 6.6**

### Property 18: GPS Submission Guard

*For any* AMAN report, TEMUAN report, or SOS alert submission attempt where location permission is not granted OR no GPS fix is available, the submission SHALL be prevented and an Indonesian-language error message SHALL be displayed.

**Validates: Requirements 7.3**

### Property 19: Null GPS Display Fallback

*For any* historical entity (checkpoint, finding, or SOS) where latitude or longitude is null, the display SHALL show "GPS tidak tersedia" in place of coordinate values.

**Validates: Requirements 7.5**

### Property 20: Location Fix Staleness Check

*For any* location fix with age A milliseconds, the LocationProvider SHALL return the fix if A <= 60,000ms, and return null if A > 60,000ms.

**Validates: Requirements 7.6**

### Property 21: Notification Allowlist Filter

*For any* notification event with type T, the system SHALL insert a NotificationEntity into the notification tab if and only if T is in the set {SHIFT_CHANGE, PENDING_CHECKPOINT, FINDING_REPORT, FINDING_UPDATE, NEW_USER_REGISTRATION, NEW_USER_ASSIGNMENT}; all other types SHALL be discarded without insertion.

**Validates: Requirements 8.2, 8.5**

### Property 22: Notification Tab Bounded Growth

*For any* state where the notification tab contains N records (N >= 200), inserting a new notification SHALL result in the total count being at most 200, with the oldest records removed first.

**Validates: Requirements 8.6**

## Error Handling

| Scenario | Handling Strategy |
|----------|-------------------|
| SessionStore email has no matching Room user | Clear SessionStore, navigate to login |
| Token refresh fails (network or invalid refresh token) | Clear SessionStore, navigate to login |
| Admin sync fails for individual record | Retain dirty flag, schedule exponential backoff retry |
| Migration SQL execution error | Propagate exception, do not open database, do not delete DB file |
| Camera capture cancelled | No-op — no entity modification |
| Photo limit reached (10 per checkpoint) | Disable camera button, show limit message |
| GPS permission denied | Block submission, show Indonesian-language message |
| GPS fix unavailable (stale > 60s) | Block submission, show "GPS belum tersedia" message |
| GPS permanently denied | Show persistent message directing to Settings |
| Close action on already-resolved finding | No-op, show "Temuan sudah ditutup" message |
| Close persistence failure | Retain user text in dialog, show error message |
| Supabase unreachable during sync | Queue for retry, exponential backoff (10s → 300s max) |
| Notification tab exceeds 200 records | Trim oldest on next insertion |

## Testing Strategy

### Unit Tests (Example-Based)

- Session restoration with valid/invalid/missing SessionStore states
- Migration correctness: verify schema changes on a v8 test database
- Notification allowlist: verify each allowed/disallowed type
- SOS detail view displays all required fields
- Empty state message when filters yield zero results
- Camera cancellation produces no side effects
- Double-close prevention (already resolved finding)

### Property-Based Tests

**Library**: [Kotest Property Testing](https://kotest.io/docs/proptest/property-based-testing.html) with `kotest-property` artifact.

**Configuration**: Minimum 100 iterations per property test.

**Tag format**: `Feature: patrol-bugfix-overhaul, Property {N}: {title}`

Properties to implement:
1. Session restore correctness (Property 1)
2. Logout clears all state (Property 2)
3. Admin actions write local-first (Property 4)
4. Dirty records protected from overwrite (Property 5)
5. Per-record sync success handling (Property 6)
6. Exponential backoff calculation (Property 7)
7. Tab filter correctness (Property 9)
8. Compound vessel + tab filter (Property 10)
9. Reporter name from current user (Property 11)
10. Close finding workflow (Property 13)
11. Finding update creation (Property 14)
12. Photo append to JSON list (Property 16)
13. Photo limit enforcement (Property 17)
14. Location fix staleness (Property 20)
15. Notification allowlist filter (Property 21)
16. Notification bounded growth (Property 22)

### Integration Tests

- Full login → session persist → app restart → auto-restore flow
- Admin assign vessel → kill app → restart → verify assignment persists
- Offline finding creation → connectivity restore → Supabase sync verification
- Room Migration(8,9) on real encrypted database with existing data
- Supabase RLS policy enforcement (authenticated vs unauthenticated)
- LocationProvider with mocked FusedLocationProviderClient

### Instrumented Tests (Android)

- Camera capture via TakePicture contract with Espresso
- Permission request flow (grant/deny/permanently deny)
- WorkManager shift rollover scheduling verification
