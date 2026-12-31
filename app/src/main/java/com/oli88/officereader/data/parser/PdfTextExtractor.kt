package com.oli88.officereader.data.parser

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import com.oli88.officereader.util.AppLogger
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Immutable
data class NormalizedHighlightRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

@Immutable
data class PdfSearchMatch(
    val matchId: Int,
    val pageIndex: Int,
    val bounds: NormalizedHighlightRect
)

/**
 * Lazy, memory-safe PDF text extraction and bounding-box search powered by pdfbox-android.
 * Initializes [PDFBoxResourceLoader] strictly on first use on [Dispatchers.IO]
 * so app cold-start remains unaffected.
 */
object PdfTextExtractor {

    private const val TAG = "PdfTextExtractor"
    private const val MAX_SEARCH_MATCHES = 500

    private val initLock = Any()

    @Volatile
    private var isPdfBoxInitialized = false

    private fun ensureInitialized(appContext: Context) {
        if (isPdfBoxInitialized) return
        synchronized(initLock) {
            if (!isPdfBoxInitialized) {
                PDFBoxResourceLoader.init(appContext)
                isPdfBoxInitialized = true
            }
        }
    }

    suspend fun extractPageText(
        context: Context,
        uri: Uri,
        pageIndex: Int
    ): Result<String> {
        val appContext = context.applicationContext
        return withContext(Dispatchers.IO) {
            var document: PDDocument? = null
            try {
                ensureInitialized(appContext)
                val stream = appContext.contentResolver.openInputStream(uri)
                    ?: error("Unable to open PDF input stream")
                document = stream.use { input ->
                    PDDocument.load(input, MemoryUsageSetting.setupTempFileOnly())
                }
                val oneBasedPage = pageIndex + 1
                if (oneBasedPage !in 1..document.numberOfPages) {
                    return@withContext Result.success("")
                }
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                    startPage = oneBasedPage
                    endPage = oneBasedPage
                }
                val extracted = stripper.getText(document).trim()
                Result.success(extracted)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to extract text from page $pageIndex of $uri", e)
                Result.failure(e)
            } finally {
                val toClose = document
                if (toClose != null) {
                    withContext(NonCancellable) {
                        runCatching { toClose.close() }
                    }
                }
            }
        }
    }

    suspend fun searchPdf(
        context: Context,
        uri: Uri,
        query: String
    ): Result<List<PdfSearchMatch>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return Result.success(emptyList())

        val appContext = context.applicationContext
        return withContext(Dispatchers.IO) {
            var document: PDDocument? = null
            try {
                ensureInitialized(appContext)
                val stream = appContext.contentResolver.openInputStream(uri)
                    ?: error("Unable to open PDF input stream")
                document = stream.use { input ->
                    PDDocument.load(input, MemoryUsageSetting.setupTempFileOnly())
                }

                val totalPages = document.numberOfPages
                val matches = ArrayList<PdfSearchMatch>(32)

                for (pageOneBased in 1..totalPages) {
                    currentCoroutineContext().ensureActive()
                    val pdPage = document.getPage(pageOneBased - 1)
                    val cropBox = pdPage.cropBox
                    val fallbackPageWidth = cropBox.width.coerceAtLeast(1f)
                    val fallbackPageHeight = cropBox.height.coerceAtLeast(1f)

                    val collector = BoundingBoxSearchStripper(
                        query = trimmed,
                        pageIndex = pageOneBased - 1,
                        fallbackPageWidth = fallbackPageWidth,
                        fallbackPageHeight = fallbackPageHeight,
                        matches = matches,
                        maxMatches = MAX_SEARCH_MATCHES
                    ).apply {
                        sortByPosition = true
                        startPage = pageOneBased
                        endPage = pageOneBased
                    }

                    collector.getText(document)

                    if (matches.size >= MAX_SEARCH_MATCHES) {
                        break
                    }
                }

                Result.success(matches)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to search PDF $uri for query", e)
                Result.failure(e)
            } finally {
                val toClose = document
                if (toClose != null) {
                    withContext(NonCancellable) {
                        runCatching { toClose.close() }
                    }
                }
            }
        }
    }

    private class BoundingBoxSearchStripper(
        private val query: String,
        private val pageIndex: Int,
        private val fallbackPageWidth: Float,
        private val fallbackPageHeight: Float,
        private val matches: MutableList<PdfSearchMatch>,
        private val maxMatches: Int
    ) : PDFTextStripper() {

        override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
            if (matches.size >= maxMatches || textPositions.isEmpty()) return

            val lineBuilder = StringBuilder(textPositions.size)
            val charPositions = ArrayList<TextPosition>(textPositions.size)
            for (tp in textPositions) {
                val unicode = tp.unicode
                if (unicode.isNullOrEmpty()) continue
                for (ch in unicode) {
                    lineBuilder.append(ch)
                    charPositions.add(tp)
                }
            }

            if (lineBuilder.length < query.length) return
            val lineText = lineBuilder.toString()
            val queryLen = query.length

            var searchIndex = 0
            while (searchIndex <= lineText.length - queryLen && matches.size < maxMatches) {
                val found = lineText.indexOf(query, startIndex = searchIndex, ignoreCase = true)
                if (found < 0) break

                val end = found + queryLen
                var minLeft = Float.MAX_VALUE
                var minTop = Float.MAX_VALUE
                var maxRight = Float.MIN_VALUE
                var maxBottom = Float.MIN_VALUE
                var pageW = fallbackPageWidth
                var pageH = fallbackPageHeight

                for (i in found until end) {
                    val tp = charPositions[i]
                    if (tp.pageWidth > 0f) pageW = tp.pageWidth
                    if (tp.pageHeight > 0f) pageH = tp.pageHeight

                    val glyphHeight = tp.heightDir.coerceAtLeast(6f)
                    val left = tp.xDirAdj
                    val right = tp.xDirAdj + tp.widthDirAdj
                    val top = tp.yDirAdj - (glyphHeight * 1.15f)
                    val bottom = tp.yDirAdj + (glyphHeight * 0.30f)

                    if (left < minLeft) minLeft = left
                    if (right > maxRight) maxRight = right
                    if (top < minTop) minTop = top
                    if (bottom > maxBottom) maxBottom = bottom
                }

                if (maxRight > minLeft && maxBottom > minTop) {
                    val rect = NormalizedHighlightRect(
                        left = (minLeft / pageW).coerceIn(0f, 1f),
                        top = (minTop / pageH).coerceIn(0f, 1f),
                        right = (maxRight / pageW).coerceIn(0f, 1f),
                        bottom = (maxBottom / pageH).coerceIn(0f, 1f)
                    )
                    matches.add(
                        PdfSearchMatch(
                            matchId = matches.size,
                            pageIndex = pageIndex,
                            bounds = rect
                        )
                    )
                }

                searchIndex = end
            }
        }
    }
}
