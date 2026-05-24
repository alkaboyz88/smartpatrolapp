package com.example.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.auth.AuthAccessPolicy
import com.example.ui.theme.*
import com.example.ui.viewmodel.PatrolViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegisterScreen(
    viewModel: PatrolViewModel,
    modifier: Modifier = Modifier
) {
    // Collect StateFlow inputs from ViewModel
    val name by viewModel.regName.collectAsStateWithLifecycle()
    val instansi by viewModel.regInstansi.collectAsStateWithLifecycle()
    val workerId by viewModel.regWorkerId.collectAsStateWithLifecycle()
    val email by viewModel.regEmail.collectAsStateWithLifecycle()
    val password by viewModel.regPassword.collectAsStateWithLifecycle()
    val confirmPassword by viewModel.regPasswordConfirm.collectAsStateWithLifecycle()
    val phone by viewModel.regPhone.collectAsStateWithLifecycle()
    val photoPath by viewModel.regPhotoPath.collectAsStateWithLifecycle()

    var passwordVisibility by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showPendingDialog by remember { mutableStateOf(false) }

    val gradientBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF020914),
            Color(0xFF081426),
            Color(0xFF0F2644)
        )
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(gradientBrush)
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            // Custom Headings
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { viewModel.setScreen("login") },
                    modifier = Modifier.testTag("back_to_login")
                ) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text(
                    text = "Registrasi Anggota",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Profile Photo Circle Placeholder (Image 2 style)
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF051121))
                    .border(2.dp, Brush.linearGradient(listOf(BrandCyanNeon, BrandCyanAccent)), CircleShape)
                    .clickable {
                        // Simulate taking profile photo
                        viewModel.regPhotoPath.value = "avatar_jaga.jpg"
                    }
                    .testTag("register_photo_picker"),
                contentAlignment = Alignment.Center
            ) {
                if (photoPath != null) {
                    // Display mock photo indicator
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = "Photo captured",
                        tint = SafeGreenStatus,
                        modifier = Modifier.size(36.dp)
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Default.PhotoCamera,
                            contentDescription = null,
                            tint = BrandCyanNeon,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "FOTO",
                            color = BrandCyanAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Input Fields Configuration
            // 1. NAMA LENGKAP
            TextLabel("NAMA LENGKAP")
            OutlinedTextField(
                value = name,
                onValueChange = { viewModel.regName.value = it },
                modifier = Modifier.fillMaxWidth().testTag("reg_name"),
                placeholder = { Text("Masukkan nama lengkap", color = Color(0xFF4B5E7A)) },
                leadingIcon = { Icon(Icons.Default.Person, null, tint = BrandCyanAccent) },
                singleLine = true,
                colors = outlinedColors(),
                shape = RoundedCornerShape(8.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Yellow Notice Box (Image 2 style)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF1E2112))
                    .border(1.dp, Color(0xFF3F3510), RoundedCornerShape(8.dp))
                    .padding(12.dp)
            ) {
                Text(
                    text = "Registrasi publik hanya membuat akun autentikasi dan profil onboarding terbatas. Role, approval, assignment kapal, dan akses operasional ditentukan Admin maksimal 1 x 24 jam setelah registrasi.",
                    color = AlertYellow,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 2. INSTANSI and NOMOR PEKERJA Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    TextLabel("INSTANSI")
                    OutlinedTextField(
                        value = instansi,
                        onValueChange = { viewModel.regInstansi.value = it },
                        modifier = Modifier.fillMaxWidth().testTag("reg_instansi"),
                        placeholder = { Text("BUJP", color = Color(0xFF4B5E7A)) },
                        singleLine = true,
                        colors = outlinedColors(),
                        shape = RoundedCornerShape(8.dp)
                    )
                }

                Column(modifier = Modifier.weight(1.2f)) {
                    TextLabel("NOMOR PEKERJA")
                    OutlinedTextField(
                        value = workerId,
                        onValueChange = { viewModel.regWorkerId.value = it },
                        modifier = Modifier.fillMaxWidth().testTag("reg_worker_id"),
                        placeholder = { Text("Contoh: PKJ-00124", color = Color(0xFF4B5E7A)) },
                        singleLine = true,
                        colors = outlinedColors(),
                        shape = RoundedCornerShape(8.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 3. ALAMAT EMAIL
            TextLabel("ALAMAT EMAIL")
            OutlinedTextField(
                value = email,
                onValueChange = { viewModel.regEmail.value = it },
                modifier = Modifier.fillMaxWidth().testTag("reg_email"),
                placeholder = { Text("nama@domain.com", color = Color(0xFF4B5E7A)) },
                leadingIcon = { Icon(Icons.Default.Email, null, tint = BrandCyanAccent) },
                singleLine = true,
                colors = outlinedColors(),
                shape = RoundedCornerShape(8.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            // 4. PASSWORD
            TextLabel("PASSWORD")
            OutlinedTextField(
                value = password,
                onValueChange = { viewModel.regPassword.value = it },
                modifier = Modifier.fillMaxWidth().testTag("reg_password"),
                placeholder = { Text("********", color = Color(0xFF4B5E7A)) },
                leadingIcon = { Icon(Icons.Default.Lock, null, tint = BrandCyanAccent) },
                trailingIcon = {
                    IconButton(onClick = { passwordVisibility = !passwordVisibility }) {
                        Icon(
                            imageVector = if (passwordVisibility) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = "Toggle",
                            tint = BrandCyanAccent
                        )
                    }
                },
                visualTransformation = if (passwordVisibility) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true,
                colors = outlinedColors(),
                shape = RoundedCornerShape(8.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            // 5. KONFIRMASI PASSWORD
            TextLabel("KONFIRMASI PASSWORD")
            OutlinedTextField(
                value = confirmPassword,
                onValueChange = { viewModel.regPasswordConfirm.value = it },
                modifier = Modifier.fillMaxWidth().testTag("reg_password_confirm"),
                placeholder = { Text("********", color = Color(0xFF4B5E7A)) },
                leadingIcon = { Icon(Icons.Default.Lock, null, tint = BrandCyanAccent) },
                visualTransformation = if (passwordVisibility) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true,
                colors = outlinedColors(),
                shape = RoundedCornerShape(8.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            // 6. NO TELPON & Bottom-right sensitive callout Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1.3f)) {
                    TextLabel("NO TELPON")
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { viewModel.regPhone.value = it },
                        modifier = Modifier.fillMaxWidth().testTag("reg_phone"),
                        placeholder = { Text("0812...", color = Color(0xFF4B5E7A)) },
                        leadingIcon = { Icon(Icons.Default.Phone, null, tint = BrandCyanAccent) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        colors = outlinedColors(),
                        shape = RoundedCornerShape(8.dp)
                    )
                }

                // Sensitive callout Box
                Box(
                    modifier = Modifier
                        .weight(1.5f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF071B2F))
                        .border(1.dp, Color(0xFF163C61), RoundedCornerShape(8.dp))
                        .padding(8.dp)
                ) {
                    Text(
                        text = "Data sensitif seperti alamat, tanggal lahir, dan kontak darurat akan diisi setelah akun operasional disetujui admin.",
                        color = Color(0xFF00E1D9),
                        fontSize = 10.sp,
                        lineHeight = 14.sp
                    )
                }
            }

            // Error Display
            errorMessage?.let { msg ->
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = msg,
                    color = AlertRedSOS,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Create Account Button (Blue)
            Button(
                onClick = {
                    viewModel.performRegister(
                        onSuccess = {
                            errorMessage = null
                            showPendingDialog = true
                        },
                        onError = { err -> errorMessage = err }
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("register_submit_button"),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00A2C9)),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = "BUAT AKUN BARU",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    letterSpacing = 0.5.sp
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Back to Login Link
            Text(
                text = "Sudah mempunyai akun? Login disini",
                color = Color(0xFF6B82A6),
                fontSize = 13.sp,
                modifier = Modifier
                    .clickable { viewModel.setScreen("login") }
                    .padding(8.dp)
                    .testTag("goto_login_link"),
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(32.dp))
        }

        if (showPendingDialog) {
            AlertDialog(
                onDismissRequest = { },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showPendingDialog = false
                            viewModel.setScreen("login")
                        },
                        modifier = Modifier.testTag("registration_pending_confirm")
                    ) {
                        Text("Kembali ke Login")
                    }
                },
                title = { Text("Registrasi Terkirim") },
                text = {
                    Text(
                        text = AuthAccessPolicy.REGISTRATION_PENDING_NOTICE,
                        lineHeight = 20.sp
                    )
                }
            )
        }
    }
}

@Composable
fun TextLabel(text: String) {
    Text(
        text = text,
        color = BrandCyanNeon,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 5.dp, top = 2.dp),
        textAlign = TextAlign.Start
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun outlinedColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedContainerColor = Color(0xFF081426),
    unfocusedContainerColor = Color(0xFF051020),
    focusedBorderColor = BrandCyanNeon,
    unfocusedBorderColor = Color(0xFF162D4A)
)
