package com.oli88.officereader.data.parser

import android.content.Context
import android.net.Uri
import android.util.LruCache
import android.util.Xml
import androidx.compose.runtime.Immutable
import com.oli88.officereader.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipFile

@Immutable
data class XlsxSheetInfo(
    val index: Int,
    val name: String,
    val entryPath: String
)

@Immutable
data class XlsxRow(
    val rowNumber: Int,
    val cells: List<String>
)

@Immutable
data class XlsxSheetData(
    val name: String,
    val columnCount: Int,
    val rows: List<XlsxRow>,
    val isTruncated: Boolean
)

/**
 * Random-access OOXML XLSX session backed by [ZipFile] on a scoped cache temp file
 * and [XmlPullParser]. Keeps memory bounded with a 3-sheet [LruCache] and row/column caps.
 */
class XlsxSession private constructor(
    private val tempFile: File,
    private val zipFile: ZipFile,
    val sheets: List<XlsxSheetInfo>,
    private val sharedStrings: List<String>
) {
    private val mutex = Mutex()
    private val sheetCache = LruCache<String, XlsxSheetData>(MAX_CACHED_SHEETS)

    @Volatile
    private var isClosed = false

    suspend fun loadSheet(sheetInfo: XlsxSheetInfo): Result<XlsxSheetData> =
        withContext(Dispatchers.IO) {
            runCatching {
                mutex.withLock {
                    if (isClosed) error("XlsxSession is closed")
                    sheetCache.get(sheetInfo.entryPath)?.let { return@withLock it }

                    val entry = zipFile.getEntry(sheetInfo.entryPath)
                        ?: zipFile.getEntry("xl/worksheets/sheet${sheetInfo.index + 1}.xml")
                        ?: error("Worksheet entry not found: ${sheetInfo.entryPath}")

                    val parsed = zipFile.getInputStream(entry).use { stream ->
                        parseWorksheetXml(
                            xmlStream = stream,
                            sheetName = sheetInfo.name,
                            sharedStrings = sharedStrings
                        )
                    }
                    sheetCache.put(sheetInfo.entryPath, parsed)
                    parsed
                }
            }
        }

    suspend fun close() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (isClosed) return@withLock
            isClosed = true
            sheetCache.evictAll()
            runCatching { zipFile.close() }
            runCatching { tempFile.delete() }
        }
    }

    companion object {
        const val MAX_ROWS = 2_000
        const val MAX_COLUMNS = 50
        private const val MAX_CACHED_SHEETS = 3
        private const val COPY_BUFFER_BYTES = 16 * 1024

        suspend fun open(context: Context, uri: Uri): Result<XlsxSession> {
            val appContext = context.applicationContext
            return withContext(Dispatchers.IO) {
                var tempFile: File? = null
                var zipFile: ZipFile? = null
                try {
                    val createdTemp = File.createTempFile("xlsx_viewer_", ".tmp", appContext.cacheDir)
                    tempFile = createdTemp

                    val inputStream = appContext.contentResolver.openInputStream(uri)
                        ?: error("Unable to open XLSX stream")

                    inputStream.use { input ->
                        FileOutputStream(createdTemp).use { output ->
                            val buffer = ByteArray(COPY_BUFFER_BYTES)
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                            }
                        }
                    }

                    val openedZip = ZipFile(createdTemp)
                    zipFile = openedZip

                    val rels = parseWorkbookRels(openedZip)
                    val sheets = parseWorkbookSheets(openedZip, rels)
                    val sharedStrings = parseSharedStrings(openedZip)

                    Result.success(
                        XlsxSession(
                            tempFile = createdTemp,
                            zipFile = openedZip,
                            sheets = sheets,
                            sharedStrings = sharedStrings
                        )
                    )
                } catch (e: Exception) {
                    AppLogger.e("XlsxSession", "Failed to open XLSX: $uri", e)
                    runCatching { zipFile?.close() }
                    runCatching { tempFile?.delete() }
                    Result.failure(e)
                }
            }
        }

        private fun parseWorkbookRels(zipFile: ZipFile): Map<String, String> {
            val entry = zipFile.getEntry("xl/_rels/workbook.xml.rels") ?: return emptyMap()
            val map = HashMap<String, String>()
            zipFile.getInputStream(entry).use { stream ->
                val parser = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.name == "Relationship") {
                        val id = findAttributeValue(parser, "Id")
                        val target = findAttributeValue(parser, "Target")
                        if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                            map[id] = normalizeSheetEntryPath(target)
                        }
                    }
                    event = parser.next()
                }
            }
            return map
        }

        private fun normalizeSheetEntryPath(target: String): String {
            val trimmed = target.trimStart('/')
            return when {
                trimmed.startsWith("xl/") -> trimmed
                trimmed.startsWith("../") -> trimmed.removePrefix("../")
                else -> "xl/$trimmed"
            }
        }

        private fun parseWorkbookSheets(
            zipFile: ZipFile,
            rels: Map<String, String>
        ): List<XlsxSheetInfo> {
            val entry = zipFile.getEntry("xl/workbook.xml") ?: return emptyList()
            val sheets = ArrayList<XlsxSheetInfo>()
            zipFile.getInputStream(entry).use { stream ->
                val parser = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var event = parser.eventType
                var index = 0
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.name == "sheet") {
                        val name = findAttributeValue(parser, "name") ?: "Sheet ${index + 1}"
                        val relId = findAttributeValue(parser, "id")
                        val path = (relId?.let { rels[it] }) ?: "xl/worksheets/sheet${index + 1}.xml"
                        sheets.add(XlsxSheetInfo(index = index, name = name, entryPath = path))
                        index++
                    }
                    event = parser.next()
                }
            }
            return sheets
        }

        private fun parseSharedStrings(zipFile: ZipFile): List<String> {
            val entry = zipFile.getEntry("xl/sharedStrings.xml") ?: return emptyList()
            val strings = ArrayList<String>(256)
            zipFile.getInputStream(entry).use { stream ->
                val parser = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setInput(stream, "UTF-8")
                }
                var inSharedItem = false
                val itemBuilder = StringBuilder()
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (parser.name) {
                                "si" -> {
                                    inSharedItem = true
                                    itemBuilder.setLength(0)
                                }
                                "t" -> {
                                    if (inSharedItem) {
                                        itemBuilder.append(readElementText(parser))
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            if (parser.name == "si" && inSharedItem) {
                                strings.add(itemBuilder.toString())
                                inSharedItem = false
                            }
                        }
                    }
                    event = parser.next()
                }
            }
            return strings
        }

        private fun parseWorksheetXml(
            xmlStream: InputStream,
            sheetName: String,
            sharedStrings: List<String>
        ): XlsxSheetData {
            val parser = Xml.newPullParser().apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                setInput(xmlStream, "UTF-8")
            }

            val rows = ArrayList<XlsxRow>(128)
            var maxColumnIndex = -1
            var isTruncated = false

            var currentRowNumber = 0
            var currentRowCells = HashMap<Int, String>()
            var currentCellCol = -1
            var currentCellType: String? = null
            var inInlineString = false
            val inlineBuilder = StringBuilder()
            var nextImplicitCol = 0

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        when (parser.name) {
                            "row" -> {
                                if (rows.size >= MAX_ROWS) {
                                    isTruncated = true
                                    break
                                }
                                val rowAttr = findAttributeValue(parser, "r")?.toIntOrNull()
                                currentRowNumber = if (rowAttr != null && rowAttr > currentRowNumber) {
                                    rowAttr
                                } else {
                                    currentRowNumber + 1
                                }
                                currentRowCells = HashMap()
                                nextImplicitCol = 0
                            }
                            "c" -> {
                                val cellRef = findAttributeValue(parser, "r")
                                val parsedCol = parseColumnIndex(cellRef)
                                currentCellCol = if (parsedCol >= 0) parsedCol else nextImplicitCol
                                nextImplicitCol = currentCellCol + 1
                                currentCellType = findAttributeValue(parser, "t")
                                inlineBuilder.setLength(0)
                            }
                            "is" -> {
                                inInlineString = true
                                inlineBuilder.setLength(0)
                            }
                            "t" -> {
                                if (inInlineString && currentCellCol in 0 until MAX_COLUMNS) {
                                    inlineBuilder.append(readElementText(parser))
                                }
                            }
                            "v" -> {
                                if (currentCellCol in 0 until MAX_COLUMNS) {
                                    val rawValue = readElementText(parser)
                                    val resolved = resolveCellValue(rawValue, currentCellType, sharedStrings)
                                    if (resolved.isNotEmpty()) {
                                        currentRowCells[currentCellCol] = resolved
                                        if (currentCellCol > maxColumnIndex) {
                                            maxColumnIndex = currentCellCol
                                        }
                                    }
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        when (parser.name) {
                            "is" -> {
                                if (inInlineString && currentCellCol in 0 until MAX_COLUMNS) {
                                    val text = inlineBuilder.toString()
                                    if (text.isNotEmpty()) {
                                        currentRowCells[currentCellCol] = text
                                        if (currentCellCol > maxColumnIndex) {
                                            maxColumnIndex = currentCellCol
                                        }
                                    }
                                }
                                inInlineString = false
                            }
                            "c" -> {
                                currentCellCol = -1
                                currentCellType = null
                            }
                            "row" -> {
                                if (currentRowCells.isNotEmpty()) {
                                    val rowMaxCol = currentRowCells.keys.maxOrNull() ?: -1
                                    val denseCells = List(rowMaxCol + 1) { col ->
                                        currentRowCells[col].orEmpty()
                                    }
                                    rows.add(
                                        XlsxRow(
                                            rowNumber = currentRowNumber,
                                            cells = denseCells
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                if (isTruncated) break
                event = parser.next()
            }

            val columnCount = (maxColumnIndex + 1).coerceIn(0, MAX_COLUMNS)
            return XlsxSheetData(
                name = sheetName,
                columnCount = columnCount,
                rows = rows,
                isTruncated = isTruncated
            )
        }

        private fun resolveCellValue(
            rawValue: String,
            cellType: String?,
            sharedStrings: List<String>
        ): String {
            return when (cellType) {
                "s" -> {
                    val idx = rawValue.trim().toIntOrNull()
                    if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                }
                "b" -> if (rawValue == "1") "TRUE" else "FALSE"
                else -> rawValue
            }
        }

        private fun parseColumnIndex(cellRef: String?): Int {
            if (cellRef.isNullOrEmpty()) return -1
            var result = 0
            var hasLetters = false
            for (ch in cellRef) {
                if (ch in 'A'..'Z') {
                    hasLetters = true
                    result = result * 26 + (ch - 'A' + 1)
                } else if (ch in 'a'..'z') {
                    hasLetters = true
                    result = result * 26 + (ch - 'a' + 1)
                } else {
                    break
                }
            }
            return if (hasLetters) result - 1 else -1
        }

        fun columnIndexToLetter(index: Int): String {
            if (index < 0) return ""
            val sb = StringBuilder(3)
            var value = index
            while (value >= 0) {
                sb.append(('A'.code + (value % 26)).toChar())
                value = (value / 26) - 1
            }
            return sb.reverse().toString()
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
    }
}
