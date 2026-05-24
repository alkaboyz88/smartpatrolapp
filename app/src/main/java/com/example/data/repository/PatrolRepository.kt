package com.example.data.repository

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.example.data.auth.AuthAccessPolicy
import com.example.data.local.*
import com.example.data.remote.RefreshTokenRequest
import com.example.data.remote.SupabaseClient
import com.example.data.time.TimeSyncManager
import com.example.data.utils.LocationProvider
import com.example.data.utils.LoginAttemptTracker
import com.example.data.utils.NotificationAllowlist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import java.util.Locale

class PatrolRepository(private val context: Context) {
    init {
        com.example.data.remote.SupabaseClient.init(context)
    }
    private val db = AppDatabase.getDatabase(context)
    private val userDao = db.userDao()
    private val checkpointDao = db.checkpointDao()
    private val findingDao = db.findingDao()
    private val sosAlertDao = db.sosAlertDao()
    private val notificationDao = db.notificationDao()
    private val shiftStateDao = db.shiftStateDao()

    val vesselDao = db.vesselDao()
    val vesselDocumentDao = db.vesselDocumentDao()
    val historyShiftDao = db.historyShiftDao()
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var syncJob: Job? = null
    private var retrySyncJob: Job? = null
    private var syncRetryDelayMs = 10_000L
    private val attemptTracker by lazy { LoginAttemptTracker(context.applicationContext) }
    @Volatile
    private var lastLoginFailureMessage: String? = null

    // Inbox polling untuk inter-device alerts (SOS & findings dari device lain).
    // SharedPreferences menyimpan watermark id terakhir yang sudah di-notif lokal.
    private val inboxPrefs by lazy {
        context.getSharedPreferences("smartpatrol_inbox", Context.MODE_PRIVATE)
    }
    private var inboxPollJob: Job? = null
    private val inboxIntervalMs = 8_000L

    // Offline Mode & Real-time Sync Status simulation
    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing

    private val _syncLogs = MutableStateFlow<List<String>>(emptyList())
    val syncLogs: StateFlow<List<String>> = _syncLogs

    // Logged-in User caching
    private val _currentUser = MutableStateFlow<UserEntity?>(null)
    val currentUser: StateFlow<UserEntity?> = _currentUser

    // GPS Location Provider (Phase 7)
    val locationProvider = LocationProvider(context)

    fun startLocationUpdates() {
        locationProvider.startUpdates()
    }

    fun stopLocationUpdates() {
        locationProvider.stopUpdates()
    }

    // Shift Timing — pakai timestamp absolut (anti-manipulasi + hemat baterai).
    // Tidak ada lagi counter detik di RAM; sisa shift dihitung on-demand dari
    // SystemClock.elapsedRealtime() (monotonic, tidak bisa diubah user) +
    // wall-clock NTP sebagai fallback bila device reboot.
    private val shiftDurationMs: Long = 10_800_000L // 3 jam default
    private val _currentShift = MutableStateFlow<ShiftStateEntity?>(null)
    val currentShift: StateFlow<ShiftStateEntity?> = _currentShift

    init {
        // Register real-time device connectivity listener (observing actual device network state)
        try {
            val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val activeNetwork = connectivityManager.activeNetwork
            val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
            val initialOnline = capabilities != null && (
                capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ||
                capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
            )
            _isOnline.value = initialOnline

            val networkRequest = android.net.NetworkRequest.Builder()
                .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            connectivityManager.registerNetworkCallback(networkRequest, object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    super.onAvailable(network)
                    setOnlineStatus(true)
                }

                override fun onLost(network: android.net.Network) {
                    super.onLost(network)
                    setOnlineStatus(false)
                }
            })
        } catch (e: Exception) {
            Log.e("PatrolRepository", "Gagal mendaftarkan network callback", e)
            _isOnline.value = true // default fallback
        }

        // Log Supabase Connection Status
        if (com.example.data.remote.SupabaseClient.isConfigured) {
            addSyncLog("☁️ Supabase Cloud: Terdeteksi & Terhubung. Host: ${com.example.data.remote.SupabaseClient.supabaseUrl}")
        } else {
            addSyncLog("⚙️ Supabase: Belum terkonfigurasi. Berjalan dalam local-only demo offline mode (Room Engine).")
        }

        // Load (atau buat) state shift sekali di start. Tidak ada lagi loop tick 1 detik
        // di repository — sisa shift dihitung on-read oleh UI lewat computeRemainingShiftSeconds().
        repositoryScope.launch {
            ensureShiftState()
        }

        // Initialize 19 checkpoints if list is empty
        repositoryScope.launch {
            val count = checkpointDao.getCheckpoints().size
            if (count == 0) {
                initializeDefaultCheckpoints()
            }
        }
    }

    /**
     * Memastikan ada satu baris ShiftStateEntity di Room. Dipanggil saat repo dibuat
     * dan saat sisa shift habis (auto-rollover). Tidak ada side-effect counter.
     */
    private suspend fun ensureShiftState(): ShiftStateEntity {
        val cached = _currentShift.value
        if (cached != null) return cached
        val existing = shiftStateDao.getCurrent()
        if (existing != null) {
            _currentShift.value = existing
            return existing
        }
        val fresh = ShiftStateEntity(
            id = 0,
            startElapsedRealtime = SystemClock.elapsedRealtime(),
            startWallClock = TimeSyncManager.getCurrentTimeMillis(),
            durationMs = shiftDurationMs
        )
        shiftStateDao.upsert(fresh)
        _currentShift.value = fresh
        return fresh
    }

    /**
     * Menghitung sisa detik shift on-demand. Dipanggil per tick oleh UI flow.
     * - Pakai SystemClock.elapsedRealtime() (monotonic, anti-manipulasi user yang ubah jam).
     * - Kalau elapsedRealtime sekarang < startElapsedRealtime → device pasti reboot
     *   (elapsedRealtime reset ke 0 setelah boot), pakai wall-clock NTP sebagai fallback.
     * - Auto-rollover: kalau sisa <=0, mulai shift baru +durationMs dari sekarang.
     */
    suspend fun computeRemainingShiftSeconds(): Int {
        val state = ensureShiftState()
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = TimeSyncManager.getCurrentTimeMillis()

        val remainingMs = if (nowElapsed >= state.startElapsedRealtime) {
            // Same boot session — gunakan monotonic clock (paling aman).
            state.durationMs - (nowElapsed - state.startElapsedRealtime)
        } else {
            // Device reboot terdeteksi → fallback ke wall-clock.
            state.durationMs - (nowWall - state.startWallClock)
        }

        if (remainingMs <= 0L) {
            // Auto-rollover: shift baru mulai dari sekarang.
            val rolled = ShiftStateEntity(
                id = 0,
                startElapsedRealtime = nowElapsed,
                startWallClock = nowWall,
                durationMs = state.durationMs,
                vesselName = state.vesselName
            )
            shiftStateDao.upsert(rolled)
            _currentShift.value = rolled
            return (rolled.durationMs / 1000L).toInt()
        }

        return (remainingMs / 1000L).toInt()
    }

    fun setOnlineStatus(online: Boolean) {
        _isOnline.value = online
        if (online) {
            addSyncLog("Koneksi internet terdeteksi. Mulai sinkronisasi...")
            repositoryScope.launch {
                TimeSyncManager.syncWithNtpServer()
                requestSync()
            }
        } else {
            retrySyncJob?.cancel()
            addSyncLog("Koneksi terputus. Mode Kerja Mandiri Offline Aktif.")
        }
    }

    private fun requestSync() {
        if (!_isOnline.value) return
        if (syncJob?.isActive == true) return
        syncJob = repositoryScope.launch {
            syncLocalDataToServer()
        }
    }

    private fun scheduleRetrySync() {
        if (!_isOnline.value || retrySyncJob?.isActive == true) return
        val delayMs = syncRetryDelayMs
        syncRetryDelayMs = (syncRetryDelayMs * 2).coerceAtMost(300_000L)
        retrySyncJob = repositoryScope.launch {
            delay(delayMs)
            requestSync()
        }
    }

    private fun addSyncLog(message: String) {
        val currentList = _syncLogs.value.toMutableList()
        currentList.add(0, "[${getFormattedTime()}] $message")
        if (currentList.size > 20) currentList.removeAt(currentList.lastIndex)
        _syncLogs.value = currentList
    }

    private fun getFormattedTime(): String {
        val sdf = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
        return sdf.format(java.util.Date(TimeSyncManager.getCurrentTimeMillis()))
    }

    fun consumeLastLoginFailureMessage(): String? {
        val message = lastLoginFailureMessage
        lastLoginFailureMessage = null
        return message
    }

    // --- Task 2.1: Public method to get user by email ---
    suspend fun getUserByEmail(email: String): UserEntity? {
        return userDao.getUserByEmail(email)
    }

    // --- Task 2.2: Set/clear current user for session restore ---
    fun setCurrentUser(user: UserEntity) {
        _currentUser.value = user
    }

    fun clearCurrentUser() {
        _currentUser.value = null
    }

    // --- Task 2.3: Refresh token using stored refresh token ---
    suspend fun refreshToken(): Boolean {
        val authApi = com.example.data.remote.SupabaseClient.authApi ?: return false
        val sessionStore = com.example.data.remote.SupabaseClient.sessionStore() ?: return false
        val refreshTokenValue = sessionStore.refreshToken ?: return false
        return try {
            val newSession = authApi.refreshSession(
                request = RefreshTokenRequest(refresh_token = refreshTokenValue),
                apiKey = com.example.data.remote.SupabaseClient.supabasePublishableKey
            )
            sessionStore.save(newSession)
            true
        } catch (e: Exception) {
            Log.w("PatrolRepository", "Token refresh failed", e)
            false
        }
    }

    private fun normalizeEmail(email: String): String = email.trim().lowercase(Locale.ROOT)

    private fun lockoutMessage(remainingMs: Long): String {
        val remainingSeconds = ((remainingMs + 999L) / 1000L).coerceAtLeast(1L)
        return "Terlalu banyak percobaan login gagal. Coba lagi dalam ${remainingSeconds}s."
    }

    private fun recordLoginFailure(email: String): String {
        val lockDuration = attemptTracker.recordFailure(email)
        return if (lockDuration > 0L) {
            lockoutMessage(lockDuration)
        } else {
            "Email atau password salah."
        }
    }

    // --- SUPABASE MAPPERS ---
    // Catatan keamanan: field "password" SENGAJA TIDAK dikirim ke cloud — auth
    // ditangani oleh Supabase Auth (auth.users.encrypted_password), bukan oleh
    // kolom plaintext di public.users. Setelah migrasi auth (lihat
    // supabase_auth_migration.sql), kolom public.users.password sudah dihapus.
    private fun mapUserProfileToSupabase(user: UserEntity): Map<String, Any?> = mapOf(
        "fullName" to user.fullName,
        "instansi" to user.instansi,
        "workerId" to user.workerId,
        "email" to user.email,
        "phone" to user.phone,
        "photoPath" to user.photoPath
    )

    private fun mapUserAdminStateToSupabase(user: UserEntity): Map<String, Any?> = mapUserProfileToSupabase(user) + mapOf(
        "isApproved" to user.isApproved,
        "role" to user.role,
        "vesselName" to user.vesselName,
        "dutyStatus" to user.dutyStatus
    )

    private fun syncUserAdminStateToSupabase(user: UserEntity, actionLabel: String) {
        val supabase = com.example.data.remote.SupabaseClient.api ?: return
        repositoryScope.launch {
            try {
                supabase.update(
                    "users",
                    mapUserAdminStateToSupabase(user),
                    mapOf("email" to "eq.${user.email}")
                )
                addSyncLog("Status akun '${user.fullName}' tersinkron ke Supabase: $actionLabel.")
            } catch (e: Exception) {
                Log.w("PatrolRepository", "Sync status user gagal: ${e.localizedMessage}")
                addSyncLog("Status akun '${user.fullName}' tersimpan lokal. Gagal sync cloud: ${e.localizedMessage}")
            }
        }
    }

    private fun mapCheckpointToSupabase(checkpoint: CheckpointEntity): Map<String, Any?> = mapOf(
        "id" to checkpoint.id,
        "title" to checkpoint.title,
        "status" to checkpoint.status,
        "timestamp" to checkpoint.timestamp,
        "photoPath" to checkpoint.photoPath,
        "latitude" to checkpoint.latitude,
        "longitude" to checkpoint.longitude,
        "isOfflineSubmit" to checkpoint.isOfflineSubmit,
        "findingDescription" to checkpoint.findingDescription,
        "findingCause" to checkpoint.findingCause,
        "findingFollowup" to checkpoint.findingFollowup,
        "photoPathsJson" to checkpoint.photoPathsJson
    )

    private fun mapFindingToSupabase(finding: FindingEntity): Map<String, Any?> = mapOf(
        "checkpointId" to finding.checkpointId,
        "title" to finding.title,
        "description" to finding.description,
        "cause" to finding.cause,
        "followup" to finding.followup,
        "photoPath" to finding.photoPath,
        "latitude" to finding.latitude,
        "longitude" to finding.longitude,
        "timestamp" to finding.timestamp,
        "isOffline" to finding.isOffline,
        "clientId" to finding.clientId,
        "remoteId" to finding.remoteId,
        "reporterName" to finding.reporterName,
        "photoPaths" to finding.photoPathsJson
    )

    private fun mapSosAlertToSupabase(sos: SosAlertEntity): Map<String, Any?> = mapOf(
        "senderName" to sos.senderName,
        "timestamp" to sos.timestamp,
        "latitude" to sos.latitude,
        "longitude" to sos.longitude,
        "vesselName" to sos.vesselName,
        "isResolved" to sos.isResolved
    )

    private fun mapNotificationToSupabase(n: NotificationEntity): Map<String, Any?> = mapOf(
        "type" to n.type,
        "title" to n.title,
        "message" to n.message,
        "timestamp" to n.timestamp,
        "isRead" to n.isRead
    )

    // --- Task 3.5: Sync dirty admin states to server ---
    private suspend fun syncAdminStatesToServer() {
        val dirtyUsers = userDao.getDirtyAdminUsers()
        val supabase = com.example.data.remote.SupabaseClient.api ?: return
        for (user in dirtyUsers) {
            try {
                supabase.update("users", mapUserAdminStateToSupabase(user), mapOf("email" to "eq.${user.email}"))
                userDao.updateUser(user.copy(adminStateDirty = false))
                addSyncLog("Admin state '${user.fullName}' synced.")
            } catch (e: Exception) {
                Log.w("PatrolRepository", "Admin state sync failed for ${user.email}", e)
            }
        }
    }

    private suspend fun syncFindingUpdatesToServer() {
        val unsynced = db.findingUpdateDao().getUnsynced()
        val supabase = com.example.data.remote.SupabaseClient.api ?: return
        for (update in unsynced) {
            try {
                val data = mapOf(
                    "clientId" to update.clientId,
                    "findingClientId" to update.findingClientId,
                    "text" to update.text,
                    "photoPath" to update.photoPath,
                    "operatorName" to update.operatorName,
                    "timestamp" to update.timestamp,
                    "isCloseAction" to update.isCloseAction,
                    "vesselName" to (_currentUser.value?.vesselName ?: "")
                )
                supabase.insert("finding_updates", data, prefer = "return=representation")
                db.findingUpdateDao().markSynced(update.id)
            } catch (e: Exception) {
                android.util.Log.w("PatrolRepository", "Sync finding update failed: ${e.localizedMessage}")
            }
        }
    }

    suspend fun syncLocalDataToServer() {
        if (!_isOnline.value || _isSyncing.value) return
        _isSyncing.value = true
        var needsRetry = false
        try {
            val supabase = com.example.data.remote.SupabaseClient.api
            if (supabase != null) {
                addSyncLog("Membuka jembatan sinkronisasi data ke Supabase Cloud...")
            }

            // 0. Sync dirty admin states first (Task 3.7)
            syncAdminStatesToServer()

            // 1. Optimized Sync findings to Supabase (Batch Insertion)
            val unsynced = findingDao.getUnsyncedFindings()
            if (unsynced.isNotEmpty()) {
                addSyncLog("Menemukan ${unsynced.size} laporan temuan lokal yang belum tersinkronisasi.")
                if (supabase != null) {
                    val findingListMaps = unsynced.map { mapFindingToSupabase(it) }
                    try {
                        supabase!!.insertList("findings", findingListMaps)
                        for (finding in unsynced) {
                            findingDao.markSynced(finding.id)
                            insertNotification(
                                type = "TEMUAN",
                                title = "Temuan Tersinkron",
                                message = "Laporan temuan di '${finding.title}' berhasil disinkronkan ke Supabase."
                            )
                        }
                        addSyncLog("✓ Berhasil menyinkronkan ${unsynced.size} laporan temuan secara batch!")
                    } catch (e: Exception) {
                        needsRetry = true
                        Log.e("PatrolRepository", "Supabase batch findings sync failed, trying sequential fallback", e)
                        for (finding in unsynced) {
                            try {
                                supabase!!.insert("findings", mapFindingToSupabase(finding))
                                findingDao.markSynced(finding.id)
                                insertNotification(
                                    type = "TEMUAN",
                                    title = "Temuan Tersinkron",
                                    message = "Laporan temuan di '${finding.title}' berhasil disinkronkan ke Supabase."
                                )
                            } catch (err: Exception) {
                                needsRetry = true
                                Log.e("PatrolRepository", "Fallback sequential sync finding failed", err)
                                addSyncLog("⚠️ Gagal sync '${finding.title}': ${err.localizedMessage}")
                            }
                        }
                    }
                } else {
                    for (finding in unsynced) {
                        findingDao.markSynced(finding.id)
                        insertNotification(
                            type = "TEMUAN",
                            title = "Temuan Tersinkron",
                            message = "Laporan temuan di '${finding.title}' berhasil disinkronkan (Simulasi Offline)."
                        )
                    }
                }
                addSyncLog("Semua laporan temuan lokal sukses disinkronkan!")
            }

            // 2. Sync hanya checkpoint dirty agar payload hemat baterai dan jaringan.
            val dirtyCheckpoints = checkpointDao.getDirtyCheckpoints()
            if (dirtyCheckpoints.isNotEmpty()) {
                addSyncLog("Menemukan ${dirtyCheckpoints.size} checkpoint berubah yang perlu disinkronkan.")
                if (supabase != null) {
                    val checkpointListMaps = dirtyCheckpoints.map { mapCheckpointToSupabase(it) }
                    try {
                        supabase!!.insertList("checkpoints", checkpointListMaps, prefer = "resolution=merge-duplicates")
                        checkpointDao.markCheckpointsSynced(dirtyCheckpoints.map { it.id })
                        addSyncLog("Berhasil harmonisasi ${dirtyCheckpoints.size} checkpoint dirty secara batch!")
                    } catch (e: Exception) {
                        needsRetry = true
                        Log.e("PatrolRepository", "Supabase batch checkpoints sync failed, trying fallback one-by-one", e)
                        val syncedIds = mutableListOf<Int>()
                        for (cp in dirtyCheckpoints) {
                            try {
                                supabase!!.insert("checkpoints", mapCheckpointToSupabase(cp), prefer = "resolution=merge-duplicates")
                                syncedIds.add(cp.id)
                            } catch (err: Exception) {
                                needsRetry = true
                                Log.w("PatrolRepository", "Fallback sync checkpoint failed for id ${cp.id}", err)
                            }
                        }
                        if (syncedIds.isNotEmpty()) {
                            checkpointDao.markCheckpointsSynced(syncedIds)
                        }
                    }
                } else {
                    checkpointDao.markCheckpointsSynced(dirtyCheckpoints.map { it.id })
                }
            }

            // 3. Sync finding updates to Supabase
            syncFindingUpdatesToServer()

            // Jalur lama dinonaktifkan agar tidak mengirim semua checkpoint aktif.
            if (false && supabase != null) {
                val activeCheckpoints = checkpointDao.getCheckpoints().filter { it.status != "PENDING" }
                if (activeCheckpoints.isNotEmpty()) {
                    addSyncLog("Harmonisasi ${activeCheckpoints.size} status checkpoint lokal dengan Supabase Database...")
                    val checkpointListMaps = activeCheckpoints.map { mapCheckpointToSupabase(it) }
                    try {
                        supabase!!.insertList("checkpoints", checkpointListMaps, prefer = "resolution=merge-duplicates")
                        addSyncLog("✓ Berhasil harmonisasi ${activeCheckpoints.size} status checkpoints sekaligus secara batch!")
                    } catch (e: Exception) {
                        Log.e("PatrolRepository", "Supabase batch checkpoints sync failed, trying fallback one-by-one", e)
                        // Fallback to individual one-shot upsert
                        for (cp in activeCheckpoints) {
                            try {
                                supabase!!.insert("checkpoints", mapCheckpointToSupabase(cp), prefer = "resolution=merge-duplicates")
                            } catch (err: Exception) {
                                Log.w("PatrolRepository", "Fallback sync checkpoint failed for id ${cp.id}", err)
                            }
                        }
                    }
                }
            }

        } catch (e: Exception) {
            needsRetry = true
            addSyncLog("Gagal sinkronisasi: ${e.localizedMessage}")
        } finally {
            _isSyncing.value = false
            if (needsRetry) {
                scheduleRetrySync()
            } else {
                syncRetryDelayMs = 10_000L
            }
        }
    }

    // Default Checkpoints
    private suspend fun initializeDefaultCheckpoints() {
        val existingUsers = userDao.getAllUsers()
        if (existingUsers.isEmpty()) {
            userDao.insertUser(
                UserEntity(
                    fullName = "Administrator Pusat",
                    instansi = "INTERNAL",
                    workerId = "PKJ-00001",
                    email = "admin@smartpatrol.local",
                    password = com.example.data.utils.PasswordHasher.hash("admin123"),
                    phone = "0800000000",
                    isApproved = true,
                    role = "ADMIN",
                    dutyStatus = "ON_DUTY"
                )
            )
        }

        val existingVessels = vesselDao.getAllVessels()
        if (existingVessels.isEmpty()) {
            vesselDao.insertVessel(
                VesselEntity(
                    name = "MT SINDANG",
                    type = "Crude Oil Product Cargo Carrier",
                    portOfRegistry = "Jakarta, Indonesia",
                    breadthLength = "82.4 m / 18.5 m",
                    imoNumber = "IMO 9726359",
                    yearBuilt = "2018",
                    receiveSos = true
                )
            )
            vesselDao.insertVessel(
                VesselEntity(
                    name = "MT WAYAME",
                    type = "LPG Carrier",
                    portOfRegistry = "Surabaya, Indonesia",
                    breadthLength = "74.2 m / 16.5 m",
                    imoNumber = "IMO 9817263",
                    yearBuilt = "2020",
                    receiveSos = false
                )
            )
        }

        val titles = listOf(
            "Kondisi personel jaga",
            "Cuaca sekitar kapal",
            "Haluan kapal & Tali Tambat depan",
            "Buritan kapal & Tangga Gangway",
            "Deck utama depan kanan",
            "Deck depan kiri",
            "Kamar Mesin utama (Aux Engine)",
            "Ruang Pompa (Cargo Pump Room)",
            "Tangga Gangway Utama",
            "Keadaan Tali Hambat (Mooring Lines)",
            "Palka Cargo Utama",
            "Mesin Jangkar / Windlass Depan",
            "Buldog / Chain Locker",
            "Sisi Kanan Palka Tengah",
            "Sisi Kiri Sekoci Penyelamat",
            "Gudang CO2 Jaga Kapal",
            "Gudang Cat & Paintroom",
            "Sekoci Penyelamat deck belakang",
            "Kotak Medis P3K Jaga"
        )
        
        // Populate MT SINDANG
        val listSindang = titles.mapIndexed { index, title ->
            CheckpointEntity(
                id = index + 1,
                vesselName = "MT SINDANG",
                title = title,
                status = "PENDING"
            )
        }
        checkpointDao.insertCheckpoints(listSindang)

        // Populate MT WAYAME
        val listWayame = titles.mapIndexed { index, title ->
            CheckpointEntity(
                id = index + 100,
                vesselName = "MT WAYAME",
                title = title,
                status = "PENDING"
            )
        }
        checkpointDao.insertCheckpoints(listWayame)
    }

    // Live Flows for admin/PIC management
    fun getAllUsersFlow(): Flow<List<UserEntity>> = userDao.getAllUsersFlow()
    fun getAllVesselsFlow(): Flow<List<VesselEntity>> = vesselDao.getAllVesselsFlow()
    fun getAllHistoryShiftsFlow(): Flow<List<HistoryShiftEntity>> = historyShiftDao.getAllHistoryShiftsFlow()

    // Checkpoint Operations
    fun getCheckpointsFlow(): Flow<List<CheckpointEntity>> = checkpointDao.getCheckpointsFlow()

    suspend fun saveAmanCheck(checkpointId: Int, photoPath: String?, latitude: Double?, longitude: Double?) {
        val checkpoint = checkpointDao.getCheckpointById(checkpointId) ?: return
        val ntpTime = TimeSyncManager.getCurrentTimeMillis()
        val isOfflineSubmit = !_isOnline.value

        val updated = checkpoint.copy(
            status = "AMAN",
            timestamp = ntpTime,
            photoPath = photoPath,
            latitude = latitude ?: -6.1154, // Fake coordinates on MT SINDANG
            longitude = longitude ?: 106.8906,
            isOfflineSubmit = isOfflineSubmit,
            isDirty = true
        )
        checkpointDao.updateCheckpoint(updated)

        insertNotification(
            type = "PENDING",
            title = "Pos Aman Tercatat",
            message = "Titik '${checkpoint.title}' diverifikasi aman pada pukul ${getFormattedTime()}"
        )

        if (_isOnline.value) requestSync()

        // Sync writing to Supabase directly if online & configured
        val supabase = com.example.data.remote.SupabaseClient.api
        if (false && supabase != null && !isOfflineSubmit) {
            repositoryScope.launch {
                try {
                    // Optimized one-shot high-performance UPSERT
                    supabase!!.insert("checkpoints", mapCheckpointToSupabase(updated), prefer = "resolution=merge-duplicates")
                    addSyncLog("☁️ Supabase: Checkpoint '${checkpoint.title}' diperbarui aman di Cloud.")
                } catch (e: Exception) {
                    Log.e("PatrolRepository", "Checkpoint Cloud sync failed", e)
                    addSyncLog("⚠️ Supabase Sync Gagal: Laporan aman disimpan lokal saja.")
                }
            }
        }
    }

    suspend fun saveTemuanCheck(
        checkpointId: Int,
        description: String,
        cause: String,
        followup: String,
        photoPath: String?,
        latitude: Double?,
        longitude: Double?
    ) {
        val checkpoint = checkpointDao.getCheckpointById(checkpointId) ?: return
        val ntpTime = TimeSyncManager.getCurrentTimeMillis()
        val isOfflineSubmit = !_isOnline.value

        // 1. Save locally to checkpoints
        val updatedLocal = checkpoint.copy(
            status = "TEMUAN",
            timestamp = ntpTime,
            photoPath = photoPath,
            latitude = latitude ?: -6.1154,
            longitude = longitude ?: 106.8906,
            isOfflineSubmit = isOfflineSubmit,
            findingDescription = description,
            findingCause = cause,
            findingFollowup = followup,
            isDirty = true
        )
        checkpointDao.updateCheckpoint(updatedLocal)

        // 2. Insert to Findings table — source=PATROL untuk border kuning
        val finding = FindingEntity(
            checkpointId = checkpointId,
            title = checkpoint.title,
            description = description,
            cause = cause,
            followup = followup,
            photoPath = photoPath,
            latitude = latitude ?: -6.1154,
            longitude = longitude ?: 106.8906,
            timestamp = ntpTime,
            isOffline = isOfflineSubmit,
            isSynced = false,
            vesselName = _currentUser.value?.vesselName ?: checkpoint.vesselName,
            source = "PATROL",
            reporterName = _currentUser.value?.fullName,
            clientId = java.util.UUID.randomUUID().toString()
        )
        findingDao.insertFinding(finding)

        // 3. Immediately send notification
        insertNotification(
            type = "TEMUAN",
            title = "TEMUAN: ${checkpoint.title}",
            message = "⚠️ INSIDEN BARU di '${checkpoint.title}': $description. Mengirim notifikasi PIC pusat."
        )

        addSyncLog("Laporan temuan baru disimpan di '${checkpoint.title}'.")
        
        if (_isOnline.value) requestSync()

        // Sync writing to Supabase directly if online & configured
        val supabase = com.example.data.remote.SupabaseClient.api
        if (false && supabase != null && !isOfflineSubmit) {
            repositoryScope.launch {
                try {
                    // Optimized high-performance UPSERT (one-shot instead of insert-then-fallback-update)
                    supabase!!.insert("checkpoints", mapCheckpointToSupabase(updatedLocal), prefer = "resolution=merge-duplicates")
                    
                    // Insert findings on Cloud
                    supabase!!.insert("findings", mapFindingToSupabase(finding))
                    addSyncLog("☁️ Supabase: Laporan Temuan '${checkpoint.title}' berhasil disinkronkan ke PostgreSQL.")
                } catch (e: Exception) {
                    Log.e("PatrolRepository", "Checkpoint Cloud Temuan sync failed", e)
                    addSyncLog("⚠️ Supabase Sync Gagal: Temuan disimpan lokal dalam antrean.")
                }
            }
        } else if (isOfflineSubmit) {
            addSyncLog("Laporan temuan disimpan dalam antrean sinkronisasi karena Offline.")
        }
    }

    /**
     * Edit field 5W1H pada satu temuan + checkpoint terkait (sync) (spec D.4).
     * Tandai dirty supaya disinkron ke Supabase pada cycle berikutnya.
     */
    suspend fun updateFinding5W1H(checkpointId: Int, what: String, why: String, how: String) {
        // Update checkpoint (display 5W1H di-pull dari checkpoint)
        val cp = checkpointDao.getCheckpointById(checkpointId)
        if (cp != null) {
            checkpointDao.updateCheckpoint(
                cp.copy(
                    findingDescription = what,
                    findingCause = why,
                    findingFollowup = how,
                    isDirty = true
                )
            )
        }
        // Update finding entity terbaru yang terkait checkpoint ini
        val target = findingDao.getLatestFindingByCheckpoint(checkpointId)
        if (target != null) {
            findingDao.updateFinding(
                target.copy(
                    description = what,
                    cause = why,
                    followup = how,
                    isSynced = false
                )
            )
        }
        if (_isOnline.value) requestSync()
        addSyncLog("Detail 5W1H untuk checkpoint #$checkpointId diperbarui.")
    }

    suspend fun insertCustomFinding(finding: FindingEntity) {
        findingDao.insertFinding(finding)
        
        insertNotification(
            type = "TEMUAN",
            title = "Temuan Baru Dilaporkan",
            message = "Temuan '${finding.title}' dilaporkan oleh petugas."
        )
        
        addSyncLog("Laporan Temuan Baru '${finding.title}' tersimpan di database lokal.")
        
        // Sync to Supabase if online
        val supabase = com.example.data.remote.SupabaseClient.api
        val isOnlineValue = _isOnline.value
        if (isOnlineValue) requestSync()
        if (false && supabase != null && isOnlineValue) {
            repositoryScope.launch {
                try {
                    supabase!!.insert("findings", mapFindingToSupabase(finding))
                    addSyncLog("☁️ Supabase: Custom Temuan '${finding.title}' berhasil disinkronkan ke PostgreSQL.")
                } catch (e: Exception) {
                    Log.e("PatrolRepository", "Sync custom finding error", e)
                }
            }
        }
    }

    suspend fun resetPatrol() {
        checkpointDao.resetAllCheckpoints()
        insertNotification(
            type = "PENDING",
            title = "Patroli Direset",
            message = "Semua titik patroli telah dibersihkan. Putaran patroli baru siap dilaksanakan."
        )
        addSyncLog("Sistem patroli direset. Siap untuk putaran tugas berikutnya.")
        if (_isOnline.value) requestSync()

        // Optimized high-performance Batch Sync clear to Supabase (O(1) request instead of 19 O(N) sequential update requests!)
        val supabase = com.example.data.remote.SupabaseClient.api
        if (false && supabase != null && _isOnline.value) {
            repositoryScope.launch {
                try {
                    val allCheckpoints = checkpointDao.getCheckpoints()
                    val resetMaps = allCheckpoints.map { mapCheckpointToSupabase(it) }
                    
                    try {
                        supabase!!.insertList("checkpoints", resetMaps, prefer = "resolution=merge-duplicates")
                        addSyncLog("✓ Status checkpoints di database Supabase Cloud ter-reset aman secara batch!")
                    } catch (e: Exception) {
                        Log.e("PatrolRepository", "Batch reset checkpoint failed, trying sequential fallback", e)
                        // Fallback sequentially
                        for (cp in allCheckpoints) {
                            try {
                                supabase!!.insert("checkpoints", mapCheckpointToSupabase(cp), prefer = "resolution=merge-duplicates")
                            } catch (err: Exception) {
                                Log.w("PatrolRepository", "Fallback reset fail on Supabase CP ${cp.id}")
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e("PatrolRepository", "Supabase reset checkpoint error", e)
                }
            }
        }
    }

    // User / Auth
    private fun verifyStoredPassword(stored: String, candidate: String): Boolean {
        return if (com.example.data.utils.PasswordHasher.looksHashed(stored)) {
            com.example.data.utils.PasswordHasher.verify(candidate, stored)
        } else {
            // Legacy plaintext — accept untuk transition window, akan di-rehash di caller.
            stored == candidate
        }
    }

    private fun enforceRoleGate(user: UserEntity): Boolean {
        if (user.role == "PETUGAS") {
            if (!user.isApproved) {
                addSyncLog("⚠️ Login gagal: Belum disetujui Admin.")
                return false
            }
            if (user.dutyStatus != "ON_DUTY" || user.vesselName == null) {
                addSyncLog("⚠️ Login gagal: Belum diassign ke kapal.")
                return false
            }
        }
        return true
    }

    private fun operationalLoginBlockMessage(user: UserEntity): String? {
        val message = AuthAccessPolicy.loginBlockMessage(user)
        if (message != null) {
            addSyncLog("Login gagal: $message")
        }
        return message
    }

    suspend fun loginUser(email: String, authCode: String): Boolean {
        val normalizedEmail = normalizeEmail(email)
        lastLoginFailureMessage = null

        val remainingLockout = attemptTracker.lockoutRemainingMs(normalizedEmail)
        if (remainingLockout > 0L && !normalizedEmail.endsWith(".local")) {
            lastLoginFailureMessage = lockoutMessage(remainingLockout)
            addSyncLog("Login ditahan sementara untuk akun $normalizedEmail karena lockout lokal.")
            return false
        }

        val authApi = com.example.data.remote.SupabaseClient.authApi
        val dataApi = com.example.data.remote.SupabaseClient.api
        val sessionStore = com.example.data.remote.SupabaseClient.sessionStore()

        // PATH A: online memakai Supabase Auth.
        if (authApi != null && _isOnline.value && !normalizedEmail.endsWith(".local")) {
            try {
                addSyncLog("Authenticating '$normalizedEmail' via Supabase Auth...")
                val session = authApi.signInWithPassword(
                    request = com.example.data.remote.PasswordGrantRequest(email = normalizedEmail, password = authCode),
                    apiKey = com.example.data.remote.SupabaseClient.supabasePublishableKey
                )
                if (session.access_token != null) {
                    sessionStore?.save(session)

                    val profile = try {
                        dataApi?.query("users", filters = mapOf("email" to "eq.$normalizedEmail"))?.firstOrNull()
                    } catch (e: Exception) {
                        Log.w("PatrolRepository", "Profile fetch gagal", e)
                        null
                    }
                    if (profile == null) {
                        addSyncLog("Login OK tapi profile belum ada di public.users.")
                        lastLoginFailureMessage = "Profil akun belum siap. Hubungi Admin."
                        sessionStore?.clear()
                        return false
                    }

                    val userEntity = UserEntity(
                        fullName = profile["fullName"] as? String ?: "Petugas",
                        instansi = profile["instansi"] as? String ?: "BUJP",
                        workerId = profile["workerId"] as? String ?: "PKJ-00124",
                        email = normalizedEmail,
                        // Cache hash lokal sebagai fallback offline login.
                        password = com.example.data.utils.PasswordHasher.hash(authCode),
                        phone = profile["phone"] as? String ?: "",
                        photoPath = profile["photoPath"] as? String,
                        isApproved = profile["isApproved"] as? Boolean ?: false,
                        role = profile["role"] as? String ?: "PETUGAS",
                        vesselName = profile["vesselName"] as? String,
                        dutyStatus = profile["dutyStatus"] as? String ?: "PENDING"
                    )
                    // Task 3.6: Guard dirty admin state from cloud overwrite
                    val existingLocal = userDao.getUserByEmail(normalizedEmail)
                    val finalEntity = if (existingLocal != null && existingLocal.adminStateDirty) {
                        userEntity.copy(
                            id = existingLocal.id,
                            vesselName = existingLocal.vesselName,
                            dutyStatus = existingLocal.dutyStatus,
                            role = existingLocal.role,
                            isApproved = existingLocal.isApproved,
                            adminStateDirty = true,
                            adminStateUpdatedAt = existingLocal.adminStateUpdatedAt
                        )
                    } else {
                        userEntity
                    }
                    userDao.insertUser(finalEntity)
                    operationalLoginBlockMessage(finalEntity)?.let { message ->
                        lastLoginFailureMessage = message
                        sessionStore?.clear()
                        _currentUser.value = null
                        stopInboxPolling()
                        return false
                    }
                    attemptTracker.recordSuccess(normalizedEmail)
                    _currentUser.value = finalEntity
                    startInboxPolling()
                    addSyncLog("Login JWT sukses untuk '${finalEntity.fullName}'.")
                    return true
                }
            } catch (e: retrofit2.HttpException) {
                if (e.code() == 400 || e.code() == 401) {
                    // Kredensial invalid dari server tidak boleh fallback ke cache lokal.
                    addSyncLog("Login Supabase Auth ditolak (kredensial salah).")
                    lastLoginFailureMessage = recordLoginFailure(normalizedEmail)
                    return false
                }
                Log.e("PatrolRepository", "Supabase Auth HTTP error ${e.code()}", e)
            } catch (e: Exception) {
                Log.w("PatrolRepository", "Supabase Auth tidak reachable, fallback offline", e)
            }
        }

        // PATH B: offline atau auth tidak tersedia, verifikasi hash dari cache Room.
        val user = userDao.getUserByEmail(normalizedEmail)
        if (user != null && verifyStoredPassword(user.password, authCode)) {
            val authedUser = if (!com.example.data.utils.PasswordHasher.looksHashed(user.password)) {
                val upgraded = user.copy(password = com.example.data.utils.PasswordHasher.hash(authCode))
                userDao.updateUser(upgraded)
                upgraded
            } else user
            operationalLoginBlockMessage(authedUser)?.let { message ->
                lastLoginFailureMessage = message
                _currentUser.value = null
                stopInboxPolling()
                return false
            }
            attemptTracker.recordSuccess(normalizedEmail)
            _currentUser.value = authedUser
            startInboxPolling()
            addSyncLog("Login offline (cache lokal) untuk '${authedUser.fullName}'.")
            return true
        }

        lastLoginFailureMessage = recordLoginFailure(normalizedEmail)
        return false
    }

    @Suppress("unused")
    private suspend fun loginUserLegacyUnsafe(email: String, authCode: String): Boolean {
        val authApi = com.example.data.remote.SupabaseClient.authApi
        val dataApi = com.example.data.remote.SupabaseClient.api
        val sessionStore = com.example.data.remote.SupabaseClient.sessionStore()

        // === PATH A: Online — pakai Supabase Auth (JWT) ===
        if (authApi != null && _isOnline.value && !email.endsWith(".local")) {
            try {
                addSyncLog("Authenticating '$email' via Supabase Auth...")
                val session = authApi.signInWithPassword(
                    request = com.example.data.remote.PasswordGrantRequest(email = email, password = authCode),
                    apiKey = com.example.data.remote.SupabaseClient.supabasePublishableKey
                )
                if (session.access_token != null) {
                    sessionStore?.save(session)

                    // Fetch profile dari public.users — request pakai JWT lewat interceptor
                    val profile = try {
                        dataApi?.query("users", filters = mapOf("email" to "eq.$email"))?.firstOrNull()
                    } catch (e: Exception) {
                        Log.w("PatrolRepository", "Profile fetch gagal", e)
                        null
                    }
                    if (profile == null) {
                        addSyncLog("⚠️ Login OK tapi profile belum ada di public.users.")
                        sessionStore?.clear()
                        return false
                    }

                    val userEntity = UserEntity(
                        fullName = profile["fullName"] as? String ?: "Petugas",
                        instansi = profile["instansi"] as? String ?: "BUJP",
                        workerId = profile["workerId"] as? String ?: "PKJ-00124",
                        email = email,
                        // Cache hash lokal sebagai fallback offline login (bukan untuk auth ke Supabase)
                        password = com.example.data.utils.PasswordHasher.hash(authCode),
                        phone = profile["phone"] as? String ?: "",
                        photoPath = profile["photoPath"] as? String,
                        isApproved = profile["isApproved"] as? Boolean ?: false,
                        role = profile["role"] as? String ?: "PETUGAS",
                        vesselName = profile["vesselName"] as? String,
                        dutyStatus = profile["dutyStatus"] as? String ?: "PENDING"
                    )
                    userDao.insertUser(userEntity)
                    if (operationalLoginBlockMessage(userEntity) != null) {
                        sessionStore?.clear()
                        _currentUser.value = null
                        stopInboxPolling()
                        return false
                    }
                    _currentUser.value = userEntity
                    startInboxPolling()
                    addSyncLog("✓ Login JWT sukses untuk '${userEntity.fullName}'.")
                    return true
                }
            } catch (e: retrofit2.HttpException) {
                if (e.code() == 400 || e.code() == 401) {
                    // Invalid credentials di server → JANGAN fallback ke local (security).
                    addSyncLog("⚠️ Login Supabase Auth ditolak (kredensial salah).")
                    return false
                }
                Log.e("PatrolRepository", "Supabase Auth HTTP error ${e.code()}", e)
                // Server error 5xx → coba fallback offline
            } catch (e: Exception) {
                Log.w("PatrolRepository", "Supabase Auth tidak reachable, fallback offline", e)
            }
        }

        // === PATH B: Offline / Auth tidak tersedia — verify hash di Room cache ===
        val user = userDao.getUserByEmail(email)
        if (user != null && verifyStoredPassword(user.password, authCode)) {
            val authedUser = if (!com.example.data.utils.PasswordHasher.looksHashed(user.password)) {
                val upgraded = user.copy(password = com.example.data.utils.PasswordHasher.hash(authCode))
                userDao.updateUser(upgraded)
                upgraded
            } else user
            if (operationalLoginBlockMessage(authedUser) != null) {
                _currentUser.value = null
                stopInboxPolling()
                return false
            }
            _currentUser.value = authedUser
            startInboxPolling()
            addSyncLog("⚙️ Login offline (cache lokal) untuk '${authedUser.fullName}'.")
            return true
        }
        return false
    }

    suspend fun requestPasswordReset(email: String): Boolean {
        val normalizedEmail = normalizeEmail(email)
        if (normalizedEmail.isBlank()) {
            addSyncLog("Reset password ditolak: email kosong.")
            return false
        }

        val authApi = com.example.data.remote.SupabaseClient.authApi
        if (authApi == null || !com.example.data.remote.SupabaseClient.isConfigured) {
            addSyncLog("Reset password gagal: Supabase Auth belum terkonfigurasi.")
            return false
        }

        return try {
            authApi.requestPasswordReset(
                request = com.example.data.remote.RecoverRequest(email = normalizedEmail),
                apiKey = com.example.data.remote.SupabaseClient.supabasePublishableKey
            )
            addSyncLog("Link reset password diminta untuk $normalizedEmail.")
            true
        } catch (e: Exception) {
            Log.e("PatrolRepository", "Password reset gagal", e)
            addSyncLog("Reset password gagal diproses: ${e.localizedMessage}")
            false
        }
    }

    suspend fun registerUser(user: UserEntity): Boolean {
        val normalizedEmail = normalizeEmail(user.email)
        val existing = userDao.getUserByEmail(normalizedEmail)
        if (existing != null) return false

        val plainPassword = user.password // simpan plain sementara untuk dipakai signup ke Supabase Auth
        val hashedPassword = if (com.example.data.utils.PasswordHasher.looksHashed(plainPassword)) {
            plainPassword
        } else {
            com.example.data.utils.PasswordHasher.hash(plainPassword)
        }
        val normalizedUser = user.copy(email = normalizedEmail)
        val preparedUser = if (normalizedUser.role == "ADMIN") {
            normalizedUser.copy(password = hashedPassword, isApproved = true, role = "ADMIN", dutyStatus = "ON_DUTY")
        } else {
            normalizedUser.copy(password = hashedPassword, isApproved = false, role = "PETUGAS", dutyStatus = "PENDING")
        }

        userDao.insertUser(preparedUser)

        if (preparedUser.role == "ADMIN") {
            _currentUser.value = preparedUser
        }

        insertNotification(
            type = "PENDING",
            title = "Pendaftaran Baru",
            message = "Pengguna baru ${preparedUser.fullName} mendaftar. Memerlukan approval & assignment admin."
        )

        // === PATH A: Online — daftar via Supabase Auth (password di-hash bcrypt server-side) ===
        val authApi = com.example.data.remote.SupabaseClient.authApi
        val dataApi = com.example.data.remote.SupabaseClient.api
        if (authApi != null && _isOnline.value && !com.example.data.utils.PasswordHasher.looksHashed(plainPassword)) {
            repositoryScope.launch {
                try {
                    authApi.signUp(
                        request = com.example.data.remote.SignUpRequest(
                            email = preparedUser.email,
                            password = plainPassword,
                            data = mapOf(
                                "fullName" to preparedUser.fullName,
                                "instansi" to preparedUser.instansi,
                                "workerId" to preparedUser.workerId,
                                "phone" to preparedUser.phone,
                                "role" to preparedUser.role
                            )
                        ),
                        apiKey = com.example.data.remote.SupabaseClient.supabasePublishableKey
                    )
                    addSyncLog("✓ Akun '${preparedUser.fullName}' terdaftar di Supabase Auth.")
                    // DB trigger handle_new_auth_user akan otomatis create row di public.users.
                    // Best-effort insert manual untuk environment yang trigger-nya belum dipasang.
                    try {
                        dataApi?.insert("users", mapUserAdminStateToSupabase(preparedUser))
                    } catch (e: Exception) {
                        Log.d("PatrolRepository", "Profile insert skipped (trigger mungkin sudah handle): ${e.localizedMessage}")
                    }
                } catch (e: retrofit2.HttpException) {
                    if (e.code() == 422) {
                        addSyncLog("⚠️ Email sudah terdaftar di Supabase Auth.")
                    } else {
                        Log.e("PatrolRepository", "Supabase Auth signup error ${e.code()}", e)
                        addSyncLog("⚠️ Signup Supabase Auth gagal (${e.code()}). Registrasi tetap tersimpan lokal.")
                    }
                } catch (e: Exception) {
                    Log.e("PatrolRepository", "Supabase signup error", e)
                    addSyncLog("⚠️ Tidak bisa daftar ke cloud, tersimpan lokal: ${e.localizedMessage}")
                }
            }
        } else if (dataApi != null) {
            // PATH B (legacy): direct insert ke public.users — dipakai untuk admin seed atau
            // environment yang belum migrasi ke Supabase Auth.
            repositoryScope.launch {
                try {
                    dataApi.insert("users", mapUserAdminStateToSupabase(preparedUser))
                    addSyncLog("✓ Akun '${preparedUser.fullName}' sukses dicadangkan ke Supabase (legacy mode).")
                } catch (e: Exception) {
                    Log.e("PatrolRepository", "Supabase Cloud register failed", e)
                    addSyncLog("⚠️ Registrasi tersimpan lokal. Gagal mirror ke cloud: ${e.localizedMessage}")
                }
            }
        }
        return true
    }

    suspend fun updateUserProfile(fullName: String, phone: String, instansi: String, workerId: String): Boolean {
        val user = _currentUser.value ?: return false
        val updated = user.copy(
            fullName = fullName,
            phone = phone,
            instansi = instansi,
            workerId = workerId
        )
        userDao.updateUser(updated)
        _currentUser.value = updated
        
        insertNotification(
            type = "INFO",
            title = "Profil Diperbarui",
            message = "Anda berhasil memperbarui informasi profil pribadi Anda."
        )

        val supabase = com.example.data.remote.SupabaseClient.api
        if (supabase != null) {
            repositoryScope.launch {
                try {
                    supabase!!.update(
                        "users",
                        mapUserProfileToSupabase(updated),
                        mapOf("email" to "eq.${updated.email}")
                    )
                    addSyncLog("✓ Perubahan profil '${updated.fullName}' disinkronisasi ke Supabase Cloud!")
                } catch (e: Exception) {
                    Log.e("PatrolRepository", "Supabase Cloud profile update failed", e)
                    addSyncLog("⚠️ Update profil tersimpan lokal. Gagal sync ke cloud: ${e.localizedMessage}")
                }
            }
        }
        return true
    }

    fun logout() {
        val sessionStore = com.example.data.remote.SupabaseClient.sessionStore()
        val authApi = com.example.data.remote.SupabaseClient.authApi
        val token = sessionStore?.accessToken
        // Best-effort revoke JWT di server (non-blocking, error di-swallow).
        if (authApi != null && token != null) {
            repositoryScope.launch {
                try {
                    authApi.signOut(
                        apiKey = com.example.data.remote.SupabaseClient.supabasePublishableKey,
                        bearer = "Bearer $token"
                    )
                } catch (e: Exception) {
                    Log.d("PatrolRepository", "Server signOut skipped: ${e.localizedMessage}")
                }
            }
        }
        sessionStore?.clear()
        _currentUser.value = null
        stopInboxPolling()
    }

    // --- ADMIN METHODS ---
    suspend fun approveUser(userEmail: String) {
        val user = userDao.getUserByEmail(userEmail)
        if (user != null) {
            val updated = user.copy(
                isApproved = true,
                dutyStatus = "OFF_DUTY",
                adminStateDirty = true,
                adminStateUpdatedAt = TimeSyncManager.getCurrentTimeMillis()
            )
            userDao.updateUser(updated)
            syncUserAdminStateToSupabase(updated, "APPROVED_OFF_DUTY")
            insertNotification(
                type = "PENDING",
                title = "Pengguna Disetujui",
                message = "Akun ${user.fullName} disetujui Admin. Status: OFF DUTY (Siap ditugaskan)."
            )
        }
    }

    suspend fun declineUser(userEmail: String) {
        val user = userDao.getUserByEmail(userEmail)
        if (user != null) {
            val updated = user.copy(
                isApproved = false,
                dutyStatus = "DECLINED",
                adminStateDirty = true,
                adminStateUpdatedAt = TimeSyncManager.getCurrentTimeMillis()
            )
            userDao.updateUser(updated)
            syncUserAdminStateToSupabase(updated, "DECLINED")
            insertNotification(
                type = "PENDING",
                title = "Pengguna Ditolak",
                message = "Akun ${user.fullName} ditolak oleh Admin."
            )
        }
    }

    suspend fun assignUserToVessel(userEmail: String, vessel: String) {
        val user = userDao.getUserByEmail(userEmail)
        if (user != null) {
            val updated = user.copy(
                vesselName = vessel,
                dutyStatus = "ON_DUTY",
                adminStateDirty = true,
                adminStateUpdatedAt = TimeSyncManager.getCurrentTimeMillis()
            )
            userDao.updateUser(updated)
            syncUserAdminStateToSupabase(updated, "ASSIGNED_$vessel")
            insertNotification(
                type = "PENDING",
                title = "Petugas Ditugaskan",
                message = "Petugas ${user.fullName} ditugaskan menjaga armada: $vessel."
            )
        }
    }

    suspend fun unassignUserFromVessel(userEmail: String) {
        val user = userDao.getUserByEmail(userEmail)
        if (user != null) {
            val updated = user.copy(
                vesselName = null,
                dutyStatus = "OFF_DUTY",
                adminStateDirty = true,
                adminStateUpdatedAt = TimeSyncManager.getCurrentTimeMillis()
            )
            userDao.updateUser(updated)
            syncUserAdminStateToSupabase(updated, "UNASSIGNED_OFF_DUTY")
            insertNotification(
                type = "PENDING",
                title = "Petugas Dilepas Tugas",
                message = "Penugasan ${user.fullName} ke kapal dibatalkan."
            )
        }
    }

    suspend fun addVessel(vessel: VesselEntity) {
        vesselDao.insertVessel(vessel)
        // Add 5 default checkpoints for new vessel
        val titles = listOf(
            "Kondisi personel jaga",
            "Cuaca sekitar kapal",
            "Haluan kapal & Tali Tambat depan",
            "Buritan kapal & Tangga Gangway",
            "Deck utama depan kanan"
        )
        val list = titles.map { title ->
            CheckpointEntity(vesselName = vessel.name, title = title, status = "PENDING", isDirty = true)
        }
        checkpointDao.insertCheckpoints(list)
        if (_isOnline.value) requestSync()
    }

    suspend fun updateVessel(vessel: VesselEntity) {
        vesselDao.insertVessel(vessel)
    }

    suspend fun deleteVessel(vessel: VesselEntity) {
        vesselDao.deleteVessel(vessel)
        insertNotification(
            type = "INFO",
            title = "Kapal Dihapus oleh Admin",
            message = "Armada '${vessel.name}' beserta data terkaitnya dihapus dari sistem."
        )
    }

    suspend fun setVesselReceiveSos(vesselName: String, receive: Boolean) {
        vesselDao.setReceiveSos(vesselName, receive)
        addSyncLog(
            if (receive) "🔔 $vesselName sekarang menerima SOS antar-kapal."
            else "🔕 $vesselName tidak lagi menerima SOS antar-kapal."
        )
    }

    suspend fun addCheckpointToVessel(vesselName: String, title: String) {
        checkpointDao.insertCheckpoints(listOf(CheckpointEntity(vesselName = vesselName, title = title, status = "PENDING", isDirty = true)))
        if (_isOnline.value) requestSync()
    }

    suspend fun deleteCheckpoint(checkpoint: CheckpointEntity) {
        checkpointDao.deleteCheckpoint(checkpoint)
        insertNotification(
            type = "INFO",
            title = "Checkpoint Dihapus oleh Admin",
            message = "Titik '${checkpoint.title}' di kapal ${checkpoint.vesselName} dihapus dari sistem."
        )
    }

    /**
     * Audit notifikasi spec H3.f — admin/sistem menghapus data.
     */
    suspend fun auditDeletion(scope: String, detail: String) {
        insertNotification(
            type = "INFO",
            title = "Admin Hapus Data — $scope",
            message = detail
        )
    }

    /**
     * Promote / demote role user — spec G.5.
     * Hanya boleh dipanggil dari path Admin.
     */
    suspend fun setUserRole(email: String, newRole: String): Boolean {
        val user = userDao.getUserByEmail(email) ?: return false
        // PIC tidak terikat ke kapal — clear vesselName saat promote ke PIC.
        val updated = when (newRole) {
            "PIC" -> user.copy(
                role = "PIC", vesselName = null, dutyStatus = "ON_DUTY", isApproved = true,
                adminStateDirty = true, adminStateUpdatedAt = TimeSyncManager.getCurrentTimeMillis()
            )
            "ADMIN" -> user.copy(
                role = "ADMIN", vesselName = null, dutyStatus = "ON_DUTY", isApproved = true,
                adminStateDirty = true, adminStateUpdatedAt = TimeSyncManager.getCurrentTimeMillis()
            )
            "PETUGAS" -> user.copy(
                role = "PETUGAS", dutyStatus = "OFF_DUTY",
                adminStateDirty = true, adminStateUpdatedAt = TimeSyncManager.getCurrentTimeMillis()
            )
            else -> return false
        }
        userDao.updateUser(updated)
        insertNotification(
            type = "INFO",
            title = "Role Diubah",
            message = "Akun ${user.fullName} sekarang berperan sebagai $newRole."
        )

        syncUserAdminStateToSupabase(updated, "ROLE_$newRole")
        return true
    }

    suspend fun addVesselDocument(vesselName: String, docName: String, fileSize: String) {
        vesselDocumentDao.insertDocument(VesselDocumentEntity(vesselName = vesselName, docName = docName, fileSize = fileSize))
    }

    suspend fun deleteVesselDocument(doc: VesselDocumentEntity) {
        vesselDocumentDao.deleteDocument(doc)
    }

    // --- SHIFT ROLLOVER ---
    suspend fun rolloverShift(shipName: String, shiftName: String, timeRangeText: String, operatorName: String) {
        // 1. Tandai checkpoint yang masih PENDING sebagai MISSED supaya tercatat statusnya
        //    di Room (sebelum di-reset). Ini juga jadi snapshot bila ada query historis.
        checkpointDao.markPendingAsMissedForVessel(shipName)

        val checkPoints = checkpointDao.getCheckpointsForVessel(shipName)
        val amanCount = checkPoints.count { it.status == "AMAN" }
        val temuanCount = checkPoints.count { it.status == "TEMUAN" }
        val missedCount = checkPoints.count { it.status == "MISSED" }

        val shiftEntity = HistoryShiftEntity(
            dateText = java.text.SimpleDateFormat("dd MMMM yyyy", java.util.Locale("id", "ID")).format(java.util.Date()),
            shipName = shipName,
            shiftName = shiftName,
            timeRangeText = timeRangeText,
            weatherCondition = "Mendung Berawan",
            weatherTemp = 30.2,
            weatherWind = 14.5,
            amanCount = amanCount,
            temuanCount = temuanCount,
            missedCount = missedCount,
            operatorName = operatorName
        )
        historyShiftDao.insertHistoryShift(shiftEntity)

        // 2. Reset semua checkpoint kapal ke PENDING untuk shift baru.
        checkpointDao.resetCheckpointsForVessel(shipName)

        // 3. Notifikasi wrap-up dengan format detail per spec H2.d/H3.d
        insertNotification(
            type = "INFO",
            title = "SHIFT WRAP UP — $shipName",
            message = "$shipName\nStatus Aman = $amanCount\nStatus Temuan = $temuanCount\nStatus Missed = $missedCount"
        )
        if (_isOnline.value) requestSync()
    }

    /**
     * Rollover SEMUA kapal sekaligus — dipanggil saat batas shift (06/12/18) atau manual.
     * Hasilnya satu notif "SHIFT WRAP UP GLOBAL" yang berisi breakdown per kapal,
     * sesuai requirement PIC/ADMIN H2.d & H3.d.
     */
    suspend fun rolloverAllVessels(shiftName: String, timeRangeText: String, operatorName: String) {
        val vessels = vesselDao.getAllVessels()
        if (vessels.isEmpty()) return
        val summary = StringBuilder()
        for (v in vessels) {
            checkpointDao.markPendingAsMissedForVessel(v.name)
            val cps = checkpointDao.getCheckpointsForVessel(v.name)
            val aman = cps.count { it.status == "AMAN" }
            val temuan = cps.count { it.status == "TEMUAN" }
            val missed = cps.count { it.status == "MISSED" }
            historyShiftDao.insertHistoryShift(
                HistoryShiftEntity(
                    dateText = java.text.SimpleDateFormat("dd MMMM yyyy", java.util.Locale("id", "ID")).format(java.util.Date()),
                    shipName = v.name,
                    shiftName = shiftName,
                    timeRangeText = timeRangeText,
                    weatherCondition = "Mendung Berawan",
                    weatherTemp = 30.2,
                    weatherWind = 14.5,
                    amanCount = aman,
                    temuanCount = temuan,
                    missedCount = missed,
                    operatorName = operatorName
                )
            )
            checkpointDao.resetCheckpointsForVessel(v.name)
            if (summary.isNotEmpty()) summary.append("\n\n")
            summary.append("${v.name}\nStatus Aman = $aman\nStatus Temuan = $temuan\nStatus Missed = $missed")
        }
        insertNotification(
            type = "INFO",
            title = "SHIFT WRAP UP — $shiftName ($timeRangeText)",
            message = summary.toString()
        )
        // Notif "shift baru dimulai" untuk petugas (H1.a)
        insertNotification(
            type = "INFO",
            title = "Shift Baru Dimulai",
            message = "Shift $shiftName ($timeRangeText) telah dimulai. Laporan shift sebelumnya disimpan di Riwayat."
        )
        if (_isOnline.value) requestSync()
    }

    // SOS Alerts
    fun getSosAlertsFlow(): Flow<List<SosAlertEntity>> = sosAlertDao.getSosAlertsFlow()

    suspend fun triggerSosAlert(lat: Double, lon: Double) {
        val ntpTime = TimeSyncManager.getCurrentTimeMillis()
        val user = _currentUser.value
        val sender = user?.fullName ?: "Petugas Patroli"
        // Pakai kapal yang ditugaskan ke petugas; fallback ke MT SINDANG hanya bila benar-benar
        // tidak ada assignment (kasus ADMIN/PIC trigger sebagai dummy).
        val vesselName = user?.vesselName ?: "MT SINDANG"

        val sos = SosAlertEntity(
            senderName = sender,
            timestamp = ntpTime,
            latitude = lat,
            longitude = lon,
            vesselName = vesselName,
            isResolved = false
        )
        sosAlertDao.insertSosAlert(sos)

        // Push ke system tray + bunyikan sirine + getar (Task 8.3: system tray only, no insertNotification for SOS)
        try {
            com.example.notify.NotificationHelper.showSosAlert(
                context = context,
                senderName = sender,
                vesselName = vesselName,
                lat = lat,
                lon = lon
            )
        } catch (e: Exception) {
            Log.w("PatrolRepository", "NotificationHelper SOS push gagal: ${e.localizedMessage}")
        }
        addSyncLog("🔴 PERINGATAN SOS DIKIRIM dari $vesselName! Menginstruksikan siren instan ke seluruh pengguna aktif.")

        // Task 4.7: Promote SOS to Finding with source=SOS
        try {
            val sosFinding = FindingEntity(
                checkpointId = -1,
                title = "SOS: $sender",
                description = "Darurat SOS dari $sender",
                cause = "SOS Alert",
                followup = "Menunggu respons",
                photoPath = null,
                latitude = lat,
                longitude = lon,
                timestamp = ntpTime,
                isOffline = !_isOnline.value,
                isSynced = false,
                vesselName = vesselName,
                isResolved = false,
                source = "SOS",
                clientId = java.util.UUID.randomUUID().toString(),
                reporterName = sender
            )
            findingDao.insertFinding(sosFinding)
        } catch (e: Exception) {
            Log.w("PatrolRepository", "Gagal insert SOS sebagai finding: ${e.localizedMessage}")
        }

        // Sync to Supabase table `sos_alerts`
        val supabase = com.example.data.remote.SupabaseClient.api
        if (supabase != null) {
            repositoryScope.launch {
                try {
                    supabase!!.insert("sos_alerts", mapSosAlertToSupabase(sos))
                    addSyncLog("☁️ Supabase Cloud: SOS Alert berhasil terpancar ke database pusat!")
                } catch (e: Exception) {
                    Log.e("PatrolRepository", "Supabase SOS insert failed", e)
                    addSyncLog("⚠️ Gagal sync alarm SOS ke cloud: ${e.localizedMessage}")
                }
            }
        }
    }

    suspend fun clearAllSos() {
        sosAlertDao.clearSosAlerts()
    }

    // Notifications
    fun getNotificationsFlow(): Flow<List<NotificationEntity>> = notificationDao.getNotificationsFlow()
    fun getUnreadNotificationsCountFlow(): Flow<Int> = notificationDao.getUnreadCountFlow()

    suspend fun insertNotification(type: String, title: String, message: String) {
        // Task 8.2: Notification allowlist check
        if (!NotificationAllowlist.isAllowed(type)) return

        val n = NotificationEntity(
            type = type,
            title = title,
            message = message,
            timestamp = TimeSyncManager.getCurrentTimeMillis()
        )
        notificationDao.insertNotification(n)

        // Task 8.5: Trim oldest notifications to keep max 200
        notificationDao.trimOldest(200)

        // Push ke system tray Android (NotificationManager) — bersifat best-effort,
        // tidak menggagalkan flow kalau permission/channel error. SOS sudah dihandle
        // langsung di triggerSosAlert() supaya pakai channel HIGH + sirine alarm,
        // jadi di sini kita hanya tangani TEMUAN dan SHIFT.
        try {
            when (type) {
                "TEMUAN" -> com.example.notify.NotificationHelper.showTemuan(context, title, message)
                "PENDING", "INFO" -> com.example.notify.NotificationHelper.showShift(context, title, message)
                // SOS tidak di-push di sini agar tidak duplikat (sudah di triggerSosAlert)
            }
        } catch (e: Exception) {
            Log.w("PatrolRepository", "Push system-tray notif gagal: ${e.localizedMessage}")
        }

        // Push notify to Supabase table `notifications` if online
        val supabase = com.example.data.remote.SupabaseClient.api
        if (supabase != null && _isOnline.value) {
            repositoryScope.launch {
                try {
                    supabase!!.insert("notifications", mapNotificationToSupabase(n))
                } catch (e: Exception) {
                    Log.w("PatrolRepository", "Failed saving notification on Supabase: ${e.localizedMessage}")
                }
            }
        }
    }

    suspend fun markNotificationsAsRead() {
        notificationDao.markAllAsRead()
    }

    suspend fun clearAllHistoryAndLogs() {
        val findingsCount = findingDao.getAllFindings().size
        val sosCount = sosAlertDao.getAllSos().size
        findingDao.clearAllFindings()
        notificationDao.clearNotifications()
        sosAlertDao.clearSosAlerts()
        addSyncLog("Semua riwayat pengawasan dan log sinkronisasi berhasil dikosongkan.")
        // Audit deletion (spec H3.f)
        auditDeletion(
            "Riwayat & Temuan",
            "Admin menghapus $findingsCount laporan temuan, $sosCount SOS alert, dan seluruh log notifikasi."
        )

        // Delete historic tables in Supabase if online
        val supabase = com.example.data.remote.SupabaseClient.api
        if (supabase != null && _isOnline.value) {
            repositoryScope.launch {
                try {
                    supabase!!.delete("findings", filters = emptyMap())
                    supabase!!.delete("notifications", filters = emptyMap())
                    supabase!!.delete("sos_alerts", filters = emptyMap())
                    addSyncLog("✓ Riwayat cloud Supabase juga telah dikosongkan!")
                } catch (e: Exception) {
                    Log.e("PatrolRepository", "Supabase remote delete error", e)
                }
            }
        }
    }

    fun getFindingsFlow(): Flow<List<FindingEntity>> = findingDao.getFindingsFlow()

    // =====================================================================
    // INBOX POLLING — inter-device alerts via Supabase.
    // Saat user login, polling fetch baris baru di tabel sos_alerts/findings
    // yang id-nya lebih besar dari watermark terakhir. Setiap baris baru yang
    // bukan dibuat oleh user sendiri akan men-trigger NotificationHelper untuk
    // menampilkan sirine/popup di device penerima. Polling stop saat logout.
    // =====================================================================

    fun startInboxPolling() {
        if (inboxPollJob?.isActive == true) return
        if (!com.example.data.remote.SupabaseClient.isConfigured) {
            Log.i("PatrolRepository", "Inbox polling dilewati — Supabase belum dikonfigurasi.")
            return
        }
        // Inisialisasi watermark dari Room supaya hanya event LEBIH BARU yang notif.
        repositoryScope.launch {
            val maxSos = sosAlertDao.getMaxSosId() ?: 0
            val maxFinding = findingDao.getMaxFindingId() ?: 0
            if (inboxPrefs.getInt("watermark_sos", -1) < 0) {
                inboxPrefs.edit().putInt("watermark_sos", maxSos).apply()
            }
            if (inboxPrefs.getInt("watermark_finding", -1) < 0) {
                inboxPrefs.edit().putInt("watermark_finding", maxFinding).apply()
            }
        }
        inboxPollJob = repositoryScope.launch {
            while (true) {
                try {
                    if (_isOnline.value && _currentUser.value != null) {
                        pollInboxOnce()
                    }
                } catch (e: Exception) {
                    Log.w("PatrolRepository", "Inbox polling error: ${e.localizedMessage}")
                }
                delay(inboxIntervalMs)
            }
        }
    }

    fun stopInboxPolling() {
        inboxPollJob?.cancel()
        inboxPollJob = null
    }

    private suspend fun pollInboxOnce() {
        val api = com.example.data.remote.SupabaseClient.api ?: return
        val me = _currentUser.value ?: return
        val watermarkSos = inboxPrefs.getInt("watermark_sos", 0)
        val watermarkFinding = inboxPrefs.getInt("watermark_finding", 0)

        // ---- SOS baru ----
        try {
            val rows = api.query(
                "sos_alerts",
                select = "*",
                filters = mapOf(
                    "id" to "gt.$watermarkSos",
                    "order" to "id.asc",
                    "limit" to "20"
                )
            )
            var maxSeen = watermarkSos
            for (row in rows) {
                val rowId = (row["id"] as? Number)?.toInt() ?: continue
                maxSeen = maxOf(maxSeen, rowId)
                val sender = row["senderName"] as? String ?: continue
                val rowVessel = row["vesselName"] as? String ?: continue
                val lat = (row["latitude"] as? Number)?.toDouble() ?: 0.0
                val lon = (row["longitude"] as? Number)?.toDouble() ?: 0.0
                // Penerima: petugas di kapal yg sama, atau ADMIN/PIC selalu menerima.
                // Untuk PETUGAS antar-kapal yang ingin diam-diam, cek receiveSos kapalnya.
                val myVesselRecord = me.vesselName?.let { vesselDao.getVesselByName(it) }
                val sameVessel = me.vesselName == rowVessel
                val isRecipient = when (me.role) {
                    "ADMIN", "PIC" -> true
                    "PETUGAS" -> sameVessel || (myVesselRecord?.receiveSos == true)
                    else -> false
                }
                val isFromMe = me.fullName == sender
                if (isRecipient && !isFromMe) {
                    com.example.notify.NotificationHelper.showSosAlert(
                        context, sender, rowVessel, lat, lon, sosId = rowId
                    )
                    insertNotification(
                        type = "SOS",
                        title = "⚠️ SOS DARI $sender",
                        message = "SOS di $rowVessel — Lokasi %.5f, %.5f".format(lat, lon)
                    )
                }
            }
            if (maxSeen > watermarkSos) {
                inboxPrefs.edit().putInt("watermark_sos", maxSeen).apply()
            }
        } catch (e: Exception) {
            Log.w("PatrolRepository", "Poll SOS error: ${e.localizedMessage}")
        }

        // ---- Temuan baru (PETUGAS hanya kapalnya; PIC/ADMIN semua kapal) ----
        try {
            val findingRows = api.query(
                "findings",
                select = "*",
                filters = mapOf(
                    "id" to "gt.$watermarkFinding",
                    "order" to "id.asc",
                    "limit" to "20"
                )
            )
            var maxF = watermarkFinding
            for (row in findingRows) {
                val rowId = (row["id"] as? Number)?.toInt() ?: continue
                maxF = maxOf(maxF, rowId)
                val rowVessel = row["vesselName"] as? String ?: "MT SINDANG"
                val title = row["title"] as? String ?: "Temuan baru"
                val source = row["source"] as? String ?: "PATROL"
                val isRecipient = when (me.role) {
                    "ADMIN", "PIC" -> true
                    "PETUGAS" -> me.vesselName == rowVessel
                    else -> false
                }
                if (isRecipient && source != "SOS") {
                    com.example.notify.NotificationHelper.showTemuan(
                        context,
                        title = "Temuan Baru di $rowVessel",
                        body = title,
                        findingId = rowId
                    )
                }
            }
            if (maxF > watermarkFinding) {
                inboxPrefs.edit().putInt("watermark_finding", maxF).apply()
            }
        } catch (e: Exception) {
            Log.w("PatrolRepository", "Poll findings error: ${e.localizedMessage}")
        }
    }

    // --- Phase 5: Finding Close & Update Workflow ---

    suspend fun closeFinding(findingId: Int, notes: String, operatorName: String): Boolean {
        val finding = findingDao.getFindingById(findingId) ?: return false
        if (finding.isResolved) return false // Guard: already closed
        val updated = finding.copy(isResolved = true, pIcNotes = notes, isSynced = false)
        findingDao.updateFinding(updated)
        // Insert close update
        val updateEntity = FindingUpdateEntity(
            clientId = java.util.UUID.randomUUID().toString(),
            findingClientId = finding.clientId ?: "",
            text = notes,
            operatorName = operatorName,
            timestamp = TimeSyncManager.getCurrentTimeMillis(),
            isCloseAction = true,
            isSynced = false
        )
        db.findingUpdateDao().insert(updateEntity)
        insertNotification(type = "FINDING_UPDATE", title = "Temuan Ditutup", message = "Temuan '${finding.title}' ditutup oleh $operatorName.")
        if (_isOnline.value) requestSync()
        return true
    }

    suspend fun addFindingUpdate(findingClientId: String, text: String, operatorName: String, photoPath: String?) {
        val updateEntity = FindingUpdateEntity(
            clientId = java.util.UUID.randomUUID().toString(),
            findingClientId = findingClientId,
            text = text,
            photoPath = photoPath,
            operatorName = operatorName,
            timestamp = TimeSyncManager.getCurrentTimeMillis(),
            isCloseAction = false,
            isSynced = false
        )
        db.findingUpdateDao().insert(updateEntity)
        insertNotification(type = "FINDING_UPDATE", title = "Update Temuan", message = "Update baru ditambahkan oleh $operatorName.")
        if (_isOnline.value) requestSync()
    }

    fun getFindingUpdatesFlow(): Flow<List<FindingUpdateEntity>> {
        return db.findingUpdateDao().getUpdatesForFinding("")
    }
}
