package com.oli88.officereader.model

import androidx.compose.runtime.Immutable

@Immutable
data class DocumentFile(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val type: DocumentType,
    val uriString: String,
    val mimeType: String = "",
    val relativePath: String = ""
)
