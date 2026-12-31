package com.oli88.officereader.util

import android.content.Context
import android.util.Log
import com.oli88.officereader.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Debug-only, thread-safe rolling file logger (capped at ~256 KB in cacheDir).
 * All methods are no-ops in release builds.
 */
object AppLogger {

    const val LOG_FILE_NAME = "velodoc_debug.log"
    private const val MAX_LOG_BYTES = 256 * 1024L
    private const val TRIM_TARGET_BYTES = 128 * 1024

    private val fileLock = Any()
    private val crashHandlerInstalled = AtomicBoolean(false)

    @Volatile
    private var logFile: File? = null

    private val timestampFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat {
            return SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        }
    }

    /**
     * Initializes the log file reference with zero blocking disk I/O.
     */
    fun init(context: Context) {
        if (!BuildConfig.DEBUG) return
        if (logFile == null) {
            logFile = File(context.applicationContext.cacheDir, LOG_FILE_NAME)
        }
    }

    /**
     * Installs an idempotent uncaught exception handler that synchronously persists
     * crash stack traces before delegating to the original system handler.
     */
    fun installCrashHandler(context: Context) {
        if (!BuildConfig.DEBUG) return
        init(context)
        if (!crashHandlerInstalled.compareAndSet(false, true)) return

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val entry = formatEntry(
                    level = "CRASH",
                    tag = "UncaughtException",
                    message = "Fatal crash on thread '${thread.name}'",
                    throwable = throwable
                )
                appendSync(entry)
            } catch (_: Throwable) {
                // Never interfere with default crash propagation.
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun i(tag: String, message: String) {
        if (!BuildConfig.DEBUG) return
        Log.i(tag, message)
        enqueueAppend(formatEntry("INFO", tag, message, null))
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        if (!BuildConfig.DEBUG) return
        if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message)
        enqueueAppend(formatEntry("WARN", tag, message, throwable))
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (!BuildConfig.DEBUG) return
        if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
        enqueueAppend(formatEntry("ERROR", tag, message, throwable))
    }

    suspend fun readLogs(): String {
        if (!BuildConfig.DEBUG) return ""
        return withContext(Dispatchers.IO) {
            synchronized(fileLock) {
                val file = logFile ?: return@synchronized ""
                if (!file.exists()) return@synchronized ""
                try {
                    file.readText(Charsets.UTF_8)
                } catch (_: Exception) {
                    ""
                }
            }
        }
    }

    suspend fun clearLogs() {
        if (!BuildConfig.DEBUG) return
        withContext(Dispatchers.IO) {
            synchronized(fileLock) {
                val file = logFile ?: return@synchronized
                try {
                    if (file.exists()) {
                        file.delete()
                    }
                } catch (_: Exception) {
                    // Ignore deletion errors.
                }
            }
        }
    }

    private fun enqueueAppend(formattedLine: String) {
        IoCleanupScope.scope.launch {
            appendSync(formattedLine)
        }
    }

    private fun appendSync(formattedLine: String) {
        val file = logFile ?: return
        synchronized(fileLock) {
            try {
                file.parentFile?.mkdirs()
                FileOutputStream(file, true).use { fos ->
                    fos.write(formattedLine.toByteArray(Charsets.UTF_8))
                }
                if (file.length() > MAX_LOG_BYTES) {
                    trimOldestEntries(file)
                }
            } catch (_: Exception) {
                // Never throw from logger.
            }
        }
    }

    private fun trimOldestEntries(file: File) {
        try {
            val allBytes = file.readBytes()
            if (allBytes.size <= TRIM_TARGET_BYTES) return
            var startOffset = allBytes.size - TRIM_TARGET_BYTES
            // Advance to next newline for a clean log boundary.
            while (startOffset < allBytes.size && allBytes[startOffset] != '\n'.code.toByte()) {
                startOffset++
            }
            if (startOffset < allBytes.size) startOffset++
            FileOutputStream(file, false).use { fos ->
                fos.write(allBytes, startOffset, allBytes.size - startOffset)
            }
        } catch (_: Exception) {
            // Ignore trim errors.
        }
    }

    private fun formatEntry(
        level: String,
        tag: String,
        message: String,
        throwable: Throwable?
    ): String {
        val ts = timestampFormatter.get()?.format(Date()).orEmpty()
        val sb = StringBuilder(128)
        sb.append(ts)
            .append(" [")
            .append(level)
            .append("] ")
            .append(tag)
            .append(": ")
            .append(message)
            .append('\n')
        if (throwable != null) {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            sb.append(sw.toString())
            if (!sb.endsWith('\n')) sb.append('\n')
        }
        return sb.toString()
    }
}
