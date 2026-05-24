package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.utils.PhotoPathsHelper
import java.io.File

@Composable
fun PhotoGrid(photoPathsJson: String?, modifier: Modifier = Modifier) {
    val paths = PhotoPathsHelper.parsePhotoPathsJson(photoPathsJson)
    if (paths.isEmpty()) return

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = modifier.heightIn(max = 300.dp),
        contentPadding = PaddingValues(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items(paths) { path ->
            val thumbPath = com.example.data.utils.ImageUtils.getExistingThumbnailPath(path) ?: path
            AsyncImage(
                model = File(thumbPath),
                contentDescription = "Foto dokumentasi",
                modifier = Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )
        }
    }
}
