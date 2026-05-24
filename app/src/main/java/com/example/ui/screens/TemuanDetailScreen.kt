package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import com.example.data.local.CheckpointEntity
import com.example.ui.theme.*
import com.example.ui.viewmodel.PatrolViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemuanDetailScreen(
    viewModel: PatrolViewModel,
    modifier: Modifier = Modifier
) {
    val checkpoint by viewModel.selectedCheckpointForDetail.collectAsStateWithLifecycle()
    val updates by viewModel.findingUpdates.collectAsStateWithLifecycle()
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Current Active Tab (0: UPDATE, 1: DOKUMENTASI, 2: INFO 5W1H)
    var selectedTab by remember { mutableStateOf(0) }
    
    // Add Update Dialog Visibility
    var showAddUpdateDialog by remember { mutableStateOf(false) }
    
    // Local list of documentation photos (allows adding more photos to grid interactively)
    var additionalPhotos by remember { mutableStateOf(listOf<String>()) }

    checkpoint?.let { cp ->
        val timestampText = remember(cp.timestamp) {
            val t = cp.timestamp ?: System.currentTimeMillis()
            SimpleDateFormat("d/M/yyyy HH.mm", Locale.getDefault()).format(Date(t)) + " WIB"
        }

        val cpUpdates = remember(updates, cp.id) {
            updates.filter { it.checkpointId == cp.id }.sortedByDescending { it.timestamp }
        }

        val currentStatus = remember(cpUpdates) {
            if (cpUpdates.isNotEmpty()) cpUpdates.first().status else "OPEN"
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "Laporan Temuan",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { viewModel.setScreen("patrol") }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Kembali",
                                tint = Color.White
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { viewModel.deleteCheckpointReport(cp.id) },
                            modifier = Modifier.testTag("delete_temuan_report_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Hapus Laporan Temuan",
                                tint = AlertRedSOS
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = BrandNavySolid
                    )
                )
            },
            containerColor = BrandNavyBgd,
            modifier = modifier
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                // PHOTO HEADER BLOCK (Image 2 style)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp))
                        .border(1.dp, Color(0xFF1E2E4A), RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp))
                ) {
                    val file = remember(cp.photoPath) {
                        if (cp.photoPath != null && !cp.photoPath.startsWith("simulated_")) {
                            val f = File(cp.photoPath)
                            if (f.isAbsolute) f else File(context.filesDir, cp.photoPath)
                        } else null
                    }

                    if (file != null && file.exists()) {
                        Image(
                            painter = rememberAsyncImagePainter(file),
                            contentDescription = "Foto Temuan",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        // Futuristic custom layout for simulated/empty finding photos
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFF241505))
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val strokeWidth = 1f
                                val gridSpacing = 30.dp.toPx()
                                for (x in 0..size.width.toInt() step gridSpacing.toInt()) {
                                    drawLine(
                                        color = Color(0xFF33200B),
                                        start = Offset(x.toFloat(), 0f),
                                        end = Offset(x.toFloat(), size.height),
                                        strokeWidth = strokeWidth
                                    )
                                }
                                for (y in 0..size.height.toInt() step gridSpacing.toInt()) {
                                    drawLine(
                                        color = Color(0xFF33200B),
                                        start = Offset(0f, y.toFloat()),
                                        end = Offset(size.width, y.toFloat()),
                                        strokeWidth = strokeWidth
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = AlertYellow.copy(alpha = 0.5f),
                                    modifier = Modifier.size(52.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Dokumentasi Temuan",
                                    color = Color(0xFF9E8F7A),
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }

                    // Foreground darker gradient overlay
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color(0xDE030D1B)),
                                    startY = 120f
                                )
                            )
                    )

                    // TEMUAN badge
                    Surface(
                        color = Color(0xFF3C3005),
                        shape = RoundedCornerShape(4.dp),
                        border = BorderStroke(1.dp, AlertYellow),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "TEMUAN",
                            color = AlertYellow,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    // Info check name
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = cp.title,
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Floating Operator Box
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp),
                        color = Color(0xFF0F1A2A).copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, Color(0xFF23354B)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = viewModel.currentUser.value?.fullName ?: "Cipto wele wele",
                                color = AlertYellow,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = timestampText,
                                color = Color(0xFF8F9BB3),
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                // TAB ROW NAVIGATION HEADER (Image 2 style)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BrandNavySolid),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    val tabs = listOf("UPDATE", "DOKUMENTASI", "INFO (5W1H)")
                    tabs.forEachIndexed { index, title ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedTab = index }
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = title,
                                    color = if (selectedTab == index) BrandCyanNeon else Color(0xFF6B7D9E),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                // Underline indicator matching Image 2
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.5f)
                                        .height(2.dp)
                                        .background(if (selectedTab == index) BrandCyanNeon else Color.Transparent)
                                )
                            }
                        }
                    }
                }

                // TAB CONTENTS
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(BrandNavyBgd)
                ) {
                    when (selectedTab) {
                        0 -> { // UPDATE TAB
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                // STATUS TERKINI CARD
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = BrandNavyCard),
                                    border = BorderStroke(1.dp, Color(0xFF1E2E4A)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "STATUS TERKINI",
                                            color = BrandCyanNeon,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 1.sp
                                        )
                                        
                                        Surface(
                                            color = if (currentStatus == "CLOSED") Color(0xFF0C241B) else Color(0xFF3C2C07),
                                            shape = RoundedCornerShape(4.dp),
                                            border = BorderStroke(1.dp, if (currentStatus == "CLOSED") SafeGreenStatus else AlertYellow)
                                        ) {
                                            Text(
                                                text = currentStatus,
                                                color = if (currentStatus == "CLOSED") Color(0xFF4ADE80) else AlertYellow,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }

                                // G.1/G.2 PIC Action Panel to Close Finding
                                if ((currentUser?.role == "PIC" || currentUser?.role == "ADMIN") && currentStatus != "CLOSED") {
                                    var showCloseConfirmDialog by remember { mutableStateOf(false) }
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0D251C)),
                                        border = BorderStroke(1.dp, SafeGreenStatus.copy(alpha = 0.5f)),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(14.dp)) {
                                            Text(
                                                text = "AKSI PERSON IN CHARGE (PIC)",
                                                color = Color(0xFF4ADE80),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 1.sp
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text(
                                                text = "Sebagai PIC, Anda berwenang menyelesaikan & menutup laporan temuan perbaikan ini.",
                                                color = Color.Gray,
                                                fontSize = 11.sp
                                            )
                                            Spacer(modifier = Modifier.height(12.dp))
                                            Button(
                                                onClick = { showCloseConfirmDialog = true },
                                                colors = ButtonDefaults.buttonColors(containerColor = SafeGreenStatus),
                                                shape = RoundedCornerShape(6.dp),
                                                modifier = Modifier.fillMaxWidth().testTag("pic_resolve_button")
                                            ) {
                                                Icon(Icons.Default.CheckCircle, null, tint = Color.White)
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text("SELESAIKAN TEMUAN (CLOSE)", color = Color.White, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }

                                    if (showCloseConfirmDialog) {
                                        var picCloseNotes by remember { mutableStateOf("") }
                                        AlertDialog(
                                            onDismissRequest = { showCloseConfirmDialog = false },
                                            title = { Text("Penyelesaian Temuan (Close)", color = Color.White, fontWeight = FontWeight.Bold) },
                                            text = {
                                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Text(
                                                        text = "Anda menyatakan temuan ini telah diperbaiki dengan aman & layak dinilai selesai. Berikan evaluasi akhir:",
                                                        color = Color.Gray,
                                                        fontSize = 12.sp
                                                    )
                                                    OutlinedTextField(
                                                        value = picCloseNotes,
                                                        onValueChange = { picCloseNotes = it },
                                                        placeholder = { Text("Tulis rekomendasi/catatan evaluasi penutupan...", color = Color.Gray) },
                                                        colors = OutlinedTextFieldDefaults.colors(
                                                            focusedTextColor = Color.White,
                                                            unfocusedTextColor = Color.White
                                                        ),
                                                        modifier = Modifier.fillMaxWidth().height(90.dp)
                                                    )
                                                }
                                            },
                                            confirmButton = {
                                                Button(
                                                    onClick = {
                                                        viewModel.closeFinding(cp.id, picCloseNotes)
                                                        viewModel.addFindingUpdate(cp.id, "PIC Menandai Penyelesaian Temuan: $picCloseNotes", "CLOSED")
                                                        showCloseConfirmDialog = false
                                                    },
                                                    colors = ButtonDefaults.buttonColors(containerColor = SafeGreenStatus)
                                                ) {
                                                    Text("SELESAI & TUTUP", fontWeight = FontWeight.Bold)
                                                }
                                            },
                                            dismissButton = {
                                                TextButton(onClick = { showCloseConfirmDialog = false }) {
                                                    Text("BATAL", color = Color.Gray)
                                                }
                                            },
                                            containerColor = Color(0xFF0D1D35)
                                        )
                                    }
                                }

                                // RIWAYAT UPDATE BLOCK
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = BrandNavyCard),
                                    border = BorderStroke(1.dp, Color(0xFF152233)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Assignment,
                                                contentDescription = null,
                                                tint = BrandCyanAccent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "RIWAYAT UPDATE",
                                                color = BrandCyanNeon,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 1.sp
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(14.dp))

                                        // Linear History list
                                        if (cpUpdates.isEmpty()) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 32.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "Belum ada update progres.",
                                                    color = Color(0xFF5A6A80),
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        } else {
                                            Column(
                                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                cpUpdates.forEachIndexed { i, up ->
                                                    val updateTime = SimpleDateFormat("d/M/yyyy HH.mm", Locale.getDefault()).format(Date(up.timestamp)) + " WIB"
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                                    ) {
                                                        // Vertical Timeline Bullet Design
                                                        Column(
                                                            horizontalAlignment = Alignment.CenterHorizontally
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(12.dp)
                                                                    .clip(CircleShape)
                                                                    .background(if (up.status == "CLOSED") SafeGreenStatus else AlertYellow)
                                                            )
                                                            if (i < cpUpdates.size - 1) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .width(2.dp)
                                                                        .height(36.dp)
                                                                        .background(Color(0xFF1E2E4A))
                                                                )
                                                            }
                                                        }

                                                        // Info body
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Row(
                                                                modifier = Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.SpaceBetween
                                                            ) {
                                                                Text(
                                                                    text = up.operatorName,
                                                                    color = BrandCyanNeon,
                                                                    fontSize = 12.sp,
                                                                    fontWeight = FontWeight.Bold
                                                                )
                                                                Text(
                                                                    text = up.status,
                                                                    color = if (up.status == "CLOSED") Color(0xFF4ADE80) else AlertYellow,
                                                                    fontSize = 10.sp,
                                                                    fontWeight = FontWeight.Bold
                                                                )
                                                            }
                                                            Spacer(modifier = Modifier.height(2.dp))
                                                            Text(
                                                                text = up.text,
                                                                color = Color.White,
                                                                fontSize = 13.sp
                                                            )
                                                            Spacer(modifier = Modifier.height(2.dp))
                                                            Text(
                                                                text = updateTime,
                                                                color = Color(0xFF5A6A80),
                                                                fontSize = 10.sp
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                // + TAMBAH UPDATE ACTION BUTTON (Image 2 style)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.Transparent)
                                        .border(
                                            1.dp,
                                            BrandCyanAccent.copy(alpha = 0.6f),
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable { showAddUpdateDialog = true }
                                        .testTag("add_update_button_holder"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = null,
                                            tint = BrandCyanNeon,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "TAMBAH UPDATE",
                                            color = BrandCyanNeon,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.5.sp
                                        )
                                    }
                                }
                            }
                        }

                        1 -> { // DOKUMENTASI TAB (Grid of photos)
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "FOTO DOKUMENTASI",
                                        color = BrandCyanNeon,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    
                                    // Interactive fake photo capture helper
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color(0xFF132B3F))
                                            .clickable {
                                                val mockPhotoNum = additionalPhotos.size + 1
                                                additionalPhotos = additionalPhotos + "simulated_doc_photo_$mockPhotoNum"
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Default.AddAPhoto, null, tint = BrandCyanNeon, modifier = Modifier.size(13.dp))
                                        Text("FOTO BARU", color = BrandCyanNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                val allPhotos = remember(cp.photoPath, additionalPhotos) {
                                    val list = mutableListOf<String>()
                                    if (cp.photoPath != null) list.add(cp.photoPath)
                                    list.addAll(additionalPhotos)
                                    list
                                }

                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(2),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.fillMaxWidth().weight(1f)
                                ) {
                                    items(allPhotos) { photoPath ->
                                        Card(
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, Color(0xFF1A2F4C)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(130.dp)
                                        ) {
                                            Box(modifier = Modifier.fillMaxSize()) {
                                                val localFile = if (!photoPath.startsWith("simulated_")) {
                                                    val f = File(photoPath)
                                                    if (f.isAbsolute) f else File(context.filesDir, photoPath)
                                                } else null

                                                if (localFile != null && localFile.exists()) {
                                                    Image(
                                                        painter = rememberAsyncImagePainter(localFile),
                                                        contentDescription = "Dokumentasi",
                                                        modifier = Modifier.fillMaxSize(),
                                                        contentScale = ContentScale.Crop
                                                    )
                                                } else {
                                                    // Beautiful stylized mock
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .background(Color(0xFF0A1424)),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            Icons.Default.PhotoCamera,
                                                            null,
                                                            tint = BrandCyanNeon,
                                                            modifier = Modifier.size(24.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        2 -> { // INFO (5W1H) TAB — sekarang editable untuk PETUGAS kapal sama
                            // Spec D.4: What/Why/How bisa di-edit petugas di kapal tersebut.
                            // Where/When/Who tetap read-only (data immutable: GPS, timestamp, reporter).
                            val canEdit5W1H = run {
                                val u = currentUser
                                u != null && (
                                    u.role == "ADMIN" || u.role == "PIC" ||
                                        (u.role == "PETUGAS" && u.vesselName == cp.vesselName)
                                    )
                            }
                            var editingMode by remember(cp.id) { mutableStateOf(false) }
                            var editWhat by remember(cp.id) { mutableStateOf(cp.findingDescription ?: cp.title) }
                            var editWhy by remember(cp.id) { mutableStateOf(cp.findingCause ?: "") }
                            var editHow by remember(cp.id) { mutableStateOf(cp.findingFollowup ?: "") }

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.Info, null, tint = BrandCyanAccent, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "ANALISIS TEMUAN 5W1H",
                                        color = BrandCyanNeon,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.5.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (canEdit5W1H) {
                                        TextButton(
                                            onClick = {
                                                if (editingMode) {
                                                    // Simpan
                                                    viewModel.updateFinding5W1H(
                                                        checkpointId = cp.id,
                                                        what = editWhat,
                                                        why = editWhy,
                                                        how = editHow
                                                    )
                                                }
                                                editingMode = !editingMode
                                            }
                                        ) {
                                            Text(
                                                if (editingMode) "SIMPAN" else "EDIT",
                                                color = if (editingMode) SafeGreenStatus else BrandCyanNeon,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                }

                                @Composable
                                fun readonlyCard(question: String, category: String, answer: String) {
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = BrandNavyCard),
                                        border = BorderStroke(1.dp, Color(0xFF1E2E4A)),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(text = question, color = AlertYellow, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            Text(text = category, color = Color(0xFF6B7D9E), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text(text = answer, color = Color.White, fontSize = 13.sp)
                                        }
                                    }
                                }

                                @Composable
                                fun editableCard(
                                    question: String,
                                    category: String,
                                    value: String,
                                    onChange: (String) -> Unit
                                ) {
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = BrandNavyCard),
                                        border = BorderStroke(1.dp, if (editingMode) BrandCyanNeon else Color(0xFF1E2E4A)),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(text = question, color = AlertYellow, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            Text(text = category, color = Color(0xFF6B7D9E), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Spacer(modifier = Modifier.height(6.dp))
                                            if (editingMode) {
                                                OutlinedTextField(
                                                    value = value,
                                                    onValueChange = onChange,
                                                    colors = OutlinedTextFieldDefaults.colors(
                                                        focusedBorderColor = BrandCyanNeon,
                                                        unfocusedBorderColor = Color(0xFF2E4057),
                                                        focusedTextColor = Color.White,
                                                        unfocusedTextColor = Color.White
                                                    ),
                                                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                                )
                                            } else {
                                                Text(text = value.ifBlank { "(belum diisi)" }, color = Color.White, fontSize = 13.sp)
                                            }
                                        }
                                    }
                                }

                                editableCard(
                                    "WHAT (Apa Temuannya?)",
                                    "Judul & Deskripsi",
                                    editWhat
                                ) { editWhat = it }
                                readonlyCard(
                                    "WHERE (Di mana Lokasinya?)",
                                    "Posisi Koordinat & Titik",
                                    "${cp.title} (${String.format(Locale.getDefault(), "%.6f, %.6f", cp.latitude ?: -6.1023, cp.longitude ?: 106.8851)})"
                                )
                                readonlyCard("WHEN (Kapan Terjadinya?)", "NTP Synchronized Waktu", timestampText)
                                readonlyCard(
                                    "WHO (Siapa Yang Melaporkan?)",
                                    "Nama Petugas Operator",
                                    viewModel.currentUser.value?.fullName ?: "—"
                                )
                                editableCard(
                                    "WHY (Mengapa Terjadi?)",
                                    "Akar Masalah (Root Cause)",
                                    editWhy
                                ) { editWhy = it }
                                editableCard(
                                    "HOW (Bagaimana Penanganannya?)",
                                    "Tindakan Perbaikan (Corrective Action)",
                                    editHow
                                ) { editHow = it }
                            }
                        }
                    }
                }
            }
        }
    }

    // Modal dialogue to input progress update
    if (showAddUpdateDialog && checkpoint != null) {
        var noteText by remember { mutableStateOf("") }
        var statusChoice by remember { mutableStateOf("OPEN") }
        
        AlertDialog(
            onDismissRequest = { showAddUpdateDialog = false },
            title = {
                Text(
                    "Tambah Update Progres",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Catatan Progress / Tindakan", color = Color(0xFF94A3B8)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = BrandCyanNeon,
                            unfocusedBorderColor = Color(0xFF2E4057),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        placeholder = { Text("Deskripsikan perbaikan / progress terbaru...", color = Color.Gray, fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth().height(100.dp)
                    )

                    Column {
                        Text(
                            "STATUS TERKINI",
                            color = BrandCyanNeon,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { statusChoice = "OPEN" }
                            ) {
                                RadioButton(
                                    selected = statusChoice == "OPEN",
                                    onClick = { statusChoice = "OPEN" },
                                    colors = RadioButtonDefaults.colors(selectedColor = AlertYellow)
                                )
                                Text("OPEN (Belum Selesai)", color = Color.White, fontSize = 12.sp)
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { statusChoice = "CLOSED" }
                            ) {
                                RadioButton(
                                    selected = statusChoice == "CLOSED",
                                    onClick = { statusChoice = "CLOSED" },
                                    colors = RadioButtonDefaults.colors(selectedColor = SafeGreenStatus)
                                )
                                Text("CLOSED (Selesai)", color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (noteText.isNotBlank()) {
                            viewModel.addFindingUpdate(checkpoint!!.id, noteText, statusChoice)
                            showAddUpdateDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandCyanNeon, contentColor = Color(0xFF030D1B))
                ) {
                    Text("SIMPAN", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddUpdateDialog = false }) {
                    Text("BATAL", color = Color.Gray)
                }
            },
            containerColor = Color(0xFF0D1D35),
            shape = RoundedCornerShape(12.dp)
        )
    }
}
