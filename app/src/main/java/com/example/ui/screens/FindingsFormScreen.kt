package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AlertYellow
import com.example.ui.theme.BrandCyanNeon
import com.example.ui.theme.BrandNavyBgd
import com.example.ui.viewmodel.PatrolViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FindingsFormScreen(
    viewModel: PatrolViewModel,
    modifier: Modifier = Modifier
) {
    val checkpoint by viewModel.activeCheckpointForCamera.collectAsStateWithLifecycle()
    val photoPath by viewModel.capturedPhotoPath.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var thumbPath by remember(photoPath) {
        mutableStateOf(com.example.data.utils.ImageUtils.getExistingThumbnailPath(photoPath))
    }
    LaunchedEffect(photoPath) {
        if (thumbPath == null) {
            thumbPath = com.example.data.utils.ImageUtils.getOrCreateThumbnail(context, photoPath)
        }
    }
    
    // Controlled textflow
    val desc by viewModel.currentFindingDescription.collectAsStateWithLifecycle()
    val cause by viewModel.currentFindingCause.collectAsStateWithLifecycle()
    val followup by viewModel.currentFindingFollowup.collectAsStateWithLifecycle()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BrandNavyBgd)
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Header (Image 5 style)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "FORMULIR PATROLI",
                        color = BrandCyanNeon,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = checkpoint?.title ?: "Kondisi personel",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Alert Capsule ("TEMUAN") and Close Button
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF2C1E07))
                            .border(1.dp, AlertYellow, RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "TEMUAN",
                            color = AlertYellow,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    // Circle Close Icon (Image 5)
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF16253B))
                            .clickable { viewModel.closeCamera() }
                            .testTag("findings_close_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Embedded Photo Preview Thumbnail (Image 5 image scale style)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF0F1B2A))
                    .border(1.dp, Color(0xFF203553), RoundedCornerShape(8.dp))
                    .testTag("incident_photo_thumbnail"),
                contentAlignment = Alignment.Center
            ) {
                if (thumbPath != null) {
                    val file = remember(thumbPath) { java.io.File(thumbPath) }
                    androidx.compose.foundation.Image(
                        painter = coil.compose.rememberAsyncImagePainter(file),
                        contentDescription = "Foto Temuan",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                    )
                } else {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(Color(0xFF0F1E2A))
                    }
                    
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = AlertYellow,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "CITRA TEMUAN DIUNGGAH (VERIFIED)",
                            color = Color.LightGray,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Form Fields Configuration matching Image 5
            
            // 1. DESKRIPSI TEMUAN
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
                onValueChange = { viewModel.currentFindingDescription.value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp)
                    .testTag("finding_input_desc"),
                placeholder = { Text("Jelaskan detail temuan...", color = Color(0xFF4B5E7A)) },
                maxLines = 4,
                singleLine = false,
                colors = textFieldColors(),
                shape = RoundedCornerShape(8.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            // 2. PENYEBAB KEJADIAN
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
                onValueChange = { viewModel.currentFindingCause.value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp)
                    .testTag("finding_input_cause"),
                placeholder = { Text("Apa indikasi penyebabnya...", color = Color(0xFF4B5E7A)) },
                maxLines = 4,
                singleLine = false,
                colors = textFieldColors(),
                shape = RoundedCornerShape(8.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            // 3. TINDAK LANJUT
            Text(
                text = "TINDAK LANJUT",
                color = BrandCyanNeon,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            OutlinedTextField(
                value = followup,
                onValueChange = { viewModel.currentFindingFollowup.value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp)
                    .testTag("finding_input_followup"),
                placeholder = { Text("Tindakan / Update...", color = Color(0xFF4B5E7A)) },
                maxLines = 4,
                singleLine = false,
                colors = textFieldColors(),
                shape = RoundedCornerShape(8.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Golden Sync Laporan Button (Image 5 theme)
            Button(
                onClick = { viewModel.submitTemuan() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("finding_submit_button"),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706)),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Send,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "SYNC LAPORAN",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Cancel trigger link
            TextButton(
                onClick = { viewModel.closeCamera() },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("finding_cancel_link")
            ) {
                Text(
                    text = "Batalkan & Kembali",
                    color = Color.Gray,
                    fontSize = 13.sp
                )
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun textFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedContainerColor = Color(0xFF071424),
    unfocusedContainerColor = Color(0xFF040E1B),
    focusedBorderColor = BrandCyanNeon,
    unfocusedBorderColor = Color(0xFF122E52)
)
