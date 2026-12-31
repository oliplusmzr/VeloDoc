package com.oli88.officereader.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lightweight utility for measuring and safely clearing the app's cache directory on Dispatchers.IO.
 */
object CacheManager {

    suspend fun calculateCacheSizeBytes(context: Context): Long {
        val cacheDir = context.applicationContext.cacheDir
        return withContext(Dispatchers.IO) {
            computeDirectorySize(cacheDir)
        }
    }

    suspend fun clearCache(context: Context): Long {
        val cacheDir = context.applicationContext.cacheDir
        return withContext(Dispatchers.IO) {
            cacheDir.listFiles()?.forEach { child ->
                deleteRecursivelySafe(child)
            }
            computeDirectorySize(cacheDir)
        }
    }

    private fun computeDirectorySize(file: File?): Long {
        if (file == null || !file.exists()) return 0L
        if (file.isFile) return file.length()
        var total = 0L
        val children = file.listFiles() ?: return 0L
        for (child in children) {
            total += computeDirectorySize(child)
        }
        return total
    }

    private fun deleteRecursivelySafe(file: File) {
        try {
            if (file.isDirectory) {
                file.listFiles()?.forEach { child ->
                    deleteRecursivelySafe(child)
                }
            }
            file.delete()
        } catch (_: Exception) {
            // Skip any file currently locked by the OS.
        }
    }
}
