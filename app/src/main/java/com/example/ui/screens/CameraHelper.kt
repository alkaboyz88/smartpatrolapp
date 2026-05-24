package com.example.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import java.io.File

data class CameraState(
    val photoUri: Uri? = null,
    val photoPath: String? = null
)

@Composable
fun rememberCameraLauncher(
    context: Context,
    onPhotoCaptured: (String) -> Unit
): Pair<ManagedActivityResultLauncher<Uri, Boolean>, () -> Uri?> {
    var currentPhotoPath by remember { mutableStateOf<String?>(null) }
    var currentUri by remember { mutableStateOf<Uri?>(null) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success && currentPhotoPath != null) {
            onPhotoCaptured(currentPhotoPath!!)
        } else {
            // Task 6.7: Camera cancelled — delete temp file
            currentPhotoPath?.let { path ->
                try { File(path).delete() } catch (_: Exception) {}
            }
        }
        currentPhotoPath = null
        currentUri = null
    }

    val createUri: () -> Uri? = {
        val photoFile = File(context.filesDir, "photo_${System.currentTimeMillis()}.jpg")
        currentPhotoPath = photoFile.absolutePath
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
        currentUri = uri
        uri
    }

    return Pair(launcher, createUri)
}
