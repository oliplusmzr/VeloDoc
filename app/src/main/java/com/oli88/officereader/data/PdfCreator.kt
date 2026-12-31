package com.oli88.officereader.data

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.oli88.officereader.model.DocumentFile
import com.oli88.officereader.model.DocumentType
import com.oli88.officereader.util.AppLogger
import com.oli88.officereader.util.DocumentMimeTypes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Native multi-page A4 PDF generator backed by [android.graphics.pdf.PdfDocument].
 * All decoding, scaling, and file I/O run strictly on [Dispatchers.IO] using applicationContext.
 */
object PdfCreator {

    // A4 at ~150 DPI: crisp reading quality while keeping per-page memory low.
    private const val PAGE_WIDTH = 1240
    private const val PAGE_HEIGHT = 1754
    private const val PAGE_MARGIN = 48
    private const val OUTPUT_SUBDIR = "VeloDoc"
    private const val CAMERA_CACHE_DIR = "camera_captures"

    fun defaultFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "VeloDoc_$stamp.pdf"
    }

    fun createTempCameraCapture(context: Context): Pair<Uri, File> {
        val appContext = context.applicationContext
        val dir = File(appContext.cacheDir, CAMERA_CACHE_DIR).apply { mkdirs() }
        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            file
        )
        return uri to file
    }

    suspend fun loadDownsampledThumbnail(
        context: Context,
        uri: Uri,
        maxDimensionPx: Int = 220
    ): Bitmap? {
        val resolver = context.applicationContext.contentResolver
        return withContext(Dispatchers.IO) {
            decodeDownsampledBitmap(resolver, uri, maxDimensionPx, maxDimensionPx)
        }
    }

    suspend fun createPdfFromImages(
        context: Context,
        imageUris: List<Uri>,
        rawFileName: String
    ): Result<DocumentFile> {
        val appContext = context.applicationContext
        return withContext(Dispatchers.IO) {
            runCatching {
                require(imageUris.isNotEmpty()) { "At least one image is required" }

                val safeFileName = sanitizePdfFileName(rawFileName)
                val pdfDocument = PdfDocument()
                val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val contentWidth = (PAGE_WIDTH - PAGE_MARGIN * 2).toFloat()
                val contentHeight = (PAGE_HEIGHT - PAGE_MARGIN * 2).toFloat()

                try {
                    var renderedPages = 0
                    for (imageUri in imageUris) {
                        val bitmap = decodeDownsampledBitmap(
                            contentResolver = appContext.contentResolver,
                            uri = imageUri,
                            reqWidth = PAGE_WIDTH - PAGE_MARGIN * 2,
                            reqHeight = PAGE_HEIGHT - PAGE_MARGIN * 2
                        ) ?: continue

                        try {
                            val rotationDegrees = readExifRotationDegrees(appContext.contentResolver, imageUri)
                            val pageInfo = PdfDocument.PageInfo.Builder(
                                PAGE_WIDTH,
                                PAGE_HEIGHT,
                                renderedPages + 1
                            ).create()

                            val page = pdfDocument.startPage(pageInfo)
                            try {
                                val canvas = page.canvas
                                canvas.drawColor(Color.WHITE)

                                val drawMatrix = buildCenteredFitMatrix(
                                    bitmapWidth = bitmap.width.toFloat(),
                                    bitmapHeight = bitmap.height.toFloat(),
                                    rotationDegrees = rotationDegrees,
                                    targetLeft = PAGE_MARGIN.toFloat(),
                                    targetTop = PAGE_MARGIN.toFloat(),
                                    targetWidth = contentWidth,
                                    targetHeight = contentHeight
                                )
                                canvas.drawBitmap(bitmap, drawMatrix, bitmapPaint)
                            } finally {
                                pdfDocument.finishPage(page)
                            }
                            renderedPages++
                        } finally {
                            // Recycle each page bitmap immediately to keep peak RAM flat.
                            if (!bitmap.isRecycled) {
                                bitmap.recycle()
                            }
                        }
                    }

                    require(renderedPages > 0) { "No valid images could be decoded" }
                    savePdfDocument(appContext, pdfDocument, safeFileName)
                } finally {
                    pdfDocument.close()
                }
            }
        }
    }

    private fun savePdfDocument(
        appContext: Context,
        pdfDocument: PdfDocument,
        fileName: String
    ): DocumentFile {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(appContext, pdfDocument, fileName)
        } else {
            saveViaLegacyDocumentsDir(appContext, pdfDocument, fileName)
        }
    }

    private fun saveViaMediaStore(
        appContext: Context,
        pdfDocument: PdfDocument,
        fileName: String
    ): DocumentFile {
        val resolver = appContext.contentResolver
        val collection = MediaStore.Files.getContentUri("external")
        val relativePath = "${Environment.DIRECTORY_DOCUMENTS}/$OUTPUT_SUBDIR"

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, DocumentMimeTypes.PDF)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(collection, values)
            ?: error("Failed to create MediaStore entry for $fileName")

        try {
            resolver.openOutputStream(itemUri)?.use { outputStream ->
                pdfDocument.writeTo(outputStream)
                outputStream.flush()
            } ?: error("Unable to open output stream for $itemUri")

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, publishValues, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw e
        }

        return DocumentFile(
            id = itemUri.toString(),
            name = fileName,
            sizeBytes = 0L,
            lastModifiedMillis = System.currentTimeMillis(),
            type = DocumentType.PDF,
            uriString = itemUri.toString(),
            mimeType = DocumentMimeTypes.PDF,
            relativePath = "$relativePath/"
        )
    }

    @Suppress("DEPRECATION")
    private fun saveViaLegacyDocumentsDir(
        appContext: Context,
        pdfDocument: PdfDocument,
        fileName: String
    ): DocumentFile {
        val docsDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            OUTPUT_SUBDIR
        ).apply { mkdirs() }

        val targetFile = File(docsDir, fileName)
        FileOutputStream(targetFile).use { outputStream ->
            pdfDocument.writeTo(outputStream)
            outputStream.flush()
        }

        MediaScannerConnection.scanFile(
            appContext,
            arrayOf(targetFile.absolutePath),
            arrayOf(DocumentMimeTypes.PDF),
            null
        )

        val uri = Uri.fromFile(targetFile)
        return DocumentFile(
            id = uri.toString(),
            name = fileName,
            sizeBytes = targetFile.length(),
            lastModifiedMillis = targetFile.lastModified(),
            type = DocumentType.PDF,
            uriString = uri.toString(),
            mimeType = DocumentMimeTypes.PDF
        )
    }

    private fun decodeDownsampledBitmap(
        contentResolver: ContentResolver,
        uri: Uri,
        reqWidth: Int,
        reqHeight: Int
    ): Bitmap? {
        return try {
            val boundsOptions = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            } ?: return null

            val srcWidth = boundsOptions.outWidth
            val srcHeight = boundsOptions.outHeight
            if (srcWidth <= 0 || srcHeight <= 0) return null

            var sampleSize = 1
            while ((srcWidth / sampleSize) > reqWidth * 2 || (srcHeight / sampleSize) > reqHeight * 2) {
                sampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            }
        } catch (e: Exception) {
            AppLogger.e("PdfCreator", "Failed to decode bitmap for $uri", e)
            null
        }
    }

    private fun readExifRotationDegrees(contentResolver: ContentResolver, uri: Uri): Float {
        return try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (_: Exception) {
            0f
        }
    }

    private fun buildCenteredFitMatrix(
        bitmapWidth: Float,
        bitmapHeight: Float,
        rotationDegrees: Float,
        targetLeft: Float,
        targetTop: Float,
        targetWidth: Float,
        targetHeight: Float
    ): Matrix {
        val isRotated90Or270 = rotationDegrees == 90f || rotationDegrees == 270f
        val effectiveWidth = if (isRotated90Or270) bitmapHeight else bitmapWidth
        val effectiveHeight = if (isRotated90Or270) bitmapWidth else bitmapHeight

        val scale = minOf(targetWidth / effectiveWidth, targetHeight / effectiveHeight)
        val matrix = Matrix()
        matrix.postTranslate(-bitmapWidth / 2f, -bitmapHeight / 2f)
        if (rotationDegrees != 0f) {
            matrix.postRotate(rotationDegrees)
        }
        matrix.postScale(scale, scale)
        matrix.postTranslate(
            targetLeft + targetWidth / 2f,
            targetTop + targetHeight / 2f
        )
        return matrix
    }

    private fun sanitizePdfFileName(raw: String): String {
        val cleaned = raw
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim('.')
        val base = cleaned.ifBlank { defaultFileName().removeSuffix(".pdf") }
        return if (base.endsWith(".pdf", ignoreCase = true)) base else "$base.pdf"
    }
}
