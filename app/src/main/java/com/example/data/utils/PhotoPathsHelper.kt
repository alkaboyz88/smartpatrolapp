package com.example.data.utils

import org.json.JSONArray

object PhotoPathsHelper {
    fun parsePhotoPathsJson(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).map { array.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun toPhotoPathsJson(paths: List<String>): String {
        val array = JSONArray()
        paths.forEach { array.put(it) }
        return array.toString()
    }

    fun appendPhoto(existingJson: String?, newPath: String): String {
        val paths = parsePhotoPathsJson(existingJson).toMutableList()
        paths.add(newPath)
        return toPhotoPathsJson(paths)
    }

    fun photoCount(json: String?): Int = parsePhotoPathsJson(json).size
}
