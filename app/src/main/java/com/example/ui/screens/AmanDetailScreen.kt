package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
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
fun AmanDetailScreen(
    viewModel: PatrolViewModel,
    modifier: Modifier = Modifier
) {
    val checkpoint by viewModel.selectedCheckpointForDetail.collectAsStateWithLifecycle()
    val context = LocalContext.current
    
    val weatherLoading by viewModel.weatherLoading.collectAsStateWithLifecycle()
    val weatherText by viewModel.weatherCondition.collectAsStateWithLifecycle()
    val weatherTemp by viewModel.weatherTemp.collectAsStateWithLifecycle()
    val weatherWind by viewModel.weatherWind.collectAsStateWithLifecycle()

    checkpoint?.let { cp ->
        val hasGps = cp.latitude != null && cp.longitude != null
        val lat = cp.latitude ?: 0.0
        val lon = cp.longitude ?: 0.0
        val timestampText = remember(cp.timestamp) {
            val t = cp.timestamp ?: System.currentTimeMillis()
            SimpleDateFormat("d/M/yyyy HH.mm", Locale.getDefault()).format(Date(t)) + " WIB"
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "Laporan Aman",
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
                            modifier = Modifier.testTag("delete_report_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Hapus Laporan",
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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // PHOTO HEADER BLOCK (Image 1 style)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, Color(0xFF1E2E4A), RoundedCornerShape(12.dp))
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
                            contentDescription = "Foto Laporan",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        // High-fidelity graphic representation when no file is present
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFF0F1A2A))
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val strokeWidth = 1f
                                val gridSpacing = 30.dp.toPx()
                                for (x in 0..size.width.toInt() step gridSpacing.toInt()) {
                                    drawLine(
                                        color = Color(0xFF16253D),
                                        start = Offset(x.toFloat(), 0f),
                                        end = Offset(x.toFloat(), size.height),
                                        strokeWidth = strokeWidth
                                    )
                                }
                                for (y in 0..size.height.toInt() step gridSpacing.toInt()) {
                                    drawLine(
                                        color = Color(0xFF16253D),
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
                                    imageVector = Icons.Default.PhotoCamera,
                                    contentDescription = null,
                                    tint = BrandCyanNeon.copy(alpha = 0.5f),
                                    modifier = Modifier.size(52.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Inspeksi Visual Selesai",
                                    color = Color(0xFF6B7280),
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
                                    colors = listOf(Color.Transparent, Color(0xBE030D1B)),
                                    startY = 150f
                                )
                            )
                    )

                    // AMAN & Laporan Titik badges
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = Color(0xFF0B3A23),
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, SafeGreenStatus)
                        ) {
                            Text(
                                text = "AMAN",
                                color = Color(0xFF4ADE80),
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }

                        Surface(
                            color = Color(0xFF132B3F),
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, BrandCyanAccent)
                        ) {
                            Text(
                                text = "Laporan Titik",
                                color = BrandCyanNeon,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Info: Checkpoint Title & Timing inside header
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
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = timestampText,
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                    }

                    // Floating Operator Box (Image 1 style)
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp),
                        color = Color(0xFF0A1526).copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, Color(0xFF23354B)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = viewModel.currentUser.value?.fullName ?: "Cipto wele wele",
                                color = BrandCyanNeon,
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

                // Thumbnail Strip and Extra Camera indicator (Requirement 3 style)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val file = remember(cp.photoPath) {
                        if (cp.photoPath != null && !cp.photoPath.startsWith("simulated_")) {
                            File(context.filesDir, cp.photoPath)
                        } else null
                    }
                    if (file != null && file.exists()) {
                        Image(
                            painter = rememberAsyncImagePainter(file),
                            contentDescription = "Aman Mini Thumbnail",
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, SafeGreenStatus, RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF0C241B))
                                .border(1.dp, SafeGreenStatus, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = SafeGreenStatus,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Dotted visual card launcher
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF131D2E))
                            .border(
                                width = 1.dp,
                                color = BrandCyanAccent,
                                shape = RoundedCornerShape(8.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoCamera,
                            contentDescription = null,
                            tint = BrandCyanNeon,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // GPS CARD
                Card(
                    colors = CardDefaults.cardColors(containerColor = BrandNavyCard),
                    border = BorderStroke(1.dp, Color(0xFF1A2F4C)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Text(
                            text = "GPS LOKASI",
                            color = BrandCyanNeon,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = "GPS",
                                    tint = BrandCyanAccent,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (hasGps) String.format(Locale.getDefault(), "%.6f, %.6f", lat, lon) else "GPS tidak tersedia",
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // MAPS Action Button
                            if (hasGps) {
                                OutlinedButton(
                                    onClick = {
                                        try {
                                            val geoUri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(Laporan+Aman)")
                                            val intent = Intent(Intent.ACTION_VIEW, geoUri)
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lon"))
                                            context.startActivity(webIntent)
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = BrandCyanNeon),
                                    border = BorderStroke(1.dp, BrandCyanAccent.copy(alpha = 0.5f)),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.height(36.dp)
                                ) {
                                    Text("MAPS", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(13.dp))
                                }
                            }
                        }

                        Text(
                            text = "GPS perangkat saat sync laporan",
                            color = Color(0xFF6B7D9E),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(start = 30.dp, top = 2.dp)
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // High-Fidelity Custom Styled Map Canvas Block (Image 1 style)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF0B1726))
                                .border(1.dp, Color(0xFF162B45), RoundedCornerShape(8.dp))
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                // Draw stylized grid layout mimicking roads
                                val strokeWidth = 2f
                                val gridColor = Color(0xFF1E3553)
                                
                                // Draw some angled lines representing sea channels/streets
                                drawLine(gridColor, Offset(0f, 40f), Offset(size.width, 140f), strokeWidth = 1.5f)
                                drawLine(gridColor, Offset(100f, 0f), Offset(300f, size.height), strokeWidth = 2.5f)
                                drawLine(gridColor, Offset(size.width - 150f, 0f), Offset(size.width - 250f, size.height), strokeWidth = 1.5f)
                                drawLine(gridColor, Offset(0f, size.height - 30f), Offset(size.width, size.height - 90f), strokeWidth = 2f)
                                
                                // Draw a river shape or sea lane
                                val path = androidx.compose.ui.graphics.Path().apply {
                                    moveTo(0f, 80f)
                                    quadraticTo(size.width / 2f, 180f, size.width, 90f)
                                }
                                drawPath(
                                    path = path,
                                    color = Color(0xFF104A66).copy(alpha = 0.3f),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 24f)
                                )

                                // Draw center pin point
                                drawCircle(
                                    color = AlertRedSOS,
                                    radius = 8f,
                                    center = Offset(size.width / 2f, size.height / 2f)
                                )
                                drawCircle(
                                    color = AlertRedSOS.copy(alpha = 0.3f),
                                    radius = 18f,
                                    center = Offset(size.width / 2f, size.height / 2f)
                                )
                            }

                            // Google Maps brand snippet in corner
                            Text(
                                text = "Google",
                                color = Color(0xFFB0C4DE).copy(alpha = 0.6f),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(8.dp)
                            )
                        }
                    }
                }

                // KONDISI WEATHER CARD
                Card(
                    colors = CardDefaults.cardColors(containerColor = BrandNavyCard),
                    border = BorderStroke(1.dp, Color(0xFF1A2F4C)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "KONDISI",
                                    color = BrandCyanNeon,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF132B3F)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Cloud,
                                            contentDescription = null,
                                            tint = BrandCyanNeon,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = if (weatherText.isNotBlank()) weatherText else if (weatherLoading) "Memuat..." else "-",
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            // Weather stats on right
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("🌡 TEMP", color = Color(0xFF8F9BB3), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = if (weatherTemp.isNotBlank()) weatherTemp else "-",
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .height(30.dp)
                                        .width(1.dp)
                                        .background(Color(0xFF1A2F4C))
                                )
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("🛩 ANGIN", color = Color(0xFF8F9BB3), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = if (weatherWind.isNotBlank()) weatherWind else "-",
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Snapshot cuaca saat sync laporan",
                            color = Color(0xFF6B7D9E),
                            fontSize = 11.sp
                        )
                    }
                }

                // CATATAN CARD
                Card(
                    colors = CardDefaults.cardColors(containerColor = BrandNavyCard),
                    border = BorderStroke(1.dp, Color(0xFF1A1F26)),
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
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = SafeGreenStatus,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "CATATAN",
                                color = SafeGreenStatus,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Checkpoint dilaporkan dalam kondisi aman.",
                            color = Color.White,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }
    }
}
