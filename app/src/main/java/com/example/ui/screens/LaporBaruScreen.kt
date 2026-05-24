package com.example.ui.screens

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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import com.example.data.local.CheckpointEntity
import com.example.ui.theme.AlertYellow
import com.example.ui.theme.BrandCyanNeon
import com.example.ui.theme.BrandNavyBgd
import com.example.ui.viewmodel.PatrolViewModel
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LaporBaruScreen(
    viewModel: PatrolViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val photoPath by viewModel.laporBaruPhotoPath.collectAsStateWithLifecycle()
    val locType by viewModel.laporBaruLocationType.collectAsStateWithLifecycle()
    val selectedCp by viewModel.laporBaruSelectedCheckpoint.collectAsStateWithLifecycle()
    val manualLoc by viewModel.laporBaruManualLocation.collectAsStateWithLifecycle()
    val desc by viewModel.laporBaruDesc.collectAsStateWithLifecycle()
    val cause by viewModel.laporBaruCause.collectAsStateWithLifecycle()
    val followup by viewModel.laporBaruFollowup.collectAsStateWithLifecycle()
    val checkpointsList by viewModel.checkpoints.collectAsStateWithLifecycle()

    var dropdownExpanded by remember { mutableStateOf(false) }
    var targetPhotoFile by remember { mutableStateOf<File?>(null) }
    val thumbnailScope = rememberCoroutineScope()

    val cameraLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            targetPhotoFile?.let { file ->
                viewModel.laporBaruPhotoPath.value = file.absolutePath
                thumbnailScope.launch {
                    com.example.data.utils.ImageUtils.createThumbnail(context, file.absolutePath)
                }
            }
        }
    }

    val triggerCamera = {
        try {
            val photoFile = File(
                context.cacheDir,
                "lapor_baru_${System.currentTimeMillis()}.jpg"
            )
            targetPhotoFile = photoFile
            val authority = "${context.packageName}.fileprovider"
            val photoUri = androidx.core.content.FileProvider.getUriForFile(context, authority, photoFile)
            cameraLauncher.launch(photoUri)
        } catch (e: Exception) {
            android.util.Log.e("LaporBaruScreen", "Gagal membuka kamera native", e)
            android.widget.Toast.makeText(context, "Kamera tidak dapat diakses", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BrandNavyBgd)
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Header (Image 3 style with simple back chevron)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { 
                        viewModel.setScreen("patrol")
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0C1929))
                        .border(1.dp, Color(0xFF1E2F46), CircleShape)
                        .testTag("lapor_baru_back_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = BrandCyanNeon,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "FORM TEMUAN",
                        color = BrandCyanNeon,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Lapor Baru",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Divider(color = Color(0xFF13233C), thickness = 1.dp)
            Spacer(modifier = Modifier.height(16.dp))

            // Box: UNGGAH FOTO TEMUAN (Dashed Border)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF091424))
                    .clickable { triggerCamera() }
                    .testTag("lapor_baru_camera_box"),
                contentAlignment = Alignment.Center
            ) {
                if (photoPath != null) {
                    val file = remember(photoPath) { File(photoPath!!) }
                    Image(
                        painter = rememberAsyncImagePainter(file),
                        contentDescription = "Foto Temuan",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    // Dim overlay with edit icon
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.4f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.PhotoCamera, null, tint = Color.White, modifier = Modifier.size(28.dp))
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("UBAH FOTO TEMUAN", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    // Draw dashed border on canvas
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRoundRect(
                            color = Color(0xFFD97706),
                            style = Stroke(
                                width = 2f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                            )
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoCamera,
                            contentDescription = "Camera",
                            tint = Color(0xFFD97706),
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "UNGGAH FOTO TEMUAN",
                            color = Color(0xFFD97706),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "OPSIONAL",
                            color = Color.Gray,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Toggle Buttons: LOKASI DAFTAR & LOKASI MANUAL
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = { viewModel.laporBaruLocationType.value = "DAFTAR" },
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("lapor_baru_btn_daftar"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (locType == "DAFTAR") Color.Transparent else Color(0xFF071424)
                    ),
                    shape = RoundedCornerShape(8.dp),
                    border = borderStroke(if (locType == "DAFTAR") Color(0xFFD97706) else Color(0xFF13233C))
                ) {
                    Text(
                        "LOKASI DAFTAR",
                        color = if (locType == "DAFTAR") Color(0xFFD97706) else Color.Gray,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Button(
                    onClick = { viewModel.laporBaruLocationType.value = "MANUAL" },
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("lapor_baru_btn_manual"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (locType == "MANUAL") Color.Transparent else Color(0xFF071424)
                    ),
                    shape = RoundedCornerShape(8.dp),
                    border = borderStroke(if (locType == "MANUAL") Color(0xFFD97706) else Color(0xFF13233C))
                ) {
                    Text(
                        "LOKASI MANUAL",
                        color = if (locType == "MANUAL") Color(0xFFD97706) else Color.Gray,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Location Input Fields based on toggle selection
            Text(
                text = "LOKASI TEMUAN",
                color = BrandCyanNeon,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(bottom = 6.dp)
            )

            if (locType == "DAFTAR") {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF071424))
                            .border(1.dp, Color(0xFF122E52), RoundedCornerShape(8.dp))
                            .clickable { dropdownExpanded = true }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = selectedCp?.title ?: "Pilih lokasi checkpoint...",
                            color = if (selectedCp != null) Color.White else Color(0xFF4B5E7A),
                            fontSize = 14.sp
                        )
                    }

                    DropdownMenu(
                        expanded = dropdownExpanded,
                        onDismissRequest = { dropdownExpanded = false },
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .background(Color(0xFF0C1D33))
                            .border(1.dp, Color(0xFF1B3654))
                    ) {
                        checkpointsList.forEach { cp ->
                            DropdownMenuItem(
                                text = { Text(cp.title, color = Color.White) },
                                onClick = {
                                    viewModel.laporBaruSelectedCheckpoint.value = cp
                                    dropdownExpanded = false
                                }
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "DROPDOWN INI MENGAMBIL DAFTAR CHECKPOINT KAPAL DAN WAJIB DIPILIH.",
                    fontSize = 9.sp,
                    color = BrandCyanNeon,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            } else {
                OutlinedTextField(
                    value = manualLoc,
                    onValueChange = { viewModel.laporBaruManualLocation.value = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lapor_baru_input_manual_loc"),
                    placeholder = { Text("Ketik nama / detail lokasi manual...", color = Color(0xFF4B5E7A)) },
                    singleLine = true,
                    colors = textFieldColors(),
                    shape = RoundedCornerShape(8.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // "DESKRIPSI TEMUAN" field
            Text(
                text = "DESKRIPSI TEMUAN",
                color = BrandCyanNeon,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            OutlinedTextField(
                value = desc,
                onValueChange = { viewModel.laporBaruDesc.value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp)
                    .testTag("lapor_baru_input_desc"),
                placeholder = { Text("Jelaskan detail temuan...", color = Color(0xFF4B5E7A)) },
                maxLines = 4,
                singleLine = false,
                colors = textFieldColors(),
                shape = RoundedCornerShape(8.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            // "PENYEBAB KEJADIAN" field
            Text(
                text = "PENYEBAB KEJADIAN",
                color = BrandCyanNeon,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            OutlinedTextField(
                value = cause,
                onValueChange = { viewModel.laporBaruCause.value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp)
                    .testTag("lapor_baru_input_cause"),
                placeholder = { Text("Apa indikasi penyebabnya...", color = Color(0xFF4B5E7A)) },
                maxLines = 4,
                singleLine = false,
                colors = textFieldColors(),
                shape = RoundedCornerShape(8.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            // "TINDAK LANJUT AWAL" field
            Text(
                text = "TINDAK LANJUT AWAL",
                color = BrandCyanNeon,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            OutlinedTextField(
                value = followup,
                onValueChange = { viewModel.laporBaruFollowup.value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp)
                    .testTag("lapor_baru_input_followup"),
                placeholder = { Text("Tindakan awal yang sudah dilakukan...", color = Color(0xFF4B5E7A)) },
                maxLines = 4,
                singleLine = false,
                colors = textFieldColors(),
                shape = RoundedCornerShape(8.dp)
            )

            Spacer(modifier = Modifier.height(28.dp))

            // "SIMPAN" button with Disk/Check visual style
            Button(
                onClick = { viewModel.submitLaporBaru() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("lapor_baru_save_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF855A1A)),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Save,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "SIMPAN",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            TextButton(
                onClick = { viewModel.setScreen("patrol") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lapor_baru_cancel_link")
            ) {
                Text(
                    text = "Batal",
                    color = Color.Gray,
                    fontSize = 13.sp
                )
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

private fun borderStroke(color: Color) = androidx.compose.foundation.BorderStroke(1.dp, color)
