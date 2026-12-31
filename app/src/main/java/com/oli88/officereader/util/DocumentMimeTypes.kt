package com.oli88.officereader.util

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.oli88.officereader.model.DocumentFile
import com.oli88.officereader.model.DocumentType

/**
 * Supported MIME types and extensions for MediaStore scanning, file picker, and external intents.
 */
object DocumentMimeTypes {

    const val PDF = "application/pdf"
    const val DOC = "application/msword"
    const val DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    const val XLS = "application/vnd.ms-excel"
    const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    const val PPT = "application/vnd.ms-powerpoint"
    const val PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    const val TEXT_PLAIN = "text/plain"
    const val TEXT_CSV = "text/csv"
    const val TEXT_COMMA_SEPARATED = "text/comma-separated-values"
    const val TEXT_MARKDOWN = "text/markdown"
    const val APPLICATION_JSON = "application/json"

    val SUPPORTED_PICKER_MIME_TYPES: Array<String> = arrayOf(
        PDF,
        DOC,
        DOCX,
        XLS,
        XLSX,
        PPT,
        PPTX,
        TEXT_PLAIN,
        TEXT_CSV,
        TEXT_COMMA_SEPARATED,
        TEXT_MARKDOWN,
        APPLICATION_JSON
    )

    val SUPPORTED_EXTENSIONS: List<String> = listOf(
        "pdf",
        "doc",
        "docx",
        "xls",
        "xlsx",
        "ppt",
        "pptx",
        "txt",
        "csv",
        "md",
        "json"
    )

    fun inferDocumentType(fileName: String?, mimeType: String?): DocumentType? {
        val normalizedMime = mimeType?.lowercase()?.trim()
        when (normalizedMime) {
            PDF -> return DocumentType.PDF
            DOC, DOCX -> return DocumentType.WORD
            XLS, XLSX -> return DocumentType.EXCEL
            PPT, PPTX -> return DocumentType.POWERPOINT
            TEXT_PLAIN, TEXT_CSV, TEXT_COMMA_SEPARATED, TEXT_MARKDOWN, APPLICATION_JSON -> {
                return DocumentType.TEXT
            }
        }

        val extension = fileName
            ?.substringAfterLast('.', missingDelimiterValue = "")
            ?.lowercase()
            ?.trim()
            ?: return null

        return when (extension) {
            "pdf" -> DocumentType.PDF
            "doc", "docx" -> DocumentType.WORD
            "xls", "xlsx" -> DocumentType.EXCEL
            "ppt", "pptx" -> DocumentType.POWERPOINT
            "txt", "csv", "md", "json" -> DocumentType.TEXT
            else -> null
        }
    }

    fun isLegacyOfficeFormat(document: DocumentFile): Boolean {
        val ext = document.name.substringAfterLast('.', "").lowercase().trim()
        if (ext == "docx" || ext == "xlsx" || ext == "pptx") return false
        if (ext == "doc" || ext == "xls" || ext == "ppt") return true

        val normalizedMime = document.mimeType.lowercase().trim()
        return normalizedMime == DOC || normalizedMime == XLS || normalizedMime == PPT
    }

    fun resolveDisplayName(contentResolver: ContentResolver, uri: Uri): String {
        if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) {
                        val displayName = cursor.getString(nameIndex)
                        if (!displayName.isNullOrBlank()) return displayName
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: uri.toString()
    }
}
