package com.oli88.officereader.data.parser

import android.content.ContentResolver
import android.net.Uri
import android.util.Xml
import androidx.compose.runtime.Immutable
import com.oli88.officereader.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

@Immutable
data class DocxTextRun(
    val text: String,
    val isBold: Boolean = false,
    val isItalic: Boolean = false
)

@Immutable
sealed interface DocxBlock {
    val id: Int

    @Immutable
    data class Paragraph(
        override val id: Int,
        val runs: List<DocxTextRun>,
        val headingLevel: Int = 0
    ) : DocxBlock

    @Immutable
    data class Table(
        override val id: Int,
        val rows: List<List<String>>
    ) : DocxBlock
}

/**
 * Zero-bloat streaming OOXML DOCX parser built on [ZipInputStream] and [XmlPullParser].
 */
object DocxParser {

    private const val STREAM_BUFFER_BYTES = 16 * 1024
    private const val DOCUMENT_XML_ENTRY = "word/document.xml"

    suspend fun parse(contentResolver: ContentResolver, uri: Uri): Result<List<DocxBlock>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val inputStream = contentResolver.openInputStream(uri)
                    ?: error("Unable to open DOCX stream")
                inputStream.use { rawStream ->
                    ZipInputStream(BufferedInputStream(rawStream, STREAM_BUFFER_BYTES)).use { zip ->
                        var entry = zip.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory &&
                                entry.name.equals(DOCUMENT_XML_ENTRY, ignoreCase = true)
                            ) {
                                return@runCatching parseDocumentXml(zip)
                            }
                            zip.closeEntry()
                            entry = zip.nextEntry
                        }
                        error("Missing word/document.xml entry")
                    }
                }
            }.onFailure { e ->
                AppLogger.e("DocxParser", "Failed to parse DOCX: $uri", e)
            }
        }

    private fun parseDocumentXml(xmlStream: InputStream): List<DocxBlock> {
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(xmlStream, "UTF-8")
        }

        val blocks = ArrayList<DocxBlock>(64)
        var nextBlockId = 0

        var tableDepth = 0
        var currentTableRows: MutableList<List<String>>? = null
        var currentRowCells: MutableList<String>? = null
        var currentCellBuilder: StringBuilder? = null
        var inTableCell = false

        var inParagraph = false
        var headingLevel = 0
        val currentRuns = ArrayList<DocxTextRun>(8)

        var inRun = false
        var isBold = false
        var isItalic = false

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "tbl" -> {
                            tableDepth++
                            if (tableDepth == 1) {
                                currentTableRows = ArrayList()
                            }
                        }
                        "tr" -> {
                            if (tableDepth == 1) {
                                currentRowCells = ArrayList()
                            }
                        }
                        "tc" -> {
                            if (tableDepth == 1) {
                                inTableCell = true
                                currentCellBuilder = StringBuilder()
                            }
                        }
                        "p" -> {
                            if (tableDepth == 0) {
                                inParagraph = true
                                headingLevel = 0
                                currentRuns.clear()
                            } else if (inTableCell && currentCellBuilder != null && currentCellBuilder.isNotEmpty()) {
                                currentCellBuilder.append('\n')
                            }
                        }
                        "pStyle" -> {
                            if (inParagraph && tableDepth == 0) {
                                val styleValue = findAttributeValue(parser, "val")
                                headingLevel = resolveHeadingLevel(styleValue)
                            }
                        }
                        "r" -> {
                            if (inParagraph && tableDepth == 0) {
                                inRun = true
                                isBold = false
                                isItalic = false
                            }
                        }
                        "b" -> {
                            if (inRun && tableDepth == 0) {
                                val flag = findAttributeValue(parser, "val")
                                isBold = isToggleEnabled(flag)
                            }
                        }
                        "i" -> {
                            if (inRun && tableDepth == 0) {
                                val flag = findAttributeValue(parser, "val")
                                isItalic = isToggleEnabled(flag)
                            }
                        }
                        "tab" -> {
                            if (tableDepth == 0 && inParagraph) {
                                appendRun(currentRuns, "\t", isBold, isItalic)
                            } else if (inTableCell) {
                                currentCellBuilder?.append('\t')
                            }
                        }
                        "br", "cr" -> {
                            if (tableDepth == 0 && inParagraph) {
                                appendRun(currentRuns, "\n", isBold, isItalic)
                            } else if (inTableCell) {
                                currentCellBuilder?.append('\n')
                            }
                        }
                        "t" -> {
                            val text = readElementText(parser)
                            if (text.isNotEmpty()) {
                                if (tableDepth == 0 && inParagraph) {
                                    appendRun(currentRuns, text, isBold, isItalic)
                                } else if (inTableCell) {
                                    currentCellBuilder?.append(text)
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "r" -> {
                            inRun = false
                            isBold = false
                            isItalic = false
                        }
                        "p" -> {
                            if (tableDepth == 0 && inParagraph) {
                                if (currentRuns.any { it.text.isNotBlank() }) {
                                    blocks.add(
                                        DocxBlock.Paragraph(
                                            id = nextBlockId++,
                                            runs = currentRuns.toList(),
                                            headingLevel = headingLevel
                                        )
                                    )
                                }
                                currentRuns.clear()
                                inParagraph = false
                                headingLevel = 0
                            }
                        }
                        "tc" -> {
                            if (tableDepth == 1 && inTableCell) {
                                currentRowCells?.add(currentCellBuilder?.toString()?.trim().orEmpty())
                                currentCellBuilder = null
                                inTableCell = false
                            }
                        }
                        "tr" -> {
                            if (tableDepth == 1) {
                                val cells = currentRowCells
                                if (!cells.isNullOrEmpty()) {
                                    currentTableRows?.add(cells.toList())
                                }
                                currentRowCells = null
                            }
                        }
                        "tbl" -> {
                            if (tableDepth == 1) {
                                val rows = currentTableRows
                                if (!rows.isNullOrEmpty()) {
                                    blocks.add(
                                        DocxBlock.Table(
                                            id = nextBlockId++,
                                            rows = rows.toList()
                                        )
                                    )
                                }
                                currentTableRows = null
                            }
                            if (tableDepth > 0) tableDepth--
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        return blocks
    }

    private fun appendRun(
        runs: MutableList<DocxTextRun>,
        text: String,
        isBold: Boolean,
        isItalic: Boolean
    ) {
        val last = runs.lastOrNull()
        if (last != null && last.isBold == isBold && last.isItalic == isItalic) {
            runs[runs.lastIndex] = last.copy(text = last.text + text)
        } else {
            runs.add(DocxTextRun(text = text, isBold = isBold, isItalic = isItalic))
        }
    }

    private fun readElementText(parser: XmlPullParser): String {
        val builder = StringBuilder()
        var next = parser.next()
        while (next != XmlPullParser.END_TAG && next != XmlPullParser.END_DOCUMENT) {
            if (next == XmlPullParser.TEXT) {
                builder.append(parser.text.orEmpty())
            }
            next = parser.next()
        }
        return builder.toString()
    }

    private fun findAttributeValue(parser: XmlPullParser, localName: String): String? {
        for (i in 0 until parser.attributeCount) {
            if (parser.getAttributeName(i) == localName) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    private fun isToggleEnabled(attributeVal: String?): Boolean {
        if (attributeVal == null) return true
        val normalized = attributeVal.lowercase().trim()
        return normalized != "0" && normalized != "false" && normalized != "off"
    }

    private fun resolveHeadingLevel(styleValue: String?): Int {
        if (styleValue.isNullOrBlank()) return 0
        val normalized = styleValue.lowercase().replace(" ", "")
        return when {
            normalized == "title" || normalized == "heading1" || normalized == "baslik1" -> 1
            normalized == "subtitle" || normalized == "heading2" || normalized == "baslik2" -> 2
            normalized.startsWith("heading") || normalized.startsWith("baslik") -> 3
            else -> 0
        }
    }
}
