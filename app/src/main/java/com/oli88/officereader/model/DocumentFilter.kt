package com.oli88.officereader.model

import androidx.annotation.StringRes
import com.oli88.officereader.R

enum class DocumentFilter(
    @StringRes val labelResId: Int,
    val documentType: DocumentType?
) {
    ALL(R.string.filter_all, null),
    PDF(R.string.filter_pdf, DocumentType.PDF),
    WORD(R.string.filter_word, DocumentType.WORD),
    EXCEL(R.string.filter_excel, DocumentType.EXCEL),
    POWERPOINT(R.string.filter_powerpoint, DocumentType.POWERPOINT),
    TEXT(R.string.filter_text, DocumentType.TEXT)
}
