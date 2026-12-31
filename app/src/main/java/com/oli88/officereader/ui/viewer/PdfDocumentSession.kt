package com.oli88.officereader.ui.viewer

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.oli88.officereader.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

sealed interface PdfOpenResult {
    data class Success(val session: PdfDocumentSession) : PdfOpenResult
    data object PasswordProtected : PdfOpenResult
    data object Error : PdfOpenResult
}

/**
 * Thread-safe wrapper around Android's native [PdfRenderer] backed by a memory-bounded [LruCache].
 * All [PdfRenderer] calls are serialized with a [Mutex] on [Dispatchers.IO].
 */
class PdfDocumentSession private constructor(
    private val fileDescriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    val pageCount: Int,
    val defaultAspectRatio: Float
) {
    private val renderMutex = Mutex()
    private val aspectRatios = ConcurrentHashMap<Int, Float>()

    @Volatile
    private var isClosed = false

    private val bitmapCache: LruCache<Int, Bitmap> = object : LruCache<Int, Bitmap>(computeCacheSizeKb()) {
        override fun sizeOf(key: Int, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun getCachedPage(pageIndex: Int): Bitmap? {
        if (isClosed) return null
        return bitmapCache.get(pageIndex)
    }

    fun getAspectRatio(pageIndex: Int): Float {
        return aspectRatios[pageIndex] ?: defaultAspectRatio
    }

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? {
        if (isClosed || pageIndex !in 0 until pageCount || targetWidthPx <= 0) return null

        bitmapCache.get(pageIndex)?.let { return it }

        return withContext(Dispatchers.IO) {
            renderMutex.withLock {
                if (isClosed) return@withLock null
                bitmapCache.get(pageIndex)?.let { return@withLock it }

                try {
                    renderer.openPage(pageIndex).use { page ->
                        val pageWidth = page.width.coerceAtLeast(1)
                        val pageHeight = page.height.coerceAtLeast(1)
                        val ratio = pageWidth.toFloat() / pageHeight.toFloat()
                        aspectRatios[pageIndex] = ratio

                        val clampedWidth = targetWidthPx.coerceIn(256, MAX_RENDER_WIDTH_PX)
                        var renderWidth = clampedWidth
                        var renderHeight = (renderWidth / ratio).roundToInt().coerceAtLeast(1)

                        if (renderHeight > MAX_RENDER_HEIGHT_PX) {
                            renderHeight = MAX_RENDER_HEIGHT_PX
                            renderWidth = (renderHeight * ratio).roundToInt().coerceAtLeast(1)
                        }

                        val bitmap = Bitmap.createBitmap(
                            renderWidth,
                            renderHeight,
                            Bitmap.Config.ARGB_8888
                        )
                        bitmap.eraseColor(Color.WHITE)
                        page.render(
                            bitmap,
                            null,
                            null,
                            PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                        )
                        bitmapCache.put(pageIndex, bitmap)
                        bitmap
                    }
                } catch (e: Exception) {
                    AppLogger.e("PdfDocumentSession", "Failed to render PDF page $pageIndex", e)
                    null
                }
            }
        }
    }

    suspend fun close() {
        withContext(Dispatchers.IO) {
            renderMutex.withLock {
                if (isClosed) return@withLock
                isClosed = true
                bitmapCache.evictAll()
                runCatching { renderer.close() }
                runCatching { fileDescriptor.close() }
            }
        }
    }

    companion object {
        private const val MIN_CACHE_KB = 16 * 1024 // 16 MB
        private const val MAX_CACHE_KB = 64 * 1024 // 64 MB
        private const val MAX_RENDER_WIDTH_PX = 2048
        private const val MAX_RENDER_HEIGHT_PX = 4096
        private const val FALLBACK_A4_ASPECT_RATIO = 0.707f

        private fun computeCacheSizeKb(): Int {
            val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
            return (maxMemoryKb / 8).coerceIn(MIN_CACHE_KB, MAX_CACHE_KB)
        }

        suspend fun open(contentResolver: ContentResolver, uri: Uri): PdfOpenResult =
            withContext(Dispatchers.IO) {
                var descriptor: ParcelFileDescriptor? = null
                var renderer: PdfRenderer? = null
                try {
                    descriptor = contentResolver.openFileDescriptor(uri, "r")
                        ?: return@withContext PdfOpenResult.Error
                    renderer = PdfRenderer(descriptor)
                    val count = renderer.pageCount
                    val firstPageRatio = if (count > 0) {
                        renderer.openPage(0).use { page ->
                            val w = page.width.coerceAtLeast(1)
                            val h = page.height.coerceAtLeast(1)
                            w.toFloat() / h.toFloat()
                        }
                    } else {
                        FALLBACK_A4_ASPECT_RATIO
                    }
                    PdfOpenResult.Success(
                        PdfDocumentSession(
                            fileDescriptor = descriptor,
                            renderer = renderer,
                            pageCount = count,
                            defaultAspectRatio = firstPageRatio
                        )
                    )
                } catch (e: SecurityException) {
                    AppLogger.w("PdfDocumentSession", "Password-protected PDF: $uri", e)
                    runCatching { renderer?.close() }
                    runCatching { descriptor?.close() }
                    PdfOpenResult.PasswordProtected
                } catch (e: Exception) {
                    AppLogger.e("PdfDocumentSession", "Failed to open PDF: $uri", e)
                    runCatching { renderer?.close() }
                    runCatching { descriptor?.close() }
                    PdfOpenResult.Error
                }
            }
    }
}
