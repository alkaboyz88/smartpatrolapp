package com.example.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import com.example.R
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.*
import com.example.ui.theme.*
import com.example.ui.viewmodel.PatrolViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PatrolDashboardScreen(
    viewModel: PatrolViewModel,
    modifier: Modifier = Modifier
) {
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val isNtpSynced by viewModel.isNtpSynced.collectAsStateWithLifecycle()
    val remainingShiftText by viewModel.remainingShiftText.collectAsStateWithLifecycle()
    val unreadNotifCount by viewModel.unreadNotificationsCount.collectAsStateWithLifecycle()
    val activeSos by viewModel.activeSos.collectAsStateWithLifecycle()

    val isAdmin = currentUser?.role == "ADMIN"

    // Screen local navigation tabs: "PATROLI", "TEMUAN", "RIWAYAT", "NOTIF"
    var activeSubTab by remember(isAdmin) { mutableStateOf(if (isAdmin) "REPORT" else "PATROLI") }
    
    // Top Bar Local tab state: "CHECKPOINT" vs "INFO"
    var topTabState by remember { mutableStateOf("CHECKPOINT") }

    var activeHistoryShiftDetail by remember { mutableStateOf<HistoryShift?>(null) }

    val context = LocalContext.current
    val thumbnailScope = rememberCoroutineScope()
    
    // Native Camera Launcher variables (Requirement 2)
    var targetPhotoFile by remember { mutableStateOf<java.io.File?>(null) }
    var targetCheckpointForPhoto by remember { mutableStateOf<CheckpointEntity?>(null) }
    var cameraIntentMode by remember { mutableStateOf("AMAN") } // "AMAN" or "TEMUAN"

    val cameraLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            val file = targetPhotoFile
            val checkpoint = targetCheckpointForPhoto
            if (file != null && checkpoint != null) {
                val absolutePath = file.absolutePath
                viewModel.capturedPhotoPath.value = absolutePath
                
                // Pre-generate the compressed thumbnail (Requirement 3)
                thumbnailScope.launch {
                    com.example.data.utils.ImageUtils.createThumbnail(context, absolutePath)
                }
                
                if (cameraIntentMode == "AMAN") {
                    // Update state and immediately save as Aman
                    viewModel.activeCheckpointForCamera.value = checkpoint
                    viewModel.submitAman()
                } else {
                    // Temuan: Set state so that FindingsFormScreen is displayed via MainActivity router!
                    viewModel.activeCheckpointForCamera.value = checkpoint
                    viewModel.cameraMode.value = "TEMUAN"
                }
            }
        }
    }

    val triggerNativeCamera: (CheckpointEntity, String) -> Unit = { checkpoint, mode ->
        try {
            val photoFile = java.io.File(
                context.cacheDir,
                "checkpoint_${checkpoint.id}_${System.currentTimeMillis()}.jpg"
            )
            targetPhotoFile = photoFile
            targetCheckpointForPhoto = checkpoint
            cameraIntentMode = mode
            
            val authority = "${context.packageName}.fileprovider"
            val photoUri = androidx.core.content.FileProvider.getUriForFile(context, authority, photoFile)
            
            cameraLauncher.launch(photoUri)
        } catch (e: Exception) {
            android.util.Log.e("PatrolDashboardScreen", "Gagal membuka kamera native", e)
            android.widget.Toast.makeText(context, "Kamera tidak dapat diakses", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    val gradientBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF030D1B),
            Color(0xFF061224)
        )
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(gradientBrush)
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            bottomBar = {
                // High fidelity Cyberpunk bottom navigation (Image 3)
                BottomNavBar(
                    activeTab = activeSubTab,
                    onTabSelected = { 
                        activeSubTab = it 
                        if (it == "NOTIF") {
                            viewModel.markNotificationsAsRead()
                        }
                    },
                    badgeCount = unreadNotifCount,
                    isAdmin = isAdmin
                )
            },
            containerColor = Color.Transparent
        ) { innerPadding ->
            
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                ) {
                    // Flashing Active SOS Warning Overlay (Requirement 5)
                    activeSos?.let { sos ->
                        EmergencySosBanner(sos = sos, onDismiss = { viewModel.dismissSos(sos.id) })
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Custom Header Area (Image 3)
                    DashboardHeader(
                        viewModel = viewModel,
                        isOnline = isOnline,
                        onLogout = { 
                            viewModel.logout()
                            viewModel.setScreen("login")
                        }
                    )

                if (activeSubTab == "PATROLI") {
                    Spacer(modifier = Modifier.height(16.dp))

                    // CHECKPOINT vs INFO top selector tab (Image 3 style)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF081426))
                            .padding(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (topTabState == "CHECKPOINT") Color(0xFF162D4D) else Color.Transparent)
                                .clickable { topTabState = "CHECKPOINT" }
                                .testTag("top_tab_checkpoint"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = if (topTabState == "CHECKPOINT") BrandCyanNeon else Color(0xFF6B82A6),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "CHECKPOINT",
                                    color = if (topTabState == "CHECKPOINT") Color.White else Color(0xFF6B82A6),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (topTabState == "INFO") Color(0xFF162D4D) else Color.Transparent)
                                .clickable { topTabState = "INFO" }
                                .testTag("top_tab_info"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.Info,
                                    contentDescription = null,
                                    tint = if (topTabState == "INFO") BrandCyanNeon else Color(0xFF6B82A6),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Info",
                                    color = if (topTabState == "INFO") Color.White else Color(0xFF6B82A6),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Inner Main Content Area based on Selected Bottom Nav and Top Nav Tabs
                when (activeSubTab) {
                    "REPORT" -> {
                        Box(modifier = Modifier.weight(1f)) {
                            AdminReportScreen(viewModel = viewModel)
                        }
                    }
                    "DATA_USER" -> {
                        Box(modifier = Modifier.weight(1f)) {
                            AdminDataUserScreen(viewModel = viewModel)
                        }
                    }
                    "DATA_ARMADA" -> {
                        Box(modifier = Modifier.weight(1f)) {
                            AdminDataArmadaScreen(viewModel = viewModel)
                        }
                    }
                    "PATROLI" -> {
                        if (topTabState == "CHECKPOINT") {
                            // Search Box
                            val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { viewModel.updateSearchQuery(it) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("search_checkpoint"),
                                placeholder = { Text("Cari titik Patroli...", color = Color(0xFF4B5E7A), fontSize = 14.sp) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = BrandCyanAccent) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                            Icon(Icons.Default.Clear, contentDescription = null, tint = Color.Gray)
                                        }
                                    }
                                },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedContainerColor = Color(0xFF081426),
                                    unfocusedContainerColor = Color(0xFF050E1A),
                                    focusedBorderColor = Color(0xFF1E3A5F),
                                    unfocusedBorderColor = Color(0xFF12233C)
                                ),
                                shape = RoundedCornerShape(8.dp)
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            // Checkpoints list view
                            val checkpointsList by viewModel.checkpoints.collectAsStateWithLifecycle()
                            if (checkpointsList.isEmpty()) {
                                LoadingCheckpointPlaceholder()
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("checkpoints_list"),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(checkpointsList, key = { it.id }) { item ->
                                        CheckpointItemRow(
                                            checkpoint = item,
                                            onAmanClick = { triggerNativeCamera(item, "AMAN") },
                                            onTemuanClick = { triggerNativeCamera(item, "TEMUAN") },
                                            onRowClick = {
                                                if (item.status != "PENDING") {
                                                    viewModel.openCheckpointDetail(item)
                                                }
                                            }
                                        )
                                    }
                                    item {
                                        Spacer(modifier = Modifier.height(110.dp)) // Avoid floating panel overlapping
                                    }
                                }
                            }
                        } else {
                            // Info Top Tab (replaces INFO SYSTEM with dynamic DetailRingkasanView of active shift)
                            Box(modifier = Modifier.weight(1f)) {
                                val liveCheckpoints by viewModel.checkpoints.collectAsStateWithLifecycle()
                                val liveAmanCount = liveCheckpoints.count { it.status == "AMAN" }
                                val liveTemuanCount = liveCheckpoints.count { it.status == "TEMUAN" }
                                // PENDING = belum dipatrol di shift ini; MISSED = lewat batas shift.
                                // Untuk counter live "Missed" hitung kedua-duanya supaya petugas tahu
                                // yang masih kurang sebelum shift berakhir.
                                val liveMissedCount = liveCheckpoints.count {
                                    it.status == "PENDING" || it.status == "MISSED"
                                }
                                
                                val dateFormat = java.text.SimpleDateFormat("dd MMMM yyyy", java.util.Locale("id", "ID"))
                                val currentDateStr = dateFormat.format(java.util.Date())
                                
                                val activeShift = HistoryShift(
                                    dateText = currentDateStr,
                                    shipName = "MT SINDANG",
                                    shiftName = "Shift 2",
                                    timeRangeText = "12:00 - 18:00",
                                    weatherCondition = "Hujan Ringan",
                                    weatherTemp = 32.3,
                                    weatherWind = 12.8,
                                    amanCount = liveAmanCount,
                                    temuanCount = liveTemuanCount,
                                    missedCount = liveMissedCount,
                                    operatorName = "Cipto wele wele"
                                )
                                DetailRingkasanView(shift = activeShift, onBack = null)
                            }
                        }
                    }
                    
                    "TEMUAN" -> {
                        // Display list of documented security incidents (Findings)
                        Box(modifier = Modifier.weight(1f)) {
                            IncidentsHistoryView(viewModel = viewModel)
                        }
                    }

                    "RIWAYAT" -> {
                        Box(modifier = Modifier.weight(1f)) {
                            if (activeHistoryShiftDetail != null) {
                                DetailRingkasanView(
                                    shift = activeHistoryShiftDetail!!,
                                    onBack = { activeHistoryShiftDetail = null }
                                )
                            } else {
                                GroupedHistoryScreen(
                                    viewModel = viewModel,
                                    onShiftClick = { activeHistoryShiftDetail = it }
                                )
                            }
                        }
                    }

                    "NOTIF" -> {
                        // Display list of notifications (SOS, Pending Checkpoints, Findings)
                        Box(modifier = Modifier.weight(1f)) {
                            SystemNotificationsView(viewModel = viewModel)
                        }
                    }
                }
            }

            // Anchored Progress Panel and shift counters (Requirement 6, 7)
            if (activeSubTab == "PATROLI" && topTabState == "CHECKPOINT") {
                val checkpointsList by viewModel.checkpoints.collectAsStateWithLifecycle()
                // Spec C.5: COMPLETION = (AMAN + TEMUAN) / TOTAL — MISSED & PENDING TIDAK dihitung selesai.
                val completedCount = checkpointsList.count { it.status == "AMAN" || it.status == "TEMUAN" }
                val totalCount = checkpointsList.size.coerceAtLeast(1)
                
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 20.dp)
                        .fillMaxWidth()
                        .height(84.dp)
                        .background(Color(0xFF030C18).copy(alpha = 0.95f))
                        .border(1.dp, Color(0xFF132A4C), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left Side: PROGRESS PATROLI
                        Column(
                            modifier = Modifier.weight(1.3f),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "PROGRESS PATROLI",
                                    color = BrandCyanAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    text = "$completedCount/$totalCount SELESAI",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { completedCount.toFloat() / totalCount.toFloat() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .testTag("patrol_progress_bar"),
                                color = BrandCyanNeon,
                                trackColor = Color(0xFF0D1D35),
                            )
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        // Right Side: SISA SHIFT Count down timer
                        Column(
                            modifier = Modifier
                                .weight(0.9f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF08172D))
                                .border(1.dp, Color(0xFF16325B), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.HourglassEmpty,
                                    contentDescription = null,
                                    tint = BrandCyanNeon,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "SISA SHIFT",
                                    color = Color(0xFF6B82A6),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = remainingShiftText,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.testTag("sisa_shift_timer")
                            )
                        }
                    }
                }
            }
        }
    }

    // Large SOS red beacon centered bottom and slightly protruding (Requirement 4 & 5)
    var showSosConfirmDialog by remember { mutableStateOf(false) }
    if (!isAdmin) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
                .size(76.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(AlertRedSOS, Color(0xFF1E0303)),
                        radius = 120f
                    )
                )
                .border(3.dp, Color.White, CircleShape)
                .clickable { showSosConfirmDialog = true }
                .testTag("sos_floating_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.NotificationImportant,
                contentDescription = "Trigger Emergency SOS",
                tint = Color.White,
                modifier = Modifier.size(38.dp)
            )
        }
    }

    // Konfirmasi SOS sebelum kirim — mencegah false alarm dari tap tidak sengaja.
    if (showSosConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showSosConfirmDialog = false },
            icon = {
                Icon(
                    Icons.Default.NotificationImportant,
                    contentDescription = null,
                    tint = AlertRedSOS,
                    modifier = Modifier.size(48.dp)
                )
            },
            title = {
                Text(
                    text = "Konfirmasi SOS Darurat",
                    color = AlertRedSOS,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Anda akan mengirim sinyal SOS DARURAT.\n\n" +
                        "Tindakan ini akan:\n" +
                        "• Membunyikan sirine di semua HP petugas aktif\n" +
                        "• Mengirim notifikasi ke PIC & ADMIN\n" +
                        "• Tersimpan permanen di Riwayat\n\n" +
                        "Lanjutkan?"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSosConfirmDialog = false
                        viewModel.triggerSos()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = AlertRedSOS)
                ) {
                    Text("KIRIM SOS", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSosConfirmDialog = false }) {
                    Text("BATAL")
                }
            }
        )
    }
    }
}

// 1. Dashboard Header (Image 3)
@Composable
fun DashboardHeader(
    viewModel: com.example.ui.viewmodel.PatrolViewModel,
    isOnline: Boolean,
    onLogout: () -> Unit
) {
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val operatorName = currentUser?.fullName ?: "Cipto wele wele"
    val vesselName = currentUser?.vesselName ?: "MT SINDANG"
    val roleLabel = currentUser?.role ?: "PETUGAS"

    var showMenu by remember { mutableStateOf(false) }
    var showEditProfileDialog by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Operator avatar / Shield Logo
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(com.example.ui.theme.BrandNavyCard)
                .border(2.dp, com.example.ui.theme.BrandCyanNeon, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_app_logo_shield),
                contentDescription = null,
                tint = com.example.ui.theme.BrandCyanNeon,
                modifier = Modifier.size(24.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        // Titles
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "SmartPatrol",
                    color = com.example.ui.theme.TextWhiteOrSlate,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (com.example.ui.theme.AppThemeState.isDark) Color(0xFF0F3229) else Color(0xFFD1FAE5))
                        .border(1.dp, com.example.ui.theme.SafeGreenStatus, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = roleLabel,
                        color = if (com.example.ui.theme.AppThemeState.isDark) Color(0xFF4ADE80) else Color(0xFF065F46),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            Text(
                text = "$operatorName - $vesselName",
                color = com.example.ui.theme.TextGrayOrSlate,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Static connection status indicator following device state (Requirement 1)
        Box(
            modifier = Modifier
                .padding(8.dp)
                .testTag("network_status_icon"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isOnline) Icons.Default.Wifi else Icons.Default.WifiOff,
                contentDescription = "Status Jaringan",
                tint = if (isOnline) com.example.ui.theme.SafeGreenStatus else Color.Gray,
                modifier = Modifier.size(28.dp)
            )
        }

        // Sleek settings circle gear button
        Box(contentAlignment = Alignment.TopEnd) {
            IconButton(
                onClick = { showMenu = true },
                modifier = Modifier
                    .size(38.dp)
                    .border(1.15.dp, com.example.ui.theme.BrandCyanNeon, CircleShape)
                    .testTag("settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Settings",
                    tint = com.example.ui.theme.BrandCyanNeon,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Standard M3 Dropdown menu matching the visual design mockup
            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false },
                modifier = Modifier
                    .width(200.dp)
                    .background(com.example.ui.theme.BrandNavyCard)
                    .border(1.dp, com.example.ui.theme.BrandCyanNeon.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            ) {
                val isDarkTheme = com.example.ui.theme.AppThemeState.isDark
                
                // Toggle Mode
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isDarkTheme) Icons.Default.WbSunny else Icons.Default.DarkMode,
                                contentDescription = null,
                                tint = if (isDarkTheme) Color(0xFFFBBF24) else Color(0xFF60A5FA),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = if (isDarkTheme) "Light Mode" else "Dark Mode",
                                color = com.example.ui.theme.TextWhiteOrSlate,
                                fontSize = 14.sp
                            )
                        }
                    },
                    onClick = {
                        showMenu = false
                        viewModel.toggleTheme()
                    },
                    modifier = Modifier.testTag("toggle_theme_item")
                )

                // Edit Profile data option
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.ManageAccounts,
                                contentDescription = null,
                                tint = com.example.ui.theme.BrandCyanNeon,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Edit Data Saya",
                                color = com.example.ui.theme.TextWhiteOrSlate,
                                fontSize = 14.sp
                            )
                        }
                    },
                    onClick = {
                        showMenu = false
                        showEditProfileDialog = true
                    },
                    modifier = Modifier.testTag("edit_profile_item")
                )

                // Separator line
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(com.example.ui.theme.BrandCyanNeon.copy(alpha = 0.2f))
                )

                // Logout Menu Option
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Logout,
                                contentDescription = null,
                                tint = Color(0xFFF43F5E),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Logout",
                                color = Color(0xFFF43F5E),
                                fontSize = 14.sp
                            )
                        }
                    },
                    onClick = {
                        showMenu = false
                        onLogout()
                    },
                    modifier = Modifier.testTag("logout_menu_item")
                )
            }
        }
    }

    // Dialog form for updating profile information ("Edit Data Saya")
    if (showEditProfileDialog) {
        var editedName by remember { mutableStateOf(currentUser?.fullName ?: "") }
        var editedPhone by remember { mutableStateOf(currentUser?.phone ?: "") }
        var editedInstansi by remember { mutableStateOf(currentUser?.instansi ?: "") }
        var editedWorkerId by remember { mutableStateOf(currentUser?.workerId ?: "") }

        AlertDialog(
            onDismissRequest = { showEditProfileDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.ManageAccounts, null, tint = com.example.ui.theme.BrandCyanNeon)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Edit Profil Saya",
                        color = com.example.ui.theme.TextWhiteOrSlate,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Perbarui informasi profil patroli Anda yang tersimpan di sistem lokal dan cloud.",
                        color = com.example.ui.theme.TextGrayOrSlate,
                        fontSize = 11.sp
                    )
                    OutlinedTextField(
                        value = editedName,
                        onValueChange = { editedName = it },
                        label = { Text("Nama Lengkap", color = com.example.ui.theme.TextGrayOrSlate) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = com.example.ui.theme.TextWhiteOrSlate,
                            unfocusedTextColor = com.example.ui.theme.TextWhiteOrSlate,
                            focusedBorderColor = com.example.ui.theme.BrandCyanNeon,
                            unfocusedBorderColor = com.example.ui.theme.BrandCyanNeon.copy(alpha = 0.5f)
                        ),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_name_field")
                    )
                    OutlinedTextField(
                        value = editedPhone,
                        onValueChange = { editedPhone = it },
                        label = { Text("No. Telp", color = com.example.ui.theme.TextGrayOrSlate) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = com.example.ui.theme.TextWhiteOrSlate,
                            unfocusedTextColor = com.example.ui.theme.TextWhiteOrSlate,
                            focusedBorderColor = com.example.ui.theme.BrandCyanNeon,
                            unfocusedBorderColor = com.example.ui.theme.BrandCyanNeon.copy(alpha = 0.5f)
                        ),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_phone_field")
                    )
                    OutlinedTextField(
                        value = editedInstansi,
                        onValueChange = { editedInstansi = it },
                        label = { Text("Instansi / Perusahaan", color = com.example.ui.theme.TextGrayOrSlate) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = com.example.ui.theme.TextWhiteOrSlate,
                            unfocusedTextColor = com.example.ui.theme.TextWhiteOrSlate,
                            focusedBorderColor = com.example.ui.theme.BrandCyanNeon,
                            unfocusedBorderColor = com.example.ui.theme.BrandCyanNeon.copy(alpha = 0.5f)
                        ),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_instansi_field")
                    )
                    OutlinedTextField(
                        value = editedWorkerId,
                        onValueChange = { editedWorkerId = it },
                        label = { Text("ID Pekerja (Worker ID)", color = com.example.ui.theme.TextGrayOrSlate) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = com.example.ui.theme.TextWhiteOrSlate,
                            unfocusedTextColor = com.example.ui.theme.TextWhiteOrSlate,
                            focusedBorderColor = com.example.ui.theme.BrandCyanNeon,
                            unfocusedBorderColor = com.example.ui.theme.BrandCyanNeon.copy(alpha = 0.5f)
                        ),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_workerid_field")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editedName.isNotBlank() && editedWorkerId.isNotBlank()) {
                            viewModel.updateUserProfile(
                                fullName = editedName,
                                phone = editedPhone,
                                instansi = editedInstansi,
                                workerId = editedWorkerId
                            )
                            showEditProfileDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = com.example.ui.theme.BrandCyanNeon,
                        contentColor = Color.White
                    )
                ) {
                    Text("SIMPAN", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditProfileDialog = false }) {
                    Text("BATAL", color = com.example.ui.theme.TextGrayOrSlate)
                }
            },
            containerColor = com.example.ui.theme.BrandNavyCard,
            shape = RoundedCornerShape(12.dp)
        )
    }
}

// 2. Checkpoint List Item Card Row (Image 3)
@Composable
fun CheckpointItemRow(
    checkpoint: CheckpointEntity,
    onAmanClick: () -> Unit,
    onTemuanClick: () -> Unit,
    onRowClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onRowClick() }
            .testTag("checkpoint_card_${checkpoint.id}"),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF131D2E)
        ),
        shape = RoundedCornerShape(10.dp),
        border = borderStrokeForStatus(checkpoint.status)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Name
                Text(
                    text = checkpoint.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.width(8.dp))

                // Actions Button Group (AMAN and TEMUAN buttons) or compressed Image Thumbnail
                if (checkpoint.status == "PENDING") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // AMAN Button
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (checkpoint.status == "AMAN") Color(0xFF0F3222)
                                    else Color(0xFF1A263B)
                                )
                                .border(
                                    1.dp,
                                    if (checkpoint.status == "AMAN") SafeGreenStatus
                                    else Color(0xFF334460),
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable { onAmanClick() }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("btn_aman_${checkpoint.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (checkpoint.status == "AMAN") {
                                    Icon(Icons.Default.Check, null, tint = SafeGreenStatus, modifier = Modifier.size(13.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                }
                                Text(
                                    text = "AMAN",
                                    color = if (checkpoint.status == "AMAN") Color(0xFF4ADE80) else Color(0xFF8F9BB3),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // TEMUAN Button
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (checkpoint.status == "TEMUAN") Color(0xFF2B220B)
                                    else Color(0xFF1A263B)
                                )
                                .border(
                                    1.dp,
                                    if (checkpoint.status == "TEMUAN") AlertYellow
                                    else Color(0xFF334460),
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable { onTemuanClick() }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("btn_temuan_${checkpoint.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (checkpoint.status == "TEMUAN") Icons.Default.Warning else Icons.Default.Warning,
                                    null,
                                    tint = if (checkpoint.status == "TEMUAN") AlertYellow else Color(0xFF8F9BB3),
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "TEMUAN",
                                    color = if (checkpoint.status == "TEMUAN") AlertYellow else Color(0xFF8F9BB3),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                } else {
                    // Replaced by beautiful compressed image thumbnail (Requirement 3)
                    val context = LocalContext.current
                    var thumbPath by remember(checkpoint.photoPath) {
                        mutableStateOf(com.example.data.utils.ImageUtils.getExistingThumbnailPath(checkpoint.photoPath))
                    }
                    LaunchedEffect(checkpoint.photoPath) {
                        if (thumbPath == null) {
                            thumbPath = com.example.data.utils.ImageUtils.getOrCreateThumbnail(context, checkpoint.photoPath)
                        }
                    }
                    
                    val currentThumbPath = thumbPath
                    if (currentThumbPath != null) {
                        val isSimulated = currentThumbPath.startsWith("simulated_") || !currentThumbPath.contains("/")
                        if (isSimulated) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (checkpoint.status == "AMAN") Color(0xFF0F3222) else Color(0xFF2B220B))
                                    .border(1.dp, if (checkpoint.status == "AMAN") SafeGreenStatus else AlertYellow, RoundedCornerShape(6.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (checkpoint.status == "AMAN") Icons.Default.CheckCircle else Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = if (checkpoint.status == "AMAN") SafeGreenStatus else AlertYellow,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        } else {
                            val file = remember(currentThumbPath) { java.io.File(currentThumbPath) }
                            androidx.compose.foundation.Image(
                                painter = coil.compose.rememberAsyncImagePainter(file),
                                contentDescription = "Selesai",
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .border(1.dp, if (checkpoint.status == "AMAN") SafeGreenStatus else AlertYellow, RoundedCornerShape(6.dp)),
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop
                            )
                        }
                    }
                }
            }

            // Expanded indicator if AMAN or TEMUAN submitted
            if (checkpoint.status != "PENDING") {
                Spacer(modifier = Modifier.height(10.dp))
                Divider(color = Color(0xFF1A283F), thickness = 1.dp)
                Spacer(modifier = Modifier.height(8.dp))
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (checkpoint.status == "AMAN") Icons.Default.VerifiedUser else Icons.Default.ReportProblem,
                            contentDescription = null,
                            tint = if (checkpoint.status == "AMAN") SafeGreenStatus else AlertYellow,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (checkpoint.status == "AMAN") "Inspeksi Aman berhasil dicatat." 
                                   else "Laporan Temuan: ${checkpoint.findingDescription}",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // NTP real-timestamp indicator (Anti-Manipulate Warning tag)
                    checkpoint.timestamp?.let { ts ->
                        val dateText = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(ts))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF0F1B2F))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "⏱ $dateText NTP",
                                color = Color(0xFF38BDF8),
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                
                if (checkpoint.isOfflineSubmit) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "saved offline (monotonic offset performance.now() synced)",
                        color = Color(0xFFF39C12),
                        fontSize = 9.sp,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                    )
                }
            }
        }
    }
}

private fun borderStrokeForStatus(status: String) = when (status) {
    "AMAN" -> borderStroke(SafeGreenStatus)
    "TEMUAN" -> borderStroke(AlertYellow)
    "MISSED" -> borderStroke(WarningOrangeMissed)
    else -> borderStroke(Color(0xFF1C2C42))
}

private fun borderStroke(color: Color) = androidx.compose.foundation.BorderStroke(1.dp, color)

// 3. Simulated Embedded Camera View with stunning Canvas Graphics (Waterfall decks, cargo telemetries etc. matching Image 4)
@Composable
fun LoadingCheckpointPlaceholder() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(color = BrandCyanNeon)
        Spacer(modifier = Modifier.height(12.dp))
        Text("Memuat data titik patroli...", color = Color.Gray, fontSize = 13.sp)
    }
}

// 4. Incident flashing SOS warning overlay
@Composable
fun EmergencySosBanner(
    sos: SosAlertEntity,
    onDismiss: () -> Unit
) {
    var isVisible by remember { mutableStateOf(true) }
    
    // Simple flashing color state
    var isAltColor by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            isAltColor = !isAltColor
        }
    }

    if (isVisible) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (isAltColor) Color(0xFF991B1B) else AlertRedSOS)
                .border(2.dp, Color.White, RoundedCornerShape(8.dp))
                .padding(12.dp)
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Emergency, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "🔴 PERINGATAN SOS SISTEM",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = Color.White)
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Laporan darurat aktif dari ${sos.senderName} di ${sos.vesselName}. GPS Koordinat: (Lat: ${sos.latitude}, Lon: ${sos.longitude})",
                    color = Color.White,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "🚨 SEGERA MENUJU TITIK DARURAT!",
                    color = Color.Yellow,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

// 5. Custom Bottom Nav Bar
@Composable
fun BottomNavBar(
    activeTab: String,
    onTabSelected: (String) -> Unit,
    badgeCount: Int,
    isAdmin: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .background(Color(0xFF030D1B))
            .border(1.dp, Color(0xFF0D1D35))
            .navigationBarsPadding(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceAround
    ) {
        if (!isAdmin) {
            // Tab list: PATROLI, TEMUAN, center SOS spacing, RIWAYAT, NOTIF
            BottomNavItem(
                title = "PATROLI",
                icon = Icons.Default.CompassCalibration,
                isActive = activeTab == "PATROLI",
                onClick = { onTabSelected("PATROLI") },
                testTag = "nav_patroli"
            )
            BottomNavItem(
                title = "TEMUAN",
                icon = Icons.Default.Report,
                isActive = activeTab == "TEMUAN",
                onClick = { onTabSelected("TEMUAN") },
                testTag = "nav_temuan"
            )
            
            // Blank space for hanging Red SOS center button
            Spacer(modifier = Modifier.width(64.dp))

            BottomNavItem(
                title = "RIWAYAT",
                icon = Icons.AutoMirrored.Filled.List,
                isActive = activeTab == "RIWAYAT",
                onClick = { onTabSelected("RIWAYAT") },
                testTag = "nav_riwayat"
            )
            BottomNavItem(
                title = "NOTIF",
                icon = Icons.Default.Notifications,
                isActive = activeTab == "NOTIF",
                onClick = { onTabSelected("NOTIF") },
                badgeCount = badgeCount,
                testTag = "nav_notif"
            )
        } else {
            // Admin only tabs: REPORT, TEMUAN, DATA USER, ARMADA, NOTIF
            BottomNavItem(
                title = "REPORT",
                icon = Icons.Default.Assignment,
                isActive = activeTab == "REPORT",
                onClick = { onTabSelected("REPORT") },
                testTag = "nav_report"
            )
            BottomNavItem(
                title = "TEMUAN",
                icon = Icons.Default.Report,
                isActive = activeTab == "TEMUAN",
                onClick = { onTabSelected("TEMUAN") },
                testTag = "nav_temuan"
            )
            BottomNavItem(
                title = "DATA USER",
                icon = Icons.Default.People,
                isActive = activeTab == "DATA_USER",
                onClick = { onTabSelected("DATA_USER") },
                testTag = "nav_data_user"
            )
            BottomNavItem(
                title = "ARMADA",
                icon = Icons.Default.DirectionsBoat,
                isActive = activeTab == "DATA_ARMADA",
                onClick = { onTabSelected("DATA_ARMADA") },
                testTag = "nav_data_armada"
            )
            BottomNavItem(
                title = "NOTIF",
                icon = Icons.Default.Notifications,
                isActive = activeTab == "NOTIF",
                onClick = { onTabSelected("NOTIF") },
                badgeCount = badgeCount,
                testTag = "nav_notif"
            )
        }
    }
}

@Composable
fun BottomNavItem(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isActive: Boolean,
    onClick: () -> Unit,
    badgeCount: Int = 0,
    testTag: String
) {
    Column(
        modifier = Modifier
            .clickable { onClick() }
            .padding(6.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (isActive) BrandCyanNeon else Color(0xFF4B5E7A),
                modifier = Modifier.size(24.dp)
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .offset(x = 12.dp, y = (-4).dp)
                        .clip(CircleShape)
                        .background(AlertRedSOS)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeCount.toString(),
                        color = Color.White,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = title,
            color = if (isActive) BrandCyanNeon else Color(0xFF4B5E7A),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

// 6. System Logs for Real-time Synchronizations state UI panel (TOP TABS: INFO)
@Composable
fun SystemLogsViews(viewModel: PatrolViewModel) {
    val syncLogs by viewModel.syncLogs.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val isNtpSynced by viewModel.isNtpSynced.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("system_info_panel")
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "KONEKTIVITAS & NTP STATUS",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = BrandCyanNeon,
            fontFamily = FontFamily.Monospace
        )
        Spacer(modifier = Modifier.height(6.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF091629)),
            border = borderStroke(Color(0xFF142B49))
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Internet Status:", color = Color.Gray, fontSize = 13.sp)
                    Text(
                        text = if (isOnline) "ONLINE" else "OFFLINE",
                        color = if (isOnline) SafeGreenStatus else AlertRedSOS,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("NTP Server Sync:", color = Color.Gray, fontSize = 13.sp)
                    Text(
                        text = if (isNtpSynced) "AKTIF (SINKRON)" else "ESTIMASI (OFFLINE)",
                        color = if (isNtpSynced) BrandCyanNeon else AlertYellow,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Monotonic Engine (elapsedRealtime):", color = Color.Gray, fontSize = 12.sp)
                    Text(
                        text = "AKTIF",
                        color = SafeGreenStatus,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                
                if (isSyncing) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = BrandCyanNeon)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Mensinkronisasikan penemuan ke database pusat...", color = Color.White, fontSize = 11.sp)
                    }
                } else {
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { viewModel.triggerQuickSync() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .testTag("force_sync_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0C2C55)),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text("SINKRONKAN SEKARANG", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "LOG REALTIME SINKRONISASI",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = BrandCyanNeon,
            fontFamily = FontFamily.Monospace
        )
        Spacer(modifier = Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF050E1A))
                .border(1.dp, Color(0xFF112339))
                .padding(12.dp)
        ) {
            if (syncLogs.isEmpty()) {
                Text(
                    "Belum ada aktivitas tercatat. Semua tugas lokal berada dalam sinkronisasi.",
                    color = Color.Gray,
                    fontSize = 12.sp
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(syncLogs) { log ->
                        Text(
                            text = log,
                            color = if (log.contains("✓")) SafeGreenStatus else if (log.contains("🔴")) AlertRedSOS else Color.White,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(100.dp))
    }
}

// 7. Data structure for Grouped History Shifts (Requirement 3)
data class HistoryShift(
    val dateText: String,
    val shipName: String,
    val shiftName: String,
    val timeRangeText: String,
    val weatherCondition: String,
    val weatherTemp: Double,
    val weatherWind: Double,
    val amanCount: Int,
    val temuanCount: Int,
    val missedCount: Int,
    val operatorName: String
)

// Helper status card row for DetailRingkasanView
@Composable
fun HistoryStatusRowCard(
    count: Int,
    label: String,
    tintColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F1B2B)),
        border = borderStroke(Color(0xFF1B2F49))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(tintColor.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tintColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(
                text = "$count titik",
                color = tintColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

// Detail Ringkasan View based on Image 1
@Composable
fun DetailRingkasanView(
    shift: HistoryShift,
    onBack: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (onBack != null) Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
                else Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
            )
    ) {
        if (onBack != null) {
            // Header for historical navigation view (Image 1 top bar)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { onBack() },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0C1929))
                        .border(1.dp, Color(0xFF1E2F46), CircleShape)
                        .testTag("detail_history_back_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = "Back",
                        tint = BrandCyanNeon,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "RIWAYAT SHIFT",
                        color = BrandCyanNeon,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Detail Ringkasan",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Laporan Riwayat header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Default.DirectionsBoat,
                contentDescription = null,
                tint = BrandCyanNeon,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Laporan Riwayat",
                color = BrandCyanNeon,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
        
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = shift.shipName,
            color = Color.White,
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold
        )
        
        Spacer(modifier = Modifier.height(10.dp))

        // Capsules Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Capsule Date
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF041830))
                    .border(1.dp, Color(0xFF12345A), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.DateRange, null, tint = BrandCyanNeon, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(shift.dateText, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }

            // Capsule Shift
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF041830))
                    .border(1.dp, Color(0xFF12345A), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.Schedule, null, tint = BrandCyanNeon, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("${shift.shiftName} (${shift.timeRangeText})", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Visual Map Block (Image 1 style)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0E1A2B))
                .border(1.dp, Color(0xFF1D2E47), RoundedCornerShape(8.dp))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val gridColor = Color(0xFF1C3253)
                
                // Draw sea channels / roads
                drawLine(gridColor, Offset(0f, 50f), Offset(size.width, 150f), strokeWidth = 1.5f)
                drawLine(gridColor, Offset(120f, 0f), Offset(320f, size.height), strokeWidth = 2.5f)
                drawLine(gridColor, Offset(size.width - 120f, 0f), Offset(size.width - 200f, size.height), strokeWidth = 1.5f)
                drawLine(gridColor, Offset(0f, size.height - 40f), Offset(size.width, size.height - 100f), strokeWidth = 2f)
                
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(0f, 90f)
                    quadraticTo(size.width / 2f, 200f, size.width, 100f)
                }
                drawPath(
                    path = path,
                    color = Color(0xFF114D6D).copy(alpha = 0.35f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 28f)
                )

                // Draw pulsing red center pin
                drawCircle(
                    color = AlertRedSOS,
                    radius = 9f,
                    center = Offset(size.width / 2f, size.height / 2f)
                )
                drawCircle(
                    color = AlertRedSOS.copy(alpha = 0.3f),
                    radius = 20f,
                    center = Offset(size.width / 2f, size.height / 2f)
                )
            }

            // Google Maps brand snippet in corner
            Text(
                text = "Google",
                color = Color(0xFF8699B5).copy(alpha = 0.7f),
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Weather Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0A1424)),
            border = borderStroke(Color(0xFF132A4A))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Weather icon box
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0F223D)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Cloud,
                        contentDescription = "Weather",
                        tint = BrandCyanNeon,
                        modifier = Modifier.size(24.dp)
                    )
                }
                
                Spacer(modifier = Modifier.width(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("KONDISI", color = Color(0xFF556F94), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(shift.weatherCondition, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, null, tint = AlertRedSOS, modifier = Modifier.size(11.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("TEMP", color = Color(0xFF556F94), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(String.format(java.util.Locale.getDefault(), "%.1f°C", shift.weatherTemp), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Info, null, tint = BrandCyanNeon, modifier = Modifier.size(11.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("WIND", color = Color(0xFF556F94), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(String.format(java.util.Locale.getDefault(), "%.1f k/j", shift.weatherWind), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // AUDIT TIMESTAMP SHIFT Card
        val totalRecord = shift.amanCount + shift.temuanCount
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF051726)),
            border = borderStroke(Color(0xFF103A5F))
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "AUDIT TIMESTAMP SHIFT",
                            color = BrandCyanNeon,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            "Terverifikasi",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "$totalRecord terverifikasi",
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                    
                    // RECORD counter box
                    Column(
                        modifier = Modifier
                            .width(68.dp)
                            .height(54.dp)
                            .border(1.dp, Color(0xFF1A385C), RoundedCornerShape(8.dp))
                            .padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("RECORD", color = BrandCyanNeon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "$totalRecord",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(12.dp))
                
                // Active status pill
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xFF0C2C35))
                        .border(1.dp, Color(0xFF10B981), RoundedCornerShape(20.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        "$totalRecord TERVERIFIKASI",
                        color = Color(0xFF10B981),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // PATROL SUMMARY Card
        val totalPoints = shift.amanCount + shift.temuanCount + shift.missedCount
        val completionPct = if (totalPoints > 0) (totalRecord * 100) / totalPoints else 11
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0A1424)),
            border = borderStroke(Color(0xFF132A46))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "PATROL SUMMARY",
                        color = BrandCyanNeon,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        "Ringkasan hasil shift ini.",
                        color = Color.Gray,
                        fontSize = 12.sp
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .border(1.dp, Color(0xFF133256), RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("SELESAI", color = BrandCyanNeon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "$completionPct%",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "$totalRecord/$totalPoints titik",
                            color = Color.Gray,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Checklist Status Categories
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HistoryStatusRowCard(
                count = shift.amanCount,
                label = "Kondisi Aman",
                tintColor = Color(0xFF10B981),
                icon = Icons.Default.CheckCircle
            )
            HistoryStatusRowCard(
                count = shift.temuanCount,
                label = "Temuan / Incident",
                tintColor = Color(0xFFF59E0B),
                icon = Icons.Default.Warning
            )
            HistoryStatusRowCard(
                count = shift.missedCount,
                label = "Missed Checkpoint",
                tintColor = Color(0xFFEF4444),
                icon = Icons.Default.Close
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // PETUGAS JAGA footer section
        Text(
            "PETUGAS JAGA",
            color = BrandCyanNeon,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0A1424)),
            border = borderStroke(Color(0xFF132A46))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Robot Avatar Thumbnail
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF13253E)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = BrandCyanNeon,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    
                    Spacer(modifier = Modifier.width(12.dp))
                    
                    Column {
                        Text(
                            text = shift.operatorName,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "PETUGAS - PATROLI",
                            color = Color(0xFF10B981),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
                
                Text(
                    text = "2",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(end = 6.dp)
                )
            }
        }
        
        Spacer(modifier = Modifier.height(120.dp)) // Floating Nav Bar spacer
    }
}

// Grouped Collapsible History Screen (Image 4)
@Composable
fun GroupedHistoryScreen(
    viewModel: PatrolViewModel,
    onShiftClick: (HistoryShift) -> Unit
) {
    var isDateExpanded by remember { mutableStateOf(true) }
    var isShipExpanded by remember { mutableStateOf(true) }
    var showConfigDialog by remember { mutableStateOf(false) }

    // Read live values for our current active shifts so the dynamic shift displays real stats!
    val liveCheckpoints by viewModel.checkpoints.collectAsStateWithLifecycle()
    val liveAmanCount = liveCheckpoints.count { it.status == "AMAN" }
    val liveTemuanCount = liveCheckpoints.count { it.status == "TEMUAN" }
    val liveMissedCount = liveCheckpoints.count { it.status == "PENDING" }

    val currentTodayStr = java.text.SimpleDateFormat("dd MMMM yyyy", java.util.Locale("id", "ID")).format(java.util.Date())

    // Mock shift object from the user's mockup image (Mei 21 2026 Shift 2 MT SINDANG)
    val mockupShift = HistoryShift(
        dateText = "21 Mei 2026",
        shipName = "MT SINDANG",
        shiftName = "Shift 2",
        timeRangeText = "12:00 - 18:00",
        weatherCondition = "Hujan Ringan",
        weatherTemp = 32.3,
        weatherWind = 12.8,
        amanCount = 1,
        temuanCount = 1,
        missedCount = 17,
        operatorName = "Cipto wele wele"
    )

    // Current Active Shift dynamically generated
    val activeShiftObj = HistoryShift(
        dateText = currentTodayStr,
        shipName = "MT SINDANG",
        shiftName = "Shift Active Anda (Live)",
        timeRangeText = "Sekarang Jaga",
        weatherCondition = "Mendung Berawan",
        weatherTemp = 30.5,
        weatherWind = 14.2,
        amanCount = liveAmanCount,
        temuanCount = liveTemuanCount,
        missedCount = liveMissedCount,
        operatorName = "Cipto wele wele"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .verticalScroll(rememberScrollState())
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Riwayat Sistem",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Gear Button for Admin configurations
                IconButton(
                    onClick = { showConfigDialog = true },
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF0C1D33))
                        .border(1.dp, Color(0xFF1B3654), RoundedCornerShape(6.dp))
                        .testTag("history_gear_btn")
                ) {
                    Icon(Icons.Default.Settings, null, tint = BrandCyanNeon, modifier = Modifier.size(16.dp))
                }

                // FILTER Outline Card Button matching Image 4
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF0C1D33))
                        .border(1.dp, Color(0xFF1B3654), RoundedCornerShape(6.dp))
                        .clickable { /* Filter Action */ }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Tune, null, tint = BrandCyanNeon, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("FILTER", color = BrandCyanNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Level 1: Collapsible Date Header Card (Image 4 style: 21 Mei 2026)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { isDateExpanded = !isDateExpanded }
                .testTag("date_tier_card"),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF051121)),
            border = borderStroke(Color(0xFF132A46))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isDateExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                        contentDescription = null,
                        tint = Color.Gray,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(Icons.Default.DateRange, null, tint = BrandCyanNeon, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(text = "21 Mei 2026", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(text = "1 SHIFT • 1 KAPAL", color = BrandCyanNeon, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    }
                }

                // Header status count list indicators
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatusIndicatorBadge(count = 1, tintColor = Color(0xFF10B981), icon = Icons.Default.CheckCircle)
                    StatusIndicatorBadge(count = 1, tintColor = Color(0xFFF59E0B), icon = Icons.Default.Warning)
                    StatusIndicatorBadge(count = 17, tintColor = Color(0xFFEF4444), icon = Icons.Default.Close)
                }
            }
        }

        // Expanded Level 2 and Level 3 items
        if (isDateExpanded) {
            Spacer(modifier = Modifier.height(6.dp))
            
            // Level 2: Ship Card under Date (indented slightly)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp)
                    .clickable { isShipExpanded = !isShipExpanded }
                    .testTag("ship_tier_card"),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF08182E)),
                border = borderStroke(Color(0xFF14345D))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isShipExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                            contentDescription = null,
                            tint = Color.Gray,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(Icons.Default.DirectionsBoat, null, tint = BrandCyanNeon, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(text = "MT SINDANG", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(text = "21 Mei 2026 • 1 shift", color = BrandCyanNeon, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        StatusIndicatorBadge(count = 1, tintColor = Color(0xFF10B981), icon = Icons.Default.CheckCircle)
                        StatusIndicatorBadge(count = 1, tintColor = Color(0xFFF59E0B), icon = Icons.Default.Warning)
                        StatusIndicatorBadge(count = 17, tintColor = Color(0xFFEF4444), icon = Icons.Default.Close)
                    }
                }
            }

            // Level 3: Shift Item Card under Ship (indented further)
            if (isShipExpanded) {
                Spacer(modifier = Modifier.height(4.dp))
                
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 28.dp)
                        .clickable { onShiftClick(mockupShift) }
                        .testTag("shift_tier_card_mockup"),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF030D1B)),
                    border = borderStroke(Color(0xFF0E2542))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Schedule, null, tint = BrandCyanNeon, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(text = "Shift 2", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(text = "12:00 - 18:00", color = Color.Gray, fontSize = 10.sp)
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                StatusIndicatorBadge(count = 1, tintColor = Color(0xFF10B981), icon = Icons.Default.CheckCircle)
                                StatusIndicatorBadge(count = 1, tintColor = Color(0xFFF59E0B), icon = Icons.Default.Warning)
                                StatusIndicatorBadge(count = 17, tintColor = Color(0xFFEF4444), icon = Icons.Default.Close)
                            }
                            
                            Icon(Icons.Default.KeyboardArrowRight, null, tint = BrandCyanNeon, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(120.dp)) // Floating Bottom Navigation bar spacer
    }

    // Settings dialog so users can access "RESET PATROLI JAGA" and "HAPUS DATABASE RIWAYAT UTAMA"!
    if (showConfigDialog) {
        AlertDialog(
            onDismissRequest = { showConfigDialog = false },
            title = { Text("Konfigurasi Sistem Jaga", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Gunakan tombol di bawah untuk menyetel ulang semua data checkpoint patroli, atau membersihkan database lokal.", color = Color.Gray, fontSize = 13.sp)
                    
                    Button(
                        onClick = {
                            viewModel.resetPatrolRound()
                            showConfigDialog = false
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E3D59)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("RESET PUTARAN PATROLI", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = {
                            viewModel.clearAllLogs()
                            showConfigDialog = false
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF421C1C)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Delete, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("HAPUS SEMUA DATA LOGS", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showConfigDialog = false }) {
                    Text("Tutup", color = BrandCyanNeon)
                }
            },
            containerColor = Color(0xFF0A1829),
            titleContentColor = Color.White,
            textContentColor = Color.White
        )
    }
}

// Level-status round counters in collapsible history rows
@Composable
fun StatusIndicatorBadge(
    count: Int,
    tintColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFF0F1E35))
            .border(1.dp, Color(0xFF1C2C42), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tintColor, modifier = Modifier.size(11.dp))
        Spacer(modifier = Modifier.width(3.dp))
        Text(
            text = "$count",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

// 8. Fully Redesigned Pelaporan Temuan View (Image 2)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IncidentsHistoryView(viewModel: PatrolViewModel) {
    val findingsList by viewModel.findings.collectAsStateWithLifecycle()
    
    var selectedStatusTab by remember { mutableStateOf("OPEN") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedShipDropdown by remember { mutableStateOf(false) }
    var selectedShipName by remember { mutableStateOf("Semua Kapal") }
    var isFilterExpanded by remember { mutableStateOf(false) }
    
    // Create a list including both mockup offline/sample findings so the tab matches Image 2 exactly on first run!
    val finalFindings = remember(findingsList) {
        val list = mutableListOf<FindingEntity>()
        list.addAll(findingsList)
        
        // Add exact mockup findings from user's image if empty or as fallback to look stunning
        if (findingsList.isEmpty()) {
            list.add(
                FindingEntity(
                    id = 991,
                    checkpointId = -1,
                    title = "Cuaca",
                    description = "Hujan deras disertai angin kencang menyebabkan gelombang tinggi dan beberapa genangan kecil di area deck sekunder.",
                    cause = "Faktor alam ekstrem perairan teluk",
                    followup = "Pemasangan tali pengaman tambahan di deck dan standby pengeringan bilge tank.",
                    photoPath = null,
                    latitude = -6.1024,
                    longitude = 106.8856,
                    timestamp = System.currentTimeMillis() - 1200000,
                    isOffline = false
                )
            )
            list.add(
                FindingEntity(
                    id = 992,
                    checkpointId = -1,
                    title = "Katup Keran Pipa Karat",
                    description = "Katup darurat keran manifold No. 3 terindikasi mulai karat kusam dan seret saat ditest putar manual.",
                    cause = "Korosi air laut payau lay-up",
                    followup = "Penyemprotan anti-karat WD-40 dan pelapisan grease pelumas silikon tebal.",
                    photoPath = null,
                    latitude = -6.1152,
                    longitude = 106.8902,
                    timestamp = System.currentTimeMillis() - 7200000,
                    isOffline = true
                )
            )
        }
        list
    }

    // Filter list based on search or ship selection
    val filteredFindings = remember(finalFindings, searchQuery, selectedShipName) {
        finalFindings.filter { finding ->
            val matchesSearch = if (searchQuery.isBlank()) true else {
                finding.title.contains(searchQuery, ignoreCase = true) ||
                finding.description.contains(searchQuery, ignoreCase = true) ||
                finding.cause.contains(searchQuery, ignoreCase = true)
            }
            val matchesShip = if (selectedShipName == "Semua Kapal") true else {
                "MT SINDANG".contains(selectedShipName, ignoreCase = true)
            }
            matchesSearch && matchesShip
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("findings_history_panel")
    ) {
        // Redesigned Top Header containing Button to navigate to Lapor Baru (Image 2 format)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Pelaporan Temuan",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Outlined Filter button
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF0C1D33))
                        .border(1.dp, Color(0xFF1B3654), RoundedCornerShape(6.dp))
                        .clickable { isFilterExpanded = !isFilterExpanded }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Tune, null, tint = BrandCyanNeon, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Filter", color = BrandCyanNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                // Yellow/Orange Contained "+ Lapor Baru" Button
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF855A1A))
                        .clickable { viewModel.setScreen("lapor_baru") }
                        .padding(horizontal = 10.dp)
                        .testTag("lapor_baru_trigger_btn"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Add, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Lapor Baru", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Two status tabs: "OPEN" and "CLOSED"
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // OPEN tab (Active by default, has thin gold frame)
            val openCount = filteredFindings.size
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selectedStatusTab == "OPEN") Color(0xFF131F32) else Color(0xFF091424))
                    .border(
                        1.dp, 
                        if (selectedStatusTab == "OPEN") Color(0xFFD97706) else Color(0xFF132742), 
                        RoundedCornerShape(8.dp)
                    )
                    .clickable { selectedStatusTab = "OPEN" }
                    .testTag("status_tab_open"),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "OPEN ",
                        color = if (selectedStatusTab == "OPEN") Color(0xFFD97706) else Color.Gray,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF2E2211))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text("$openCount", color = Color(0xFFD97706), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // CLOSED tab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selectedStatusTab == "CLOSED") Color(0xFF131F32) else Color(0xFF091424))
                    .border(
                        1.dp, 
                        if (selectedStatusTab == "CLOSED") Color(0xFFD97706) else Color(0xFF132742), 
                        RoundedCornerShape(8.dp)
                    )
                    .clickable { selectedStatusTab = "CLOSED" }
                    .testTag("status_tab_closed"),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "CLOSED ",
                        color = if (selectedStatusTab == "CLOSED") Color(0xFFD97706) else Color.Gray,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF1C2C3F))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text("0", color = Color.Gray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (isFilterExpanded) {
            Spacer(modifier = Modifier.height(10.dp))

            // Filters card box (Search bar + selectors)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF091424)),
                border = borderStroke(Color(0xFF122C4E))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    // Search field
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Cari lokasi, kapal, pelapor, atau deskripsi...", fontSize = 12.sp, color = Color(0xFF425672)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .testTag("findings_search_field"),
                        singleLine = true,
                        colors = textFieldColors(),
                        shape = RoundedCornerShape(6.dp)
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // Selector fields row (Nama Kapal, Dari Tanggal, Sampai Tanggal)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Nama kapal dropdown selector
                        Box(modifier = Modifier.weight(1.2f)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF07101E))
                                    .border(1.dp, Color(0xFF162D4A), RoundedCornerShape(6.dp))
                                    .clickable { selectedShipDropdown = true }
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.DirectionsBoat, null, tint = BrandCyanNeon, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = selectedShipName,
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            DropdownMenu(
                                expanded = selectedShipDropdown,
                                onDismissRequest = { selectedShipDropdown = false },
                                modifier = Modifier.background(Color(0xFF0A1C2E))
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Semua Kapal", color = Color.White) },
                                    onClick = {
                                        selectedShipName = "Semua Kapal"
                                        selectedShipDropdown = false
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("MT SINDANG", color = Color.White) },
                                    onClick = {
                                        selectedShipName = "MT SINDANG"
                                        selectedShipDropdown = false
                                    }
                                )
                            }
                        }

                        // DARI TANGGAL chooser
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF07101E))
                                .border(1.dp, Color(0xFF162D4A), RoundedCornerShape(6.dp))
                                .clickable { /* Select Date From */ }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.DateRange, null, tint = Color.Gray, modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("DARI TGS", color = Color.Gray, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }

                        // SAMPAI TANGGAL chooser
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF07101E))
                                .border(1.dp, Color(0xFF162D4A), RoundedCornerShape(6.dp))
                                .clickable { /* Select Date To */ }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.DateRange, null, tint = Color.Gray, modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("SAMPAI TGS", color = Color.Gray, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Findings List view selection (If CLOSED is active, list is empty)
        if (selectedStatusTab == "CLOSED" || filteredFindings.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.CheckCircle, "Completed", tint = Color.Gray, modifier = Modifier.size(48.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Semua laporan temuan selesai dituntaskan.", color = Color.Gray, fontSize = 12.sp)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredFindings) { item ->
                    // Border warna per source temuan (spec D.3):
                    //   PATROL     → kuning (#D97706)
                    //   LAPOR_BARU → ungu (AlertPurpleLaporBaru)
                    //   SOS        → merah (AlertRedSOS)
                    val sourceBorder = when (item.source) {
                        "SOS" -> AlertRedSOS
                        "LAPOR_BARU" -> AlertPurpleLaporBaru
                        else -> Color(0xFFD97706)
                    }
                    val sourceLabel = when (item.source) {
                        "SOS" -> "SOS"
                        "LAPOR_BARU" -> "LAPOR BARU"
                        else -> "PATROLI"
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.openFindingDetail(item) }
                            .testTag("finding_item_card_${item.id}"),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F1E32)),
                        border = borderStroke(sourceBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Left Column (Details)
                            Column(
                                modifier = Modifier
                                    .weight(0.75f)
                                    .padding(end = 6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = item.title,
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    // Sumber tag — warna mengikuti source
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFF2E2010))
                                            .border(1.dp, sourceBorder, RoundedCornerShape(4.dp))
                                            .padding(horizontal = 6.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = sourceLabel,
                                            color = sourceBorder,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = item.vesselName,
                                    color = BrandCyanNeon,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = item.description,
                                    color = Color.LightGray,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                
                                // Reporter row + time pill
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Person, null, tint = Color.Gray, modifier = Modifier.size(12.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "OLEH CIPTO WELE WELE",
                                            color = Color.Gray,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                    
                                    val dateStr = java.text.SimpleDateFormat("dd/M/yyyy | HH.mm", java.util.Locale.getDefault()).format(java.util.Date(item.timestamp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFF13233C))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = dateStr,
                                            color = Color.Gray,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            // Right Column (Image Preview Thumbnail)
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF07101E))
                                    .border(1.dp, Color(0xFF1B3252), RoundedCornerShape(6.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (item.photoPath != null) {
                                    val file = remember(item.photoPath) { java.io.File(item.photoPath!!) }
                                    androidx.compose.foundation.Image(
                                        painter = coil.compose.rememberAsyncImagePainter(file),
                                        contentDescription = "Thumbnail",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    // Cloud/Rain generic weather graphic representing thumbnail or fallback icon
                                    Icon(
                                        imageVector = Icons.Default.Cloud,
                                        contentDescription = "No Photo",
                                        tint = Color(0xFF1C3456),
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Spacer(modifier = Modifier.height(110.dp))
                }
            }
        }
    }
}

// 9. Notifications view panel
@Composable
fun SystemNotificationsView(viewModel: PatrolViewModel) {
    val list by viewModel.notifications.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("notifications_panel")
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "SISTEM NOTIFIKASI PENDING, TEMUAN, & SOS",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = BrandCyanNeon,
            fontFamily = FontFamily.Monospace
        )
        Spacer(modifier = Modifier.height(10.dp))

        if (list.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text("Belum ada notifikasi darurat.", color = Color.Gray, fontSize = 13.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(list) { notif ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = when (notif.type) {
                                "SOS" -> Color(0xFF3F0A0A)
                                "TEMUAN" -> Color(0xFF261D05)
                                else -> Color(0xFF091629)
                            }
                        ),
                        border = borderStroke(
                            when (notif.type) {
                                "SOS" -> AlertRedSOS
                                "TEMUAN" -> AlertYellow
                                else -> Color(0xFF1E3A5F)
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = when (notif.type) {
                                    "SOS" -> Icons.Default.Emergency
                                    "TEMUAN" -> Icons.Default.Warning
                                    else -> Icons.Default.VerifiedUser
                                },
                                contentDescription = null,
                                tint = when (notif.type) {
                                    "SOS" -> AlertRedSOS
                                    "TEMUAN" -> AlertYellow
                                    else -> SafeGreenStatus
                                },
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(notif.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(notif.message, color = Color(0xFFD1DDEB), fontSize = 12.sp)
                                Spacer(modifier = Modifier.height(4.dp))
                                
                                val dateText = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(notif.timestamp)
                                Text("$dateText UTC Reference", color = Color.Gray, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
                item {
                    Spacer(modifier = Modifier.height(100.dp))
                }
            }
        }
    }
}

// ==========================================
// ADMIN WORKSPACE VIEWS
// ==========================================

@Composable
fun AdminReportScreen(
    viewModel: PatrolViewModel
) {
    var selectedShipForInfo by remember { mutableStateOf<String?>(null) }

    if (selectedShipForInfo != null) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { selectedShipForInfo = null }) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Kembali", tint = BrandCyanNeon)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text("Detail Info Kapal: $selectedShipForInfo", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }

            Box(modifier = Modifier.fillMaxSize()) {
                val liveCheckpoints by viewModel.checkpoints.collectAsStateWithLifecycle()
                val liveAmanCount = liveCheckpoints.count { it.status == "AMAN" }
                val liveTemuanCount = liveCheckpoints.count { it.status == "TEMUAN" }
                val liveMissedCount = liveCheckpoints.count { it.status == "PENDING" }
                
                val dateFormat = java.text.SimpleDateFormat("dd MMMM yyyy", java.util.Locale("id", "ID"))
                val currentDateStr = dateFormat.format(java.util.Date())
                
                val activeShift = HistoryShift(
                    dateText = currentDateStr,
                    shipName = "MT SINDANG",
                    shiftName = "Shift 2",
                    timeRangeText = "12:00 - 18:00",
                    weatherCondition = "Hujan Ringan",
                    weatherTemp = 32.3,
                    weatherWind = 12.8,
                    amanCount = liveAmanCount,
                    temuanCount = liveTemuanCount,
                    missedCount = liveMissedCount,
                    operatorName = "Cipto wele wele"
                )
                DetailRingkasanView(shift = activeShift, onBack = null)
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 16.dp)
        ) {
            Text(
                "Laporan Pemantauan",
                fontSize = 24.sp,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 16.dp)
            )

            Text(
                "DAFTAR PEMANTAUAN KAPAL LAY-UP",
                fontSize = 11.sp,
                color = BrandCyanNeon,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))

            // Ship 1: MT SINDANG (ON GOING)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selectedShipForInfo = "MT SINDANG" }
                    .padding(vertical = 6.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF071426)),
                border = borderStroke(Color(0xFF132A46))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.DirectionsBoat, null, tint = BrandCyanNeon, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("MT SINDANG", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF172D1E))
                                .border(1.dp, SafeGreenStatus, RoundedCornerShape(4.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("ON GOING", color = SafeGreenStatus, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Lokasi: Tanjung Priok Sisi Timur", color = Color.Gray, fontSize = 12.sp)
                    Text("Activity: Pemantauan Keamanan Dek Sekunder Jaga", color = Color.White, fontSize = 12.sp)
                }
            }

            // Ship 2: MT WAYAME (COMPLETED)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF050E1A)),
                border = borderStroke(Color(0xFF0F1E33))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.DirectionsBoat, null, tint = Color.Gray, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("MT WAYAME", color = Color.Gray, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF2E2E2E))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("COMPLETED", color = Color.Gray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Lokasi: Balikpapan Jetty II", color = Color.Gray, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun AdminDataUserScreen(viewModel: PatrolViewModel) {
    var selectedUserForDetail by remember { mutableStateOf<UserEntity?>(null) }
    val usersList by viewModel.allUsers.collectAsStateWithLifecycle()

    if (selectedUserForDetail != null) {
        // Refresh detail reference dynamically from DB flow in case state is updated
        val user = usersList.find { it.email == selectedUserForDetail!!.email } ?: selectedUserForDetail!!
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { selectedUserForDetail = null }) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Kembali", tint = BrandCyanNeon)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text("Detail Profil Pengguna", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF071426)),
                border = borderStroke(Color(0xFF132A46))
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(100.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF0D233A))
                            .border(2.dp, BrandCyanNeon, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Person, null, tint = BrandCyanNeon, modifier = Modifier.size(50.dp))
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Text(user.fullName, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("${user.role} | ${user.instansi}", color = BrandCyanNeon, fontSize = 14.sp)

                    Spacer(modifier = Modifier.height(24.dp))
                    HorizontalDivider(color = Color(0xFF102742))

                    DetailRowItem(label = "NAMA LENGKAP", value = user.fullName)
                    DetailRowItem(label = "NO. PEKERJA (WORKER ID)", value = user.workerId)
                    DetailRowItem(label = "EMAIL", value = user.email)
                    DetailRowItem(label = "TELEPON", value = user.phone)
                    DetailRowItem(label = "ROLE PERAN", value = user.role)
                    DetailRowItem(label = "INSTANSI", value = user.instansi)
                    DetailRowItem(label = "STATUS AKUN", value = if (user.isApproved) "MEMENUHI SYARAT (APPROVED)" else "PENDING")
                    DetailRowItem(label = "PENUGASAN KAPAL", value = user.vesselName ?: "BELUM DITUGASKAN")
                    DetailRowItem(label = "STATUS DINAS (DUTY STATUS)", value = user.dutyStatus ?: "OFF_DUTY")

                    // F.1/F.2 Accept/Decline action panel
                    if (!user.isApproved) {
                        Spacer(modifier = Modifier.height(20.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(
                                onClick = {
                                    viewModel.approveUser(user.email)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = SafeGreenStatus),
                                modifier = Modifier.weight(1f).testTag("approve_user_btn")
                            ) {
                                Text("APPROVE", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = {
                                    viewModel.declineUser(user.email)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AlertRedSOS),
                                modifier = Modifier.weight(1f).testTag("decline_user_btn")
                            ) {
                                Text("DECLINE", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Ship assignment action panel
                    if (user.isApproved && user.role == "PETUGAS") {
                        Spacer(modifier = Modifier.height(20.dp))
                        var showAssignDropdown by remember { mutableStateOf(false) }
                        val vessels by viewModel.allVessels.collectAsStateWithLifecycle()

                        Box {
                            Button(
                                onClick = { showAssignDropdown = true },
                                colors = ButtonDefaults.buttonColors(containerColor = BrandCyanNeon, contentColor = Color(0xFF031024)),
                                modifier = Modifier.fillMaxWidth().testTag("assign_vessel_btn")
                            ) {
                                Icon(Icons.Default.DirectionsBoat, null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (user.vesselName == null) "TUGASKAN KE KAPAL (ASSIGN)" else "PILIH KAPAL BARU",
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            DropdownMenu(
                                expanded = showAssignDropdown,
                                onDismissRequest = { showAssignDropdown = false },
                                modifier = Modifier.background(Color(0xFF0B1D35))
                            ) {
                                vessels.forEach { vessel ->
                                    DropdownMenuItem(
                                        text = { Text(vessel.name, color = Color.White) },
                                        onClick = {
                                            viewModel.assignUserToVessel(user.email, vessel.name)
                                            showAssignDropdown = false
                                        }
                                    )
                                }
                            }
                        }

                        if (user.vesselName != null) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    viewModel.unassignUserFromVessel(user.email)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF421C1C)),
                                modifier = Modifier.fillMaxWidth().testTag("unassign_user_btn")
                            ) {
                                Text("BEBASKAN TUGAS (UNASSIGN)", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Role management — admin bisa promote PETUGAS → PIC, atau demote PIC → PETUGAS.
                    // Admin tidak ditampilkan agar tidak ada self-demote tak sengaja.
                    if (user.isApproved && user.role != "ADMIN") {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (user.role == "PETUGAS") {
                                Button(
                                    onClick = { viewModel.setUserRole(user.email, "PIC") },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6D28D9)),
                                    modifier = Modifier.weight(1f).testTag("promote_pic_btn")
                                ) {
                                    Icon(Icons.Default.Star, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("JADIKAN PIC", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            } else if (user.role == "PIC") {
                                Button(
                                    onClick = { viewModel.setUserRole(user.email, "PETUGAS") },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF334155)),
                                    modifier = Modifier.weight(1f).testTag("demote_petugas_btn")
                                ) {
                                    Text("UBAH KE PETUGAS", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                "Data User Pengguna",
                fontSize = 24.sp,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 16.dp)
            )

            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(usersList) { item ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedUserForDetail = item },
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF071426)),
                        border = borderStroke(Color(0xFF132A46))
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF0D233A)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Person, null, tint = BrandCyanNeon, modifier = Modifier.size(20.dp))
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(item.fullName, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${item.role} | ${item.instansi}" + (if (item.vesselName != null) " (${item.vesselName})" else ""),
                                        color = Color.Gray,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (!item.isApproved) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFF332306))
                                            .border(1.dp, AlertYellow, RoundedCornerShape(4.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("REQ APPROVAL", color = AlertYellow, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                } else if (item.vesselName == null && item.role == "PETUGAS") {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFF3F1919))
                                            .border(1.dp, Color.Red, RoundedCornerShape(4.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("UNASSIGNED", color = Color.Red, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Icon(Icons.Default.KeyboardArrowRight, null, tint = BrandCyanNeon, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdminDataArmadaScreen(viewModel: PatrolViewModel) {
    var selectedShipForDetail by remember { mutableStateOf<String?>(null) }
    var selectedDetailTab by remember { mutableStateOf("DATA") }
    val vesselsList by viewModel.allVessels.collectAsStateWithLifecycle()
    
    var showAddVesselDialog by remember { mutableStateOf(false) }

    if (selectedShipForDetail != null) {
        val shipName = selectedShipForDetail!!
        val vesselObj = vesselsList.find { it.name == shipName }

        // Set activeVesselName in viewModel to match selected vessel for dynamic checkpoint and SOS filtering
        LaunchedEffect(shipName) {
            viewModel.activeVesselName.value = shipName
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { selectedShipForDetail = null }) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Kembali", tint = BrandCyanNeon)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text("Armada: $shipName", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF071426))
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                listOf("DATA", "KRU", "TITIK", "SOS", "DOKUMEN").forEach { tab ->
                    Column(
                        modifier = Modifier
                            .clickable { selectedDetailTab = tab }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = tab,
                            color = if (selectedDetailTab == tab) BrandCyanNeon else Color.Gray,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        if (selectedDetailTab == tab) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp, 2.dp)
                                    .background(BrandCyanNeon)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            when (selectedDetailTab) {
                "DATA" -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 4.dp)
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF091424)),
                            border = borderStroke(Color(0xFF132A46))
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                DetailRowItem("NAMA KAPAL", shipName)
                                DetailRowItem("KATEGORI / JENIS", vesselObj?.type ?: "Crude Oil Product Cargo Carrier")
                                DetailRowItem("PORT OF REGISTRY", "Jakarta, Indonesia")
                                DetailRowItem("BREADTH / LENGTH", "82.4 m / 18.5 m")
                                DetailRowItem("IMO NUMBER", "IMO 9726359")
                                DetailRowItem("TAHUN PEMBUATAN", "2018")
                            }
                        }

                        if (vesselObj != null) {
                            Spacer(modifier = Modifier.height(20.dp))
                            Button(
                                onClick = {
                                    viewModel.deleteVessel(vesselObj)
                                    selectedShipForDetail = null
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AlertRedSOS),
                                modifier = Modifier.fillMaxWidth().testTag("delete_vessel_btn")
                            ) {
                                Icon(Icons.Default.Delete, null, tint = Color.White)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("HAPUS KAPAL DARI ARMADA", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                "KRU" -> {
                    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
                    val crewList = remember(allUsers, shipName) {
                        allUsers.filter { it.vesselName == shipName }
                    }
                    // Hanya petugas yang sudah disetujui & status OFF_DUTY yang berhak di-assign.
                    val assignCandidates = remember(allUsers) {
                        allUsers.filter {
                            it.role == "PETUGAS" && it.isApproved && it.dutyStatus == "OFF_DUTY"
                        }
                    }

                    var showAssignPicker by remember { mutableStateOf(false) }

                    Column(modifier = Modifier.weight(1f)) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { showAssignPicker = true },
                                colors = ButtonDefaults.buttonColors(containerColor = BrandCyanNeon, contentColor = Color(0xFF031024)),
                                modifier = Modifier.fillMaxWidth().testTag("assign_petugas_to_vessel_btn"),
                                enabled = assignCandidates.isNotEmpty()
                            ) {
                                Icon(Icons.Default.PersonAdd, null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (assignCandidates.isEmpty())
                                        "TIDAK ADA PETUGAS OFF_DUTY"
                                    else
                                        "TUGASKAN PETUGAS (${assignCandidates.size} OFF_DUTY)",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            DropdownMenu(
                                expanded = showAssignPicker,
                                onDismissRequest = { showAssignPicker = false },
                                modifier = Modifier.background(Color(0xFF0B1D35))
                            ) {
                                assignCandidates.forEach { candidate ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(candidate.fullName, color = Color.White, fontWeight = FontWeight.Bold)
                                                Text(
                                                    "${candidate.instansi} · ${candidate.workerId}",
                                                    color = Color.Gray,
                                                    fontSize = 11.sp
                                                )
                                            }
                                        },
                                        onClick = {
                                            viewModel.assignUserToVessel(candidate.email, shipName)
                                            showAssignPicker = false
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        if (crewList.isEmpty()) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("Belum ada kru terdaftar atau ditugaskan di kapal ini.", color = Color.Gray, fontSize = 13.sp)
                            }
                        } else {
                            LazyColumn(modifier = Modifier.weight(1f)) {
                                items(crewList) { crew ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        colors = CardDefaults.cardColors(containerColor = Color(0xFF091424))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.Contacts, null, tint = BrandCyanNeon, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(crew.fullName, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                                Text("${crew.role} | Status: ${crew.dutyStatus ?: "OFF_DUTY"}", color = Color.Gray, fontSize = 11.sp)
                                            }
                                            // Tombol lepas tugas — kembalikan kru jadi OFF_DUTY.
                                            TextButton(onClick = { viewModel.unassignUserFromVessel(crew.email) }) {
                                                Text("LEPAS", color = AlertRedSOS, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                "TITIK" -> {
                    val checkpointsList by viewModel.checkpoints.collectAsStateWithLifecycle()
                    var showAddCheckpointDialog by remember { mutableStateOf(false) }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Checkpoints (${checkpointsList.size})", color = Color.White, fontWeight = FontWeight.Bold)
                            Button(
                                onClick = { showAddCheckpointDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = BrandCyanNeon, contentColor = Color(0xFF030D1B)),
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier.height(32.dp).testTag("add_checkpoint_vessel_btn")
                            ) {
                                Icon(Icons.Default.Add, null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("TAMBAH", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (checkpointsList.isEmpty()) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("Belum ada titik checkpoint kustom.", color = Color.Gray, fontSize = 13.sp)
                            }
                        } else {
                            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(checkpointsList) { item ->
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = CardDefaults.cardColors(containerColor = Color(0xFF091424))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(item.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                                Text("ID: ${item.id} | Status: ${item.status}", color = Color.Gray, fontSize = 11.sp)
                                            }
                                            IconButton(
                                                onClick = { viewModel.deleteCheckpoint(item) },
                                                modifier = Modifier.size(28.dp).testTag("delete_checkpoint_btn_${item.id}")
                                            ) {
                                                Icon(Icons.Default.Delete, "Delete", tint = AlertRedSOS, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showAddCheckpointDialog) {
                        var cpName by remember { mutableStateOf("") }
                        AlertDialog(
                            onDismissRequest = { showAddCheckpointDialog = false },
                            title = { Text("Tambah Titik Patroli Custom", color = Color.White, fontWeight = FontWeight.Bold) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Nama pos/lokasi untuk kapal $shipName:", color = Color.Gray)
                                    OutlinedTextField(
                                        value = cpName,
                                        onValueChange = { cpName = it },
                                        placeholder = { Text("cth: Tangga Utama Deck-A", color = Color.Gray) },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        if (cpName.isNotBlank()) {
                                            viewModel.addCheckpointToVessel(shipName, cpName)
                                            showAddCheckpointDialog = false
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = BrandCyanNeon)
                                ) {
                                    Text("SIMPAN", color = Color(0xFF030D1B), fontWeight = FontWeight.Bold)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showAddCheckpointDialog = false }) {
                                    Text("BATAL", color = Color.Gray)
                                }
                            },
                            containerColor = Color(0xFF0B1D35)
                        )
                    }
                }
                "SOS" -> {
                    val alertsList by viewModel.sosAlerts.collectAsStateWithLifecycle()
                    val allVessels by viewModel.allVessels.collectAsStateWithLifecycle()
                    val currentVesselRecord = remember(allVessels, shipName) {
                        allVessels.firstOrNull { it.name == shipName }
                    }
                    val shipSos = remember(alertsList, shipName) {
                        alertsList.filter { it.vesselName == shipName }
                    }

                    // Toggle "kapal ini berhak terima SOS" — A.5 requirement.
                    currentVesselRecord?.let { v ->
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF0B1D35))
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp).fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Terima Sinyal SOS",
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        if (v.receiveSos)
                                            "Kapal ini akan menerima alarm SOS dari kapal lain & internal."
                                        else
                                            "Kapal ini DIBISUKAN dari SOS antar-kapal (hanya internal).",
                                        color = Color.Gray,
                                        fontSize = 11.sp
                                    )
                                }
                                Switch(
                                    checked = v.receiveSos,
                                    onCheckedChange = { newValue ->
                                        viewModel.setVesselReceiveSos(v.name, newValue)
                                    }
                                )
                            }
                        }
                    }

                    if (shipSos.isEmpty()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.CheckCircle, "Safe", tint = SafeGreenStatus, modifier = Modifier.size(40.dp))
                                Spacer(modifier = Modifier.height(10.dp))
                                Text("Aman. Tidak ada sinyal SOS aktif terdeteksi.", color = Color.Gray, fontSize = 13.sp)
                            }
                        }
                    } else {
                        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(shipSos) { item ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = if (item.isResolved) Color(0xFF091712) else Color(0xFF240D0D))
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            if (item.isResolved) "🟢 SOS RESOLVED" else "🔴 SOS ALERT ACTIVE!",
                                            color = if (item.isResolved) SafeGreenStatus else AlertRedSOS,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("Lokasi: ${item.latitude}, ${item.longitude}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        Text("Pukul: ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(item.timestamp))}", color = Color.Gray, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                "DOKUMEN" -> {
                    val appDocs by viewModel.getDocumentsFlow(shipName).collectAsStateWithLifecycle(initialValue = emptyList())
                    var showUploadDocDialog by remember { mutableStateOf(false) }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Dokumen Kapal (${appDocs.size})", color = Color.White, fontWeight = FontWeight.Bold)
                            Button(
                                onClick = { showUploadDocDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = BrandCyanNeon, contentColor = Color(0xFF030D1B)),
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier.height(32.dp).testTag("upload_vessel_doc_btn")
                            ) {
                                Icon(Icons.Default.Add, null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("UNGOAH", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (appDocs.isEmpty()) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("Belum ada dokumen sertifikat kapal diunggah.", color = Color.Gray, fontSize = 13.sp)
                            }
                        } else {
                            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(appDocs) { doc ->
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = CardDefaults.cardColors(containerColor = Color(0xFF091424))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                                Icon(Icons.Default.Description, null, tint = BrandCyanNeon, modifier = Modifier.size(20.dp))
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Column {
                                                    Text(doc.docName, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                                    Text("PDF • ${doc.fileSize}", color = Color.Gray, fontSize = 10.sp)
                                                }
                                            }
                                            IconButton(
                                                onClick = { viewModel.deleteVesselDocument(doc) },
                                                modifier = Modifier.size(28.dp).testTag("delete_document_btn_${doc.id}")
                                            ) {
                                                Icon(Icons.Default.Delete, "Delete", tint = AlertRedSOS, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showUploadDocDialog) {
                        var docNameInput by remember { mutableStateOf("") }
                        var docSizeInput by remember { mutableStateOf("1.8 MB") }
                        AlertDialog(
                            onDismissRequest = { showUploadDocDialog = false },
                            title = { Text("Upload Dokumen Baru", color = Color.White, fontWeight = FontWeight.Bold) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Nama Sertifikat / Dokumen Kapal:", color = Color.Gray)
                                    OutlinedTextField(
                                        value = docNameInput,
                                        onValueChange = { docNameInput = it },
                                        placeholder = { Text("cth: Sertifikat Keselamatan Konstruksi Tanker", color = Color.Gray) },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text("Ukuran File (Simulated):", color = Color.Gray)
                                    OutlinedTextField(
                                        value = docSizeInput,
                                        onValueChange = { docSizeInput = it },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        if (docNameInput.isNotBlank()) {
                                            viewModel.addVesselDocument(shipName, docNameInput, docSizeInput)
                                            showUploadDocDialog = false
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = BrandCyanNeon)
                                ) {
                                    Text("UNGGAH", color = Color(0xFF030D1B), fontWeight = FontWeight.Bold)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showUploadDocDialog = false }) {
                                    Text("BATAL", color = Color.Gray)
                                }
                            },
                            containerColor = Color(0xFF0B1D35)
                        )
                    }
                }
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Data Armada Kapal",
                    fontSize = 24.sp,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )

                Button(
                    onClick = { showAddVesselDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandCyanNeon, contentColor = Color(0xFF030D1B)),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.height(36.dp).testTag("add_vessel_btn")
                ) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("TAMBAH", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (vesselsList.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("Belum ada kapal terdaftar di database.", color = Color.Gray, fontSize = 14.sp)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                    items(vesselsList) { item ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedShipForDetail = item.name },
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF071426)),
                            border = borderStroke(Color(0xFF132A46))
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.DirectionsBoat, null, tint = BrandCyanNeon, modifier = Modifier.size(24.dp))
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(item.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                        Text(item.type, color = Color.Gray, fontSize = 11.sp)
                                    }
                                }
                                Icon(Icons.Default.KeyboardArrowRight, null, tint = BrandCyanNeon, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddVesselDialog) {
        var vName by remember { mutableStateOf("") }
        var vType by remember { mutableStateOf("Crude Oil Product Cargo Carrier") }
        AlertDialog(
            onDismissRequest = { showAddVesselDialog = false },
            title = { Text("Tambah Kapal Baru Utama", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nama Kapal Armada:", color = Color.Gray)
                    OutlinedTextField(
                        value = vName,
                        onValueChange = { vName = it },
                        placeholder = { Text("cth: MT WAYAME", color = Color.Gray) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Jenis/Kategori Kapal:", color = Color.Gray)
                    OutlinedTextField(
                        value = vType,
                        onValueChange = { vType = it },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (vName.isNotBlank()) {
                            viewModel.addVessel(vName, vType)
                            showAddVesselDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandCyanNeon)
                ) {
                    Text("TAMBAH", color = Color(0xFF030D1B), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddVesselDialog = false }) {
                    Text("BATAL", color = Color.Gray)
                }
            },
            containerColor = Color(0xFF0B1D35)
        )
    }
}

@Composable
fun DetailRowItem(label: String, value: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        Text(label, color = Color(0xFF6B82A6), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(3.dp))
        Text(value, color = Color.White, fontSize = 14.sp)
    }
}
