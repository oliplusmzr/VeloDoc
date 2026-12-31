package com.oli88.officereader.model

import androidx.annotation.StringRes
import com.oli88.officereader.R

enum class DocumentType(@StringRes val labelResId: Int) {
    PDF(R.string.file_type_pdf),
    WORD(R.string.file_type_word),
    EXCEL(R.string.file_type_excel),
    POWERPOINT(R.string.file_type_powerpoint),
    TEXT(R.string.file_type_text)
}
