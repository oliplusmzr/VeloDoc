package com.oli88.officereader.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.oli88.officereader.model.DocumentFile
import com.oli88.officereader.model.DocumentType
import com.oli88.officereader.util.AppLogger
import com.oli88.officereader.util.DocumentMimeTypes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Queries local document files directly from Android MediaStore on Dispatchers.IO.
 */
class FileRepository(context: Context) {

    private val appContext = context.applicationContext
    private val contentResolver: ContentResolver = appContext.contentResolver

    suspend fun loadDocuments(): List<DocumentFile> = withContext(Dispatchers.IO) {
        val collectionUri = MediaStore.Files.getContentUri("external")

        val projection = buildList {
            add(MediaStore.Files.FileColumns._ID)
            add(MediaStore.Files.FileColumns.DISPLAY_NAME)
            add(MediaStore.Files.FileColumns.SIZE)
            add(MediaStore.Files.FileColumns.DATE_MODIFIED)
            add(MediaStore.Files.FileColumns.MIME_TYPE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Files.FileColumns.RELATIVE_PATH)
            }
        }.toTypedArray()

        val mimePlaceholders = DocumentMimeTypes.SUPPORTED_PICKER_MIME_TYPES.joinToString(",") { "?" }
        val extensionClauses = DocumentMimeTypes.SUPPORTED_EXTENSIONS.joinToString(" OR ") {
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
        }

        val selection = "${MediaStore.Files.FileColumns.SIZE} > 0 AND " +
            "(${MediaStore.Files.FileColumns.MIME_TYPE} IN ($mimePlaceholders) OR $extensionClauses)"

        val selectionArgs = buildList {
            addAll(DocumentMimeTypes.SUPPORTED_PICKER_MIME_TYPES)
            DocumentMimeTypes.SUPPORTED_EXTENSIONS.forEach { ext ->
                add("%.$ext")
            }
        }.toTypedArray()

        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        val results = ArrayList<DocumentFile>(64)

        try {
            contentResolver.query(
                collectionUri,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                val pathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameColumn) ?: continue
                    val mimeType = cursor.getString(mimeColumn).orEmpty()
                    val documentType = DocumentMimeTypes.inferDocumentType(name, mimeType) ?: continue

                    val id = cursor.getLong(idColumn)
                    val sizeBytes = cursor.getLong(sizeColumn)
                    val modifiedSeconds = cursor.getLong(dateColumn)
                    val relativePath = if (pathColumn >= 0) cursor.getString(pathColumn).orEmpty() else ""
                    val contentUri = ContentUris.withAppendedId(collectionUri, id)

                    results.add(
                        DocumentFile(
                            id = id.toString(),
                            name = name,
                            sizeBytes = sizeBytes,
                            lastModifiedMillis = modifiedSeconds * 1000L,
                            type = documentType,
                            uriString = contentUri.toString(),
                            mimeType = mimeType,
                            relativePath = relativePath
                        )
                    )
                }
            }
        } catch (e: SecurityException) {
            AppLogger.w("FileRepository", "Storage permission missing during MediaStore scan", e)
        } catch (e: Exception) {
            AppLogger.e("FileRepository", "Unexpected MediaStore query failure", e)
        }

        results
    }

    suspend fun resolveDocumentFromUri(uri: Uri): DocumentFile = withContext(Dispatchers.IO) {
        var displayName: String? = null
        var sizeBytes = 0L

        if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            try {
                contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) {
                            displayName = cursor.getString(nameIdx)
                        }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            sizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }
            } catch (_: Exception) {
                // Fall back to URI segment below.
            }
        }

        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: DocumentMimeTypes.resolveDisplayName(contentResolver, uri)
        val mimeType = try {
            contentResolver.getType(uri).orEmpty()
        } catch (_: Exception) {
            ""
        }

        val documentType = DocumentMimeTypes.inferDocumentType(resolvedName, mimeType)
            ?: DocumentType.TEXT

        DocumentFile(
            id = uri.toString(),
            name = resolvedName,
            sizeBytes = sizeBytes,
            lastModifiedMillis = System.currentTimeMillis(),
            type = documentType,
            uriString = uri.toString(),
            mimeType = mimeType
        )
    }
}
