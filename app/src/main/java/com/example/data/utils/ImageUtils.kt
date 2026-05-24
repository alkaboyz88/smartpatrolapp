package com.example.data.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object ImageUtils {
    private const val TAG = "ImageUtils"

    /**
     * Calculates the sample size to scale down the image to fit the requested dimensions.
     */
    private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
        val (height: Int, width: Int) = options.run { outHeight to outWidth }
        var inSampleSize = 1

        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    /**
     * Compresses the original high-resolution image to a lightweight compressed thumbnail JPEG.
     */
    suspend fun createThumbnail(context: Context, originalPath: String): String? = withContext(Dispatchers.IO) {
        createThumbnailBlocking(originalPath)
    }

    private fun createThumbnailBlocking(originalPath: String): String? {
        return try {
            val originalFile = File(originalPath)
            if (!originalFile.exists()) {
                Log.w(TAG, "Original file does not exist: $originalPath")
                return null
            }

            // Target max width/height for thumbnail (300px for efficient display)
            val reqWidth = 300
            val reqHeight = 300

            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(originalPath, options)

            options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight)
            options.inJustDecodeBounds = false

            val bitmap = BitmapFactory.decodeFile(originalPath, options) ?: return null
            
            val thumbFile = File(originalFile.parent, "thumb_" + originalFile.name)
            FileOutputStream(thumbFile).use { out ->
                // Compress bitmap to JPEG with 70% quality
                bitmap.compress(Bitmap.CompressFormat.JPEG, 70, out)
            }
            bitmap.recycle()

            Log.i(TAG, "Successfully created thumbnail: ${thumbFile.absolutePath}")
            thumbFile.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create thumbnail from: $originalPath", e)
            null
        }
    }

    /**
     * Helper to get the thumbnail file path for a given high-res path.
     * If the thumbnail doesn't exist, it generates it asynchronously or synchronously as a fallback.
     */
    fun getExistingThumbnailPath(originalPath: String?): String? {
        if (originalPath.isNullOrBlank()) return null
        
        // Handle mock/simulated paths
        if (originalPath.startsWith("simulated_") || !originalPath.contains("/")) {
            return originalPath
        }

        val originalFile = File(originalPath)
        if (!originalFile.exists()) return originalPath

        val thumbFile = File(originalFile.parent, "thumb_" + originalFile.name)
        if (thumbFile.exists()) {
            return thumbFile.absolutePath
        }

        return null
    }

    suspend fun getOrCreateThumbnail(context: Context, originalPath: String?): String? = withContext(Dispatchers.IO) {
        getExistingThumbnailPath(originalPath) ?: originalPath?.let { createThumbnailBlocking(it) }
    }
}
