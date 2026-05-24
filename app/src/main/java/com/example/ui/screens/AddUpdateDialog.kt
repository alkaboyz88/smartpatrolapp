package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun AddUpdateDialog(
    onDismiss: () -> Unit,
    onConfirm: (text: String, photoPath: String?) -> Unit,
    onTakePhoto: (() -> Unit)? = null
) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tambah Update") },
        text = {
            Column {
                Text("Masukkan update progress (1-1000 karakter):")
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 1000) text = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    placeholder = { Text("Deskripsi update...") }
                )
                if (onTakePhoto != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(onClick = onTakePhoto) {
                        Text("\uD83D\uDCF7 Ambil Foto Dokumentasi")
                    }
                }
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (text.isBlank()) {
                    error = "Teks update tidak boleh kosong."
                } else {
                    onConfirm(text, null)
                }
            }) { Text("Simpan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}
