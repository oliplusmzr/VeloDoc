package com.oli88.officereader.util

import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight, allocation-conscious formatting helpers for file sizes and timestamps.
 */
object FileFormatters {

    private const val KILOBYTE = 1024L
    private const val MEGABYTE = KILOBYTE * 1024L
    private const val GIGABYTE = MEGABYTE * 1024L

    private val cachedDateFormatter = object : ThreadLocal<Pair<Locale, DateFormat>>() {}

    fun formatFileSize(bytes: Long, locale: Locale = Locale.getDefault()): String {
        if (bytes < 0L) return "0 B"
        return when {
            bytes < KILOBYTE -> "$bytes B"
            bytes < MEGABYTE -> String.format(locale, "%.1f KB", bytes / KILOBYTE.toDouble())
            bytes < GIGABYTE -> String.format(locale, "%.1f MB", bytes / MEGABYTE.toDouble())
            else -> String.format(locale, "%.2f GB", bytes / GIGABYTE.toDouble())
        }
    }

    fun formatLastModified(timestampMillis: Long, locale: Locale = Locale.getDefault()): String {
        val cached = cachedDateFormatter.get()
        val formatter = if (cached != null && cached.first == locale) {
            cached.second
        } else {
            DateFormat.getDateInstance(DateFormat.MEDIUM, locale).also { created ->
                cachedDateFormatter.set(locale to created)
            }
        }
        return formatter.format(Date(timestampMillis))
    }
}
