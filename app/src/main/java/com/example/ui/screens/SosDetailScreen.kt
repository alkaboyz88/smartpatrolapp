package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.local.SosAlertEntity
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun SosDetailScreen(sos: SosAlertEntity, onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Detail SOS", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(16.dp))
        DetailRow("Pengirim", sos.senderName)
        DetailRow("Kapal", sos.vesselName)
        DetailRow("Waktu", SimpleDateFormat("dd MMM yyyy HH:mm:ss", Locale("id", "ID")).format(Date(sos.timestamp)))
        DetailRow("Latitude", "%.6f".format(sos.latitude))
        DetailRow("Longitude", "%.6f".format(sos.longitude))
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onBack, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Kembali")
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text("$label: ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
