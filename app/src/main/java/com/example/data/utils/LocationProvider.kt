package com.example.data.utils

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class LocationProvider(context: Context) {
    private val fusedClient = LocationServices.getFusedLocationProviderClient(context)
    private val _lastLocation = MutableStateFlow<Location?>(null)
    val lastLocation: StateFlow<Location?> = _lastLocation

    private val locationRequest = LocationRequest.Builder(
        Priority.PRIORITY_HIGH_ACCURACY, 5000L
    ).setMinUpdateIntervalMillis(2000L).build()

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            if (loc.accuracy <= 50f) {
                _lastLocation.value = loc
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startUpdates() {
        fusedClient.requestLocationUpdates(locationRequest, callback, Looper.getMainLooper())
    }

    fun stopUpdates() {
        fusedClient.removeLocationUpdates(callback)
    }

    fun getCurrentFix(): Location? {
        val loc = _lastLocation.value ?: return null
        val ageMs = System.currentTimeMillis() - loc.time
        return if (ageMs <= 60_000L) loc else null
    }
}
