package com.example

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.example.notify.NotificationHelper
import com.example.work.ShiftScheduler
import com.example.ui.screens.FindingsFormScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.PatrolDashboardScreen
import com.example.ui.screens.RegisterScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.PatrolViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: PatrolViewModel by viewModels()

    private val requestNotifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(
                this,
                "Notifikasi SOS & alarm tidak aktif. Aktifkan di Settings agar bisa menerima peringatan darurat.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // Phase 7: Location permission
    private var locationPermissionGranted = false
    private var locationPermanentlyDenied = false

    private val requestLocationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        locationPermissionGranted = fineGranted || coarseGranted
        if (locationPermissionGranted) {
            viewModel.startLocationUpdates()
        } else {
            // Check if permanently denied
            val shouldShowRationale = shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
            if (!shouldShowRationale) {
                locationPermanentlyDenied = true
            }
        }
    }

    private fun ensureLocationPermission() {
        val fineGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            locationPermissionGranted = true
            viewModel.startLocationUpdates()
        } else {
            requestLocationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun ensureNotificationPermission() {
        // Pastikan 3 channel notifikasi siap dipakai (idempoten).
        NotificationHelper.ensureChannels(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ensureNotificationPermission()
        ensureLocationPermission()
        // Jadwalkan reminder pending checkpoint (1 jam sebelum batas) + auto rollover shift
        // di 06/12/18. Idempoten — REPLACE policy menjamin tidak duplikat.
        ShiftScheduler.scheduleAll(applicationContext)

        setContent {
            MyApplicationTheme {
                // Collect states from the central Unified state engine
                val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
                val activeCheckpointForCamera by viewModel.activeCheckpointForCamera.collectAsStateWithLifecycle()
                val capturedPhotoPath by viewModel.capturedPhotoPath.collectAsStateWithLifecycle()
                val cameraMode by viewModel.cameraMode.collectAsStateWithLifecycle()
                val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()

                // Toast notifier
                val context = this@MainActivity
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    viewModel.toastMessage.collect { msg ->
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }

                // Phase 7.8: Permanently denied location permission — show persistent toast on first compose
                if (locationPermanentlyDenied && currentScreen !in setOf("login", "register")) {
                    LaunchedEffect(Unit) {
                        Toast.makeText(
                            context,
                            "Izin lokasi diperlukan. Aktifkan di Pengaturan perangkat.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }

                // Semua layar operasional wajib punya sesi user valid agar tidak jatuh ke profil fallback.
                if (currentUser == null && currentScreen !in setOf("login", "register")) {
                    LoginScreen(
                        viewModel = viewModel,
                        modifier = Modifier.fillMaxSize()
                    )
                    return@MyApplicationTheme
                }

                // Architectural Router Switch
                when (currentScreen) {
                    "login" -> {
                        LoginScreen(
                            viewModel = viewModel,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    
                    "register" -> {
                        RegisterScreen(
                            viewModel = viewModel,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    
                    "patrol" -> {
                        if (activeCheckpointForCamera != null && cameraMode == "TEMUAN" && capturedPhotoPath != null) {
                            FindingsFormScreen(
                                viewModel = viewModel,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            PatrolDashboardScreen(
                                viewModel = viewModel,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    "lapor_baru" -> {
                        com.example.ui.screens.LaporBaruScreen(
                            viewModel = viewModel,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    "aman_detail" -> {
                        com.example.ui.screens.AmanDetailScreen(
                            viewModel = viewModel,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    "temuan_detail" -> {
                        com.example.ui.screens.TemuanDetailScreen(
                            viewModel = viewModel,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}
