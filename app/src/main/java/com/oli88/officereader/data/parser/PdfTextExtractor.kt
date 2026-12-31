package com.oli88.officereader.data.parser

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import com.oli88.officereader.util.AppLogger
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Immutable
data class PdfSearchMatch(
    val pageIndex: Int,
    val snippet: String,
    val matchStartInSnippet: Int
)

/**
 * Lazy, memory-safe PDF text extraction and search powered by pdfbox-android.
 * Initializes [PDFBoxResourceLoader] strictly on first use on [Dispatchers.IO]
 * so app cold-start remains unaffected.
 */
object PdfTextExtractor {

    private const val TAG = "PdfTextExtractor"
    private const val MAX_SEARCH_MATCHES = 500
    private const val SNIPPET_RADIUS_CHARS = 42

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
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                }
                val queryLen = trimmed.length

                for (pageOneBased in 1..totalPages) {
                    currentCoroutineContext().ensureActive()
                    stripper.startPage = pageOneBased
                    stripper.endPage = pageOneBased

                    val pageText = stripper.getText(document)
                    if (pageText.isBlank()) continue

                    val normalized = normalizeWhitespace(pageText)
                    var searchFrom = 0
                    while (searchFrom <= normalized.length - queryLen) {
                        val found = normalized.indexOf(trimmed, startIndex = searchFrom, ignoreCase = true)
                        if (found < 0) break

                        val snippetStart = (found - SNIPPET_RADIUS_CHARS).coerceAtLeast(0)
                        val snippetEnd = (found + queryLen + SNIPPET_RADIUS_CHARS).coerceAtMost(normalized.length)
                        val prefix = if (snippetStart > 0) "…" else ""
                        val suffix = if (snippetEnd < normalized.length) "…" else ""
                        val snippet = prefix + normalized.substring(snippetStart, snippetEnd) + suffix
                        val matchOffset = (found - snippetStart) + prefix.length

                        matches.add(
                            PdfSearchMatch(
                                pageIndex = pageOneBased - 1,
                                snippet = snippet,
                                matchStartInSnippet = matchOffset
                            )
                        )
                        if (matches.size >= MAX_SEARCH_MATCHES) {
                            return@withContext Result.success(matches)
                        }
                        searchFrom = found + queryLen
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

    private fun normalizeWhitespace(raw: String): String {
        val sb = StringBuilder(raw.length)
        var lastWasSpace = false
        for (ch in raw) {
            if (ch.isWhitespace()) {
                if (!lastWasSpace && sb.isNotEmpty()) {
                    sb.append(' ')
                    lastWasSpace = true
                }
            } else {
                sb.append(ch)
                lastWasSpace = false
            }
        }
        return sb.toString().trimEnd()
    }
}
