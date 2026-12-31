package com.oli88.officereader.data.parser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
data class PptxSlide(
    val slideNumber: Int,
    val title: String?,
    val bodyParagraphs: List<String>,
    val imageEntryPaths: List<String> = emptyList()
)

/**
 * Random-access OOXML PPTX session backed by [ZipFile] on a scoped cache temp file
 * and [XmlPullParser]. Resolves embedded slide images in `ppt/media/` lazily on [Dispatchers.IO]
 * into a memory-bounded [LruCache] with downsampling to prevent OOM.
 */
class PptxSession private constructor(
    private val tempFile: File,
    private val zipFile: ZipFile,
    val slides: List<PptxSlide>
) {
    private val mutex = Mutex()

    @Volatile
    private var isClosed = false

    private val imageCache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(computeCacheSizeKb()) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun getCachedImage(entryPath: String): Bitmap? {
        if (isClosed) return null
        return imageCache.get(entryPath)
    }

    suspend fun loadImage(entryPath: String): Bitmap? {
        if (isClosed) return null
        imageCache.get(entryPath)?.let { return it }

        return withContext(Dispatchers.IO) {
            mutex.withLock {
                if (isClosed) return@withLock null
                imageCache.get(entryPath)?.let { return@withLock it }

                val entry = zipFile.getEntry(entryPath) ?: return@withLock null
                try {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    zipFile.getInputStream(entry).use { stream ->
                        BitmapFactory.decodeStream(stream, null, bounds)
                    }
                    val srcW = bounds.outWidth
                    val srcH = bounds.outHeight
                    if (srcW <= 0 || srcH <= 0) return@withLock null

                    var sampleSize = 1
                    while ((srcW / sampleSize) > MAX_IMAGE_DIM_PX * 2 ||
                        (srcH / sampleSize) > MAX_IMAGE_DIM_PX * 2
                    ) {
                        sampleSize *= 2
                    }

                    val decodeOpts = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val decoded = zipFile.getInputStream(entry).use { stream ->
                        BitmapFactory.decodeStream(stream, null, decodeOpts)
                    } ?: return@withLock null

                    imageCache.put(entryPath, decoded)
                    decoded
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (isClosed) return@withLock
            isClosed = true
            imageCache.evictAll()
            runCatching { zipFile.close() }
            runCatching { tempFile.delete() }
        }
    }

    companion object {
        private const val COPY_BUFFER_BYTES = 16 * 1024
        private const val MAX_IMAGE_DIM_PX = 1280
        private const val MIN_CACHE_KB = 12 * 1024 // 12 MB
        private const val MAX_CACHE_KB = 48 * 1024 // 48 MB
        private val SLIDE_ENTRY_REGEX = Regex("^ppt/slides/slide(\\d+)\\.xml$", RegexOption.IGNORE_CASE)

        private fun computeCacheSizeKb(): Int {
            val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
            return (maxMemoryKb / 10).coerceIn(MIN_CACHE_KB, MAX_CACHE_KB)
        }

        suspend fun open(context: Context, uri: Uri): Result<PptxSession> {
            val appContext = context.applicationContext
            return withContext(Dispatchers.IO) {
                var tempFile: File? = null
                var zipFile: ZipFile? = null
                try {
                    val createdTemp = File.createTempFile("pptx_viewer_", ".tmp", appContext.cacheDir)
                    tempFile = createdTemp

                    val inputStream = appContext.contentResolver.openInputStream(uri)
                        ?: error("Unable to open PPTX stream")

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

                    val slides = ArrayList<PptxSlide>(16)
                    val entries = openedZip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory) continue
                        val match = SLIDE_ENTRY_REGEX.matchEntire(entry.name)
                        val slideNumber = match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: continue

                        val relsPath = "ppt/slides/_rels/slide$slideNumber.xml.rels"
                        val imageRels = parseSlideImageRels(openedZip, relsPath)

                        openedZip.getInputStream(entry).use { xmlStream ->
                            slides.add(parseSlideXml(xmlStream, slideNumber, imageRels))
                        }
                    }

                    slides.sortBy { it.slideNumber }
                    Result.success(
                        PptxSession(
                            tempFile = createdTemp,
                            zipFile = openedZip,
                            slides = slides
                        )
                    )
                } catch (e: Exception) {
                    AppLogger.e("PptxSession", "Failed to open PPTX: $uri", e)
                    runCatching { zipFile?.close() }
                    runCatching { tempFile?.delete() }
                    Result.failure(e)
                }
            }
        }

        private fun parseSlideImageRels(zipFile: ZipFile, relsPath: String): Map<String, String> {
            val entry = zipFile.getEntry(relsPath) ?: return emptyMap()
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
                            val normalized = normalizeMediaPath(target)
                            if (normalized != null) {
                                map[id] = normalized
                            }
                        }
                    }
                    event = parser.next()
                }
            }
            return map
        }

        private fun normalizeMediaPath(target: String): String? {
            val cleaned = target.trim()
            if (cleaned.startsWith("http://", ignoreCase = true) ||
                cleaned.startsWith("https://", ignoreCase = true)
            ) {
                return null
            }
            val normalized = when {
                cleaned.startsWith("../media/") -> "ppt/${cleaned.removePrefix("../")}"
                cleaned.startsWith("/ppt/media/") -> cleaned.trimStart('/')
                cleaned.startsWith("ppt/media/") -> cleaned
                cleaned.contains("media/") -> "ppt/media/${cleaned.substringAfter("media/")}"
                else -> return null
            }
            val lower = normalized.lowercase()
            val isSupportedRaster = lower.endsWith(".png") ||
                lower.endsWith(".jpg") ||
                lower.endsWith(".jpeg") ||
                lower.endsWith(".webp") ||
                lower.endsWith(".bmp") ||
                lower.endsWith(".gif")
            return if (isSupportedRaster) normalized else null
        }

        private fun parseSlideXml(
            xmlStream: InputStream,
            slideNumber: Int,
            imageRels: Map<String, String>
        ): PptxSlide {
            val parser = Xml.newPullParser().apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                setInput(xmlStream, "UTF-8")
            }

            var slideTitle: String? = null
            val bodyParagraphs = ArrayList<String>(8)
            val imagePaths = LinkedHashSet<String>()

            var inShape = false
            var isTitleShape = false
            var inParagraph = false
            val paragraphBuilder = StringBuilder()

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        when (parser.name) {
                            "sp" -> {
                                inShape = true
                                isTitleShape = false
                            }
                            "ph" -> {
                                if (inShape) {
                                    val phType = findAttributeValue(parser, "type")?.lowercase()
                                    if (phType == "title" || phType == "ctrtitle") {
                                        isTitleShape = true
                                    }
                                }
                            }
                            "blip" -> {
                                val embedId = findAttributeValue(parser, "embed")
                                if (!embedId.isNullOrBlank()) {
                                    imageRels[embedId]?.let { imagePaths.add(it) }
                                }
                            }
                            "p" -> {
                                inParagraph = true
                                paragraphBuilder.setLength(0)
                            }
                            "br" -> {
                                if (inParagraph) {
                                    paragraphBuilder.append('\n')
                                }
                            }
                            "t" -> {
                                if (inParagraph) {
                                    paragraphBuilder.append(readElementText(parser))
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        when (parser.name) {
                            "p" -> {
                                if (inParagraph) {
                                    val text = paragraphBuilder.toString().trim()
                                    if (text.isNotEmpty()) {
                                        if (isTitleShape && slideTitle == null) {
                                            slideTitle = text
                                        } else {
                                            bodyParagraphs.add(text)
                                        }
                                    }
                                    paragraphBuilder.setLength(0)
                                    inParagraph = false
                                }
                            }
                            "sp" -> {
                                inShape = false
                                isTitleShape = false
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            return PptxSlide(
                slideNumber = slideNumber,
                title = slideTitle,
                bodyParagraphs = bodyParagraphs,
                imageEntryPaths = imagePaths.toList()
            )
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
