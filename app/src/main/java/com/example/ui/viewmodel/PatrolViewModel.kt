package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.auth.AuthAccessPolicy
import com.example.data.local.*
import com.example.data.remote.SessionStore
import com.example.data.repository.PatrolRepository
import com.example.data.time.TimeSyncManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

data class FindingUpdate(
    val checkpointId: Int,
    val text: String,
    val status: String,
    val timestamp: Long,
    val operatorName: String
)

class PatrolViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = PatrolRepository(application)

    // New Detail Support State Variables & Models
    val selectedCheckpointForDetail = MutableStateFlow<CheckpointEntity?>(null)
    
    private val _findingUpdates = MutableStateFlow<List<FindingUpdate>>(emptyList())
    val findingUpdates: StateFlow<List<FindingUpdate>> = _findingUpdates

    // Weather states for selected checkpoint report details
    val weatherLoading = MutableStateFlow(false)
    val weatherCondition = MutableStateFlow("")
    val weatherTemp = MutableStateFlow("")
    val weatherWind = MutableStateFlow("")
    
    // Auth States
    val currentUser: StateFlow<UserEntity?> = repository.currentUser
    
    // Online / Sync States
    val isOnline: StateFlow<Boolean> = repository.isOnline
    val isSyncing: StateFlow<Boolean> = repository.isSyncing
    val syncLogs: StateFlow<List<String>> = repository.syncLogs
    val isNtpSynced: StateFlow<Boolean> = TimeSyncManager.isNtpSynced
    
    // Search Query
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    // Active vessel selection (Admin can switch, Petugas will adapt)
    val activeVesselName = MutableStateFlow("MT SINDANG")

    // Admin & Management list StateFlows
    val allUsers: StateFlow<List<UserEntity>> = repository.getAllUsersFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allVessels: StateFlow<List<VesselEntity>> = repository.getAllVesselsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allHistoryShifts: StateFlow<List<HistoryShiftEntity>> = repository.getAllHistoryShiftsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Checkpoints Flow filtered dynamically by activeVesselName and searchQuery
    val checkpoints: StateFlow<List<CheckpointEntity>> = repository.getCheckpointsFlow()
        .combine(activeVesselName) { list, vessel ->
            list.filter { it.vesselName == vessel }
        }
        .combine(_searchQuery) { list, query ->
            if (query.isBlank()) list
            else list.filter { it.title.contains(query, ignoreCase = true) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Historical Findings filtered by role or vessel!
    val findings: StateFlow<List<FindingEntity>> = repository.getFindingsFlow()
        .combine(currentUser) { list, user ->
            if (user == null) emptyList()
            else if (user.role == "ADMIN" || user.role == "PIC") list // Admin/PIC see all findings
            else list.filter { it.vesselName == user.vesselName } // Petugas sees only their own vessel's findings
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Task 4.2: Open/Closed findings flows
    val openFindings: StateFlow<List<FindingEntity>> = findings
        .map { list -> list.filter { !it.isResolved } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val closedFindings: StateFlow<List<FindingEntity>> = findings
        .map { list -> list.filter { it.isResolved } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val openFindingsCount: StateFlow<Int> = openFindings
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val closedFindingsCount: StateFlow<Int> = closedFindings
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    // Task 4.3: Tab and vessel filter state
    val selectedFindingsTab = MutableStateFlow("OPEN")
    val selectedVesselFilter = MutableStateFlow<String?>(null)

    // Task 4.4: Filtered findings combining tab + vessel filter
    val filteredFindings: StateFlow<List<FindingEntity>> = findings
        .combine(selectedFindingsTab) { list, tab ->
            if (tab == "OPEN") list.filter { !it.isResolved }
            else list.filter { it.isResolved }
        }
        .combine(selectedVesselFilter) { list, vessel ->
            if (vessel == null) list
            else list.filter { it.vesselName == vessel }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Notification states
    val notifications: StateFlow<List<NotificationEntity>> = repository.getNotificationsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        
    val unreadNotificationsCount: StateFlow<Int> = repository.getUnreadNotificationsCountFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    // SOS Alerts state
    val sosAlerts: StateFlow<List<SosAlertEntity>> = repository.getSosAlertsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _activeSos = MutableStateFlow<SosAlertEntity?>(null)
    val activeSos: StateFlow<SosAlertEntity?> = _activeSos

    // Current Shift Duration text — tick hanya saat ada observer aktif (UI visible).
    // Saat tidak ada observer >5 detik, flow berhenti otomatis (WhileSubscribed) sehingga
    // tidak ada wakelock 24/7. Setiap tick recompute dari elapsedRealtime/NTP, jadi
    // akurat walau app sempat di-background atau process di-kill lalu dibuka kembali.
    val remainingShiftText: StateFlow<String> = flow {
        while (true) {
            val totalSecs = repository.computeRemainingShiftSeconds()
            val hours = totalSecs / 3600
            val minutes = (totalSecs % 3600) / 60
            val seconds = totalSecs % 60
            emit(String.format(Locale.getDefault(), "%02d:%02d:%02d", hours, minutes, seconds))
            delay(1000L)
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "03:00:00")

    // Camera Flow variables (Requirement 2)
    val activeCheckpointForCamera = MutableStateFlow<CheckpointEntity?>(null)
    
    // Mode for camera: "AMAN" or "TEMUAN"
    val cameraMode = MutableStateFlow("AMAN")

    // Form inputs for Findings
    val currentFindingDescription = MutableStateFlow("")
    val currentFindingCause = MutableStateFlow("")
    val currentFindingFollowup = MutableStateFlow("")
    val capturedPhotoPath = MutableStateFlow<String?>(null)

    // Lapor Baru states (Requirement 2 & Image 3)
    val laporBaruPhotoPath = MutableStateFlow<String?>(null)
    val laporBaruLocationType = MutableStateFlow("DAFTAR") // "DAFTAR" or "MANUAL"
    val laporBaruSelectedCheckpoint = MutableStateFlow<CheckpointEntity?>(null)
    val laporBaruManualLocation = MutableStateFlow("")
    val laporBaruDesc = MutableStateFlow("")
    val laporBaruCause = MutableStateFlow("")
    val laporBaruFollowup = MutableStateFlow("")

    // User Registration inputs (local state, not in Room repository directly, collected here)
    val regName = MutableStateFlow("")
    val regInstansi = MutableStateFlow("BUJP")
    val regWorkerId = MutableStateFlow("")
    val regEmail = MutableStateFlow("")
    val regPassword = MutableStateFlow("")
    val regPasswordConfirm = MutableStateFlow("")
    val regPhone = MutableStateFlow("")
    val regPhotoPath = MutableStateFlow<String?>(null)

    // Navigation states
    private val _currentScreen = MutableStateFlow("login") // login, register, patrol
    val currentScreen: StateFlow<String> = _currentScreen

    // Notification / Toast Message
    private val _toastMessage = MutableSharedFlow<String>()
    val toastMessage = _toastMessage.asSharedFlow()

    init {
        // Task 2.4: Restore session or show login on startup
        viewModelScope.launch {
            restoreSessionOrShowLogin()
        }

        // Trigger NTP Sync automatically
        viewModelScope.launch {
            TimeSyncManager.syncWithNtpServer()
        }

        // Keep activeVesselName in sync with the logged-in user's assigned vessel (if Petugas)
        viewModelScope.launch {
            repository.currentUser.collect { user ->
                if (user != null && user.vesselName != null) {
                    activeVesselName.value = user.vesselName
                }
            }
        }

        // Periodically check if there is an active SOS in the alerts db and show alert
        viewModelScope.launch {
            repository.getSosAlertsFlow().collect { list ->
                val active = list.firstOrNull { !it.isResolved }
                _activeSos.value = active
            }
        }
        viewModelScope.launch {
            _findingUpdates.value = loadUpdates()
        }
    }

    // Task 2.4: Session restore logic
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
        // If token is expired, try refresh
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

    fun setScreen(screen: String) {
        _currentScreen.value = screen
    }

    private suspend fun saveUpdates(updates: List<FindingUpdate>) {
        withContext(Dispatchers.IO) {
            try {
                val array = org.json.JSONArray()
                for (u in updates) {
                    val obj = org.json.JSONObject()
                    obj.put("checkpointId", u.checkpointId)
                    obj.put("text", u.text)
                    obj.put("status", u.status)
                    obj.put("timestamp", u.timestamp)
                    obj.put("operatorName", u.operatorName)
                    array.put(obj)
                }
                val file = java.io.File(getApplication<Application>().filesDir, "finding_updates.json")
                file.writeText(array.toString())
            } catch (e: Exception) {
                android.util.Log.e("PatrolViewModel", "Error saving updates", e)
            }
        }
    }

    private suspend fun loadUpdates(): List<FindingUpdate> = withContext(Dispatchers.IO) {
        val list = mutableListOf<FindingUpdate>()
        try {
            val file = java.io.File(getApplication<Application>().filesDir, "finding_updates.json")
            if (file.exists()) {
                val content = file.readText()
                val array = org.json.JSONArray(content)
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(
                        FindingUpdate(
                            checkpointId = obj.getInt("checkpointId"),
                            text = obj.getString("text"),
                            status = obj.getString("status"),
                            timestamp = obj.getLong("timestamp"),
                            operatorName = obj.getString("operatorName")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("PatrolViewModel", "Error loading updates", e)
        }
        list
    }

    fun addFindingUpdate(checkpointId: Int, text: String, status: String) {
        val operator = currentUser.value?.fullName ?: "Cipto wele wele"
        val timestamp = System.currentTimeMillis()
        val newUpdate = FindingUpdate(checkpointId, text, status, timestamp, operator)
        val updatedList = _findingUpdates.value.toMutableList().apply { add(newUpdate) }
        _findingUpdates.value = updatedList
        
        viewModelScope.launch {
            saveUpdates(updatedList)
            _toastMessage.emit("Update progress berhasil ditambahkan!")
        }
    }

    fun deleteCheckpointReport(checkpointId: Int) {
        viewModelScope.launch {
            val db = AppDatabase.getDatabase(getApplication())
            val cp = db.checkpointDao().getCheckpointById(checkpointId)
            if (cp != null) {
                val updated = cp.copy(
                    status = "PENDING",
                    timestamp = null,
                    photoPath = null,
                    latitude = null,
                    longitude = null,
                    isOfflineSubmit = false,
                    findingDescription = null,
                    findingCause = null,
                    findingFollowup = null,
                    isDirty = true
                )
                db.checkpointDao().updateCheckpoint(updated)
                _toastMessage.emit("Laporan berhasil dihapus.")
                selectedCheckpointForDetail.value = null
                setScreen("patrol")
            }
        }
    }

    fun openCheckpointDetail(checkpoint: CheckpointEntity) {
        selectedCheckpointForDetail.value = checkpoint
        if (checkpoint.status == "AMAN") {
            fetchWeather(checkpoint.latitude, checkpoint.longitude)
            setScreen("aman_detail")
        } else if (checkpoint.status == "TEMUAN") {
            setScreen("temuan_detail")
        }
    }

    fun fetchWeather(latitude: Double?, longitude: Double?) {
        if (latitude == null || longitude == null) {
            weatherCondition.value = ""
            weatherTemp.value = ""
            weatherWind.value = ""
            return
        }
        
        viewModelScope.launch {
            if (!isOnline.value) {
                weatherCondition.value = ""
                weatherTemp.value = ""
                weatherWind.value = ""
                return@launch
            }
            
            weatherLoading.value = true
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val url = java.net.URL("https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude&current=temperature_2m,wind_speed_10m,weather_code")
                    val conn = url.openConnection() as java.net.HttpURLConnection
                    conn.requestMethod = "GET"
                    conn.connectTimeout = 4000
                    conn.readTimeout = 4000
                    
                    if (conn.responseCode == 200) {
                        val responseText = conn.inputStream.bufferedReader().use { it.readText() }
                        val json = org.json.JSONObject(responseText)
                        val current = json.getJSONObject("current")
                        val temp = current.getDouble("temperature_2m")
                        val wind = current.getDouble("wind_speed_10m")
                        val code = current.getInt("weather_code")
                        
                        val desc = when (code) {
                            0 -> "Cerah"
                            1, 2, 3 -> "Berawan"
                            45, 48 -> "Berkabut"
                            51, 53, 55 -> "Gerimis"
                            61, 63, 65 -> "Hujan"
                            80, 81, 82 -> "Hujan Ringan"
                            95, 96, 99 -> "Badai Petir"
                            else -> "Berawan"
                        }
                        
                        weatherCondition.value = desc
                        weatherTemp.value = String.format("%.1f°C", temp)
                        weatherWind.value = String.format("%.1f k/j", wind)
                    } else {
                        weatherCondition.value = ""
                        weatherTemp.value = ""
                        weatherWind.value = ""
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("PatrolViewModel", "Error fetching weather", e)
                weatherCondition.value = ""
                weatherTemp.value = ""
                weatherWind.value = ""
            } finally {
                weatherLoading.value = false
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun startLocationUpdates() {
        repository.startLocationUpdates()
    }

    fun stopLocationUpdates() {
        repository.stopLocationUpdates()
    }

    fun toggleOnlineStatus() {
        viewModelScope.launch {
            repository.setOnlineStatus(!repository.isOnline.value)
        }
    }

    fun triggerQuickSync() {
        viewModelScope.launch {
            repository.syncLocalDataToServer()
        }
    }

    // Login Action
    fun performLogin(email: String, passcode: String, onError: (String) -> Unit) {
        viewModelScope.launch {
            if (email.isBlank() || passcode.isBlank()) {
                onError("Email dan Password mandatory diisi.")
                return@launch
            }
            val success = repository.loginUser(email, passcode)
            if (success) {
                _toastMessage.emit("Login Berhasil! Selamat bertugas.")
                setScreen("patrol")
            } else {
                onError(repository.consumeLastLoginFailureMessage() ?: "Email atau password salah.")
            }
        }
    }

    fun requestPasswordReset(email: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            if (email.isBlank()) {
                onResult("Masukkan email yang terdaftar.")
                return@launch
            }
            val success = repository.requestPasswordReset(email)
            if (success) {
                onResult("Jika email terdaftar, link reset password akan dikirim.")
            } else {
                onResult("Reset password belum bisa diproses. Cek koneksi atau konfigurasi Supabase.")
            }
        }
    }

    // Register Action
    fun performRegister(onSuccess: () -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            val name = regName.value
            val instansi = regInstansi.value
            val workerId = regWorkerId.value
            val email = regEmail.value
            val pass = regPassword.value
            val confirm = regPasswordConfirm.value
            val phone = regPhone.value

            if (name.isBlank() || email.isBlank() || pass.isBlank() || workerId.isBlank()) {
                onError("Harap isi semua kolom wajib mandatori!")
                return@launch
            }
            if (pass != confirm) {
                onError("Konfirmasi password tidak cocok!")
                return@launch
            }
            when (val policy = com.example.data.utils.PasswordPolicy.validate(pass)) {
                is com.example.data.utils.PasswordPolicy.Result.Invalid -> {
                    onError(policy.message)
                    return@launch
                }
                com.example.data.utils.PasswordPolicy.Result.Ok -> Unit
            }

            val newUser = UserEntity(
                fullName = name,
                instansi = instansi,
                workerId = workerId,
                email = email,
                password = pass,
                phone = phone,
                photoPath = regPhotoPath.value
            )
            val success = repository.registerUser(newUser)
            if (success) {
                _toastMessage.emit(AuthAccessPolicy.REGISTRATION_PENDING_NOTICE)
                onSuccess()
                clearRegistrationForm()
            } else {
                onError("Alamat email sudah terdaftar!")
            }
        }
    }

    private fun clearRegistrationForm() {
        regName.value = ""
        regInstansi.value = "BUJP"
        regWorkerId.value = ""
        regEmail.value = ""
        regPassword.value = ""
        regPasswordConfirm.value = ""
        regPhone.value = ""
        regPhotoPath.value = null
    }

    // Camera launcher
    fun openCameraForCheckpoint(checkpoint: CheckpointEntity, mode: String) {
        activeCheckpointForCamera.value = checkpoint
        cameraMode.value = mode
        // Reset old inputs
        currentFindingDescription.value = ""
        currentFindingCause.value = ""
        currentFindingFollowup.value = ""
        capturedPhotoPath.value = null
    }

    fun closeCamera() {
        activeCheckpointForCamera.value = null
    }

    // Simulate taking photo path
    fun capturePhoto() {
        val checkpoint = activeCheckpointForCamera.value ?: return
        // We will generate a unique filename representing the actual marine deck captured image
        capturedPhotoPath.value = "photo_${checkpoint.id}_${System.currentTimeMillis()}.jpg"
        
        viewModelScope.launch {
            _toastMessage.emit("Foto berhasil diambil!")
        }
    }

    // Submit Aman logic
    fun submitAman() {
        val checkpoint = activeCheckpointForCamera.value ?: return
        viewModelScope.launch {
            // Phase 7: GPS guard
            val gps = getGpsCoordinates()
            if (gps == null) {
                _toastMessage.emit("GPS diperlukan untuk mengirim laporan. Pastikan lokasi aktif.")
                return@launch
            }

            repository.saveAmanCheck(
                checkpointId = checkpoint.id,
                photoPath = capturedPhotoPath.value ?: "simulated_aman_patrol.jpg",
                latitude = gps.first,
                longitude = gps.second
            )

            _toastMessage.emit("Titik '${checkpoint.title}' dilaporkan AMAN successfully.")
            closeCamera()
        }
    }

    // Submit Temuan logic
    fun submitTemuan() {
        val checkpoint = activeCheckpointForCamera.value ?: return
        val desc = currentFindingDescription.value
        val cause = currentFindingCause.value
        val followup = currentFindingFollowup.value

        if (desc.isBlank() || cause.isBlank() || followup.isBlank()) {
            viewModelScope.launch {
                _toastMessage.emit("Formulir investigasi mandatori wajib diisi!")
            }
            return
        }

        viewModelScope.launch {
            // Phase 7: GPS guard
            val gps = getGpsCoordinates()
            if (gps == null) {
                _toastMessage.emit("GPS diperlukan untuk mengirim laporan. Pastikan lokasi aktif.")
                return@launch
            }

            repository.saveTemuanCheck(
                checkpointId = checkpoint.id,
                description = desc,
                cause = cause,
                followup = followup,
                photoPath = capturedPhotoPath.value ?: "simulated_temuan_patrol.jpg",
                latitude = gps.first,
                longitude = gps.second
            )

            _toastMessage.emit("Laporan TEMUAN di '${checkpoint.title}' berhasil disimpan!")
            closeCamera()
        }
    }

    // Trigger SOS Siren Emergency
    fun triggerSos() {
        viewModelScope.launch {
            // Phase 7: GPS guard
            val gps = getGpsCoordinates()
            if (gps == null) {
                _toastMessage.emit("GPS diperlukan untuk mengirim laporan. Pastikan lokasi aktif.")
                return@launch
            }
            repository.triggerSosAlert(gps.first, gps.second)
            _toastMessage.emit("🔴 SOS TERPANGGIL! Alarm siren aktif dan PIC pusat disiagakan.")
        }
    }

    fun dismissSos(sosId: Int) {
        viewModelScope.launch {
            val db = AppDatabase.getDatabase(getApplication())
            db.sosAlertDao().resolveSosAlert(sosId)
            _activeSos.value = null
            _toastMessage.emit("Alarm SOS berhasil diredakan.")
        }
    }

    fun resetPatrolRound() {
        viewModelScope.launch {
            repository.resetPatrol()
            _toastMessage.emit("Putaran Patroli telah direset!")
        }
    }

    fun markNotificationsAsRead() {
        viewModelScope.launch {
            repository.markNotificationsAsRead()
        }
    }

    fun clearAllLogs() {
        viewModelScope.launch {
            repository.clearAllHistoryAndLogs()
            _toastMessage.emit("Seluruh log sinkronisasi dan riwayat patroli dihapus.")
        }
    }

    fun openFindingDetail(finding: FindingEntity) {
        viewModelScope.launch {
            val list = checkpoints.value
            val cp = list.find { it.id == finding.checkpointId }
                ?: CheckpointEntity(
                    id = finding.checkpointId,
                    title = finding.title,
                    status = "TEMUAN",
                    timestamp = finding.timestamp,
                    photoPath = finding.photoPath,
                    latitude = finding.latitude,
                    longitude = finding.longitude,
                    isOfflineSubmit = finding.isOffline,
                    findingDescription = finding.description,
                    findingCause = finding.cause,
                    findingFollowup = finding.followup
                )
            selectedCheckpointForDetail.value = cp
            setScreen("temuan_detail")
        }
    }

    fun submitLaporBaru() {
        val locType = laporBaruLocationType.value
        val cp = laporBaruSelectedCheckpoint.value
        val manualLoc = laporBaruManualLocation.value
        val desc = laporBaruDesc.value
        val cause = laporBaruCause.value
        val followup = laporBaruFollowup.value
        
        val title = if (locType == "DAFTAR") {
            if (cp == null) {
                viewModelScope.launch { _toastMessage.emit("Pilih lokasi checkpoint dari daftar!") }
                return
            }
            cp.title
        } else {
            if (manualLoc.isBlank()) {
                viewModelScope.launch { _toastMessage.emit("Masukkan nama lokasi manual!") }
                return
            }
            manualLoc
        }

        if (desc.isBlank()) {
            viewModelScope.launch { _toastMessage.emit("Deskripsi temuan wajib diisi!") }
            return
        }
        if (cause.isBlank()) {
            viewModelScope.launch { _toastMessage.emit("Penyebab kejadian wajib diisi!") }
            return
        }
        if (followup.isBlank()) {
            viewModelScope.launch { _toastMessage.emit("Tindak lanjut awal wajib diisi!") }
            return
        }

        viewModelScope.launch {
            val ntpTime = TimeSyncManager.getCurrentTimeMillis()
            val finalPhotoPath = laporBaruPhotoPath.value // Optional
            // Phase 7: GPS guard
            val gps = getGpsCoordinates()
            if (gps == null) {
                _toastMessage.emit("GPS diperlukan untuk mengirim laporan. Pastikan lokasi aktif.")
                return@launch
            }
            
            val finding = FindingEntity(
                checkpointId = cp?.id ?: -1,
                title = title,
                description = desc,
                cause = cause,
                followup = followup,
                photoPath = finalPhotoPath,
                latitude = gps.first,
                longitude = gps.second,
                timestamp = ntpTime,
                isOffline = !isOnline.value,
                vesselName = currentUser.value?.vesselName ?: "MT SINDANG",
                source = "LAPOR_BARU",
                reporterName = currentUser.value?.fullName,
                clientId = java.util.UUID.randomUUID().toString()
            )

            repository.insertCustomFinding(finding)
            
            // Clean up States
            laporBaruPhotoPath.value = null
            laporBaruLocationType.value = "DAFTAR"
            laporBaruSelectedCheckpoint.value = null
            laporBaruManualLocation.value = ""
            laporBaruDesc.value = ""
            laporBaruCause.value = ""
            laporBaruFollowup.value = ""

            _toastMessage.emit("Laporan Baru '$title' disimpan successfully.")
            setScreen("patrol")
        }
    }

    fun toggleTheme() {
        com.example.ui.theme.AppThemeState.isDark = !com.example.ui.theme.AppThemeState.isDark
    }

    fun updateUserProfile(fullName: String, phone: String, instansi: String, workerId: String) {
        viewModelScope.launch {
            val success = repository.updateUserProfile(fullName, phone, instansi, workerId)
            if (success) {
                _toastMessage.emit("Profil berhasil diperbarui!")
            } else {
                _toastMessage.emit("Gagal memperbarui profil!")
            }
        }
    }

    fun logout() {
        // Task 2.5: Clear session, current user, and navigate to login
        val sessionStore = SessionStore.getInstance(getApplication())
        sessionStore.clear()
        repository.stopInboxPolling()
        repository.clearCurrentUser()
        setScreen("login")
    }

    // --- ADMIN ACTIONS ---
    fun approveUser(email: String) {
        viewModelScope.launch {
            repository.approveUser(email)
            _toastMessage.emit("Anggota berhasil disetujui (OFF DUTY).")
        }
    }

    fun declineUser(email: String) {
        viewModelScope.launch {
            repository.declineUser(email)
            _toastMessage.emit("Pendaftaran Anggota ditolak.")
        }
    }

    fun assignUserToVessel(email: String, vessel: String) {
        viewModelScope.launch {
            repository.assignUserToVessel(email, vessel)
            _toastMessage.emit("Petugas berhasil ditugaskan ke $vessel.")
        }
    }

    fun unassignUserFromVessel(email: String) {
        viewModelScope.launch {
            repository.unassignUserFromVessel(email)
            _toastMessage.emit("Penugasan petugas dicabut.")
        }
    }

    /**
     * Admin set role user — spec G.5 PIC creation.
     * newRole: "PIC" | "ADMIN" | "PETUGAS"
     */
    fun setUserRole(email: String, newRole: String) {
        viewModelScope.launch {
            val ok = repository.setUserRole(email, newRole)
            _toastMessage.emit(
                if (ok) "Role user diubah menjadi $newRole."
                else "Gagal mengubah role user."
            )
        }
    }

    fun addVessel(name: String, type: String = "Crude Oil Product Cargo Carrier") {
        viewModelScope.launch {
            repository.addVessel(VesselEntity(name = name, type = type))
            _toastMessage.emit("Kapal $name berhasil ditambahkan.")
        }
    }

    fun updateVessel(vessel: VesselEntity) {
        viewModelScope.launch {
            repository.updateVessel(vessel)
            _toastMessage.emit("Data Kapal diperbarui.")
        }
    }

    fun deleteVessel(vessel: VesselEntity) {
        viewModelScope.launch {
            repository.deleteVessel(vessel)
            _toastMessage.emit("Kapal berhasil dihapus.")
        }
    }

    fun setVesselReceiveSos(vesselName: String, receive: Boolean) {
        viewModelScope.launch {
            repository.setVesselReceiveSos(vesselName, receive)
            _toastMessage.emit(
                if (receive) "Kapal '$vesselName' kini menerima SOS antar-kapal."
                else "Kapal '$vesselName' dibisukan dari SOS antar-kapal."
            )
        }
    }

    fun addCheckpointToVessel(vesselName: String, title: String) {
        viewModelScope.launch {
            repository.addCheckpointToVessel(vesselName, title)
            _toastMessage.emit("Titik Checkpoint berhasil ditambahkan.")
        }
    }

    fun deleteCheckpoint(checkpoint: CheckpointEntity) {
        viewModelScope.launch {
            repository.deleteCheckpoint(checkpoint)
            _toastMessage.emit("Titik Checkpoint dihapus.")
        }
    }

    fun addVesselDocument(vesselName: String, docName: String, fileSize: String) {
        viewModelScope.launch {
            repository.addVesselDocument(vesselName, docName, fileSize)
            _toastMessage.emit("Dokumen $docName berhasil diunggah.")
        }
    }

    fun deleteVesselDocument(doc: VesselDocumentEntity) {
        viewModelScope.launch {
            repository.deleteVesselDocument(doc)
            _toastMessage.emit("Dokumen dihapus.")
        }
    }

    fun getDocumentsFlow(vesselName: String): kotlinx.coroutines.flow.Flow<List<VesselDocumentEntity>> {
        return repository.vesselDocumentDao.getDocumentsFlow(vesselName)
    }

    fun rolloverActiveShift(vesselName: String) {
        viewModelScope.launch {
            val user = currentUser.value
            val operator = user?.fullName ?: "Petugas Patroli"
            val num = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
                in 6..11 -> "Shift 1"
                in 12..17 -> "Shift 2"
                else -> "Shift 3"
            }
            val range = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
                in 6..11 -> "06.00 – 12.00"
                in 12..17 -> "12.00 – 18.00"
                else -> "18.00 – 06.00"
            }
            repository.rolloverShift(vesselName, num, range, operator)
            _toastMessage.emit("Shift telah diselesaikan & laporan diarsipkan!")
        }
    }

    /**
     * Edit 5W1H untuk temuan yang sudah disubmit (D.4).
     * Hanya field bisnis: What (description), Why (cause), How (followup).
     * Update juga ke FindingEntity yang terkait — tidak hanya CheckpointEntity.
     */
    fun updateFinding5W1H(checkpointId: Int, what: String, why: String, how: String) {
        viewModelScope.launch {
            repository.updateFinding5W1H(checkpointId, what, why, how)
            _toastMessage.emit("Detail 5W1H berhasil diperbarui.")
            // Refresh selected detail
            val db = AppDatabase.getDatabase(getApplication())
            val refreshed = db.checkpointDao().getCheckpointById(checkpointId)
            if (refreshed != null) selectedCheckpointForDetail.value = refreshed
        }
    }

    // --- PIC ACTIONS ---
    fun closeFinding(findingId: Int, notes: String) {
        viewModelScope.launch {
            val operator = currentUser.value?.fullName ?: "Unknown"
            val success = repository.closeFinding(findingId, notes, operator)
            if (success) {
                _toastMessage.emit("Temuan berhasil ditutup!")
            } else {
                _toastMessage.emit("Gagal menutup temuan (mungkin sudah ditutup).")
            }
        }
    }

    fun addFindingUpdateFromDialog(findingClientId: String, text: String, photoPath: String?) {
        viewModelScope.launch {
            val operator = currentUser.value?.fullName ?: "Unknown"
            repository.addFindingUpdate(findingClientId, text, operator, photoPath)
            _toastMessage.emit("Update berhasil ditambahkan!")
        }
    }

    // --- Phase 6: Camera & Photo Documentation ---
    fun appendPhotoToCheckpoint(checkpointId: Int, photoPath: String) {
        viewModelScope.launch {
            val db = AppDatabase.getDatabase(getApplication())
            val cp = db.checkpointDao().getCheckpointById(checkpointId) ?: return@launch
            val updatedJson = com.example.data.utils.PhotoPathsHelper.appendPhoto(cp.photoPathsJson, photoPath)
            db.checkpointDao().updateCheckpoint(cp.copy(photoPathsJson = updatedJson, isDirty = true))
            // Refresh detail
            selectedCheckpointForDetail.value = cp.copy(photoPathsJson = updatedJson)
            _toastMessage.emit("Foto dokumentasi berhasil ditambahkan!")
            // Create thumbnail
            withContext(Dispatchers.IO) {
                com.example.data.utils.ImageUtils.createThumbnail(getApplication(), photoPath)
            }
        }
    }

    fun addPhotoToFinding(findingClientId: String, photoPath: String) {
        viewModelScope.launch {
            val operator = currentUser.value?.fullName ?: "Petugas"
            repository.addFindingUpdate(findingClientId, "Dokumentasi foto ditambahkan", operator, photoPath)
            _toastMessage.emit("Foto dokumentasi temuan berhasil disimpan!")
        }
    }

    fun canAddPhoto(checkpointId: Int): Boolean {
        val cp = selectedCheckpointForDetail.value ?: return false
        return com.example.data.utils.PhotoPathsHelper.photoCount(cp.photoPathsJson) < 10
    }

    // --- Phase 7: GPS Enforcement ---
    private fun getGpsCoordinates(): Pair<Double, Double>? {
        val fix = repository.locationProvider.getCurrentFix() ?: return null
        return Pair(fix.latitude, fix.longitude)
    }
}
