package com.oli88.officereader.data.parser

import android.content.ContentResolver
import android.net.Uri
import android.util.Xml
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

@Immutable
data class PptxSlide(
    val slideNumber: Int,
    val title: String?,
    val bodyParagraphs: List<String>
)

/**
 * Zero-bloat streaming OOXML PPTX parser built on [ZipInputStream] and [XmlPullParser].
 * Parses slide XML entries in a single stream pass and sorts them numerically.
 */
object PptxParser {

    private const val STREAM_BUFFER_BYTES = 16 * 1024
    private val SLIDE_ENTRY_REGEX = Regex("^ppt/slides/slide(\\d+)\\.xml$", RegexOption.IGNORE_CASE)

    suspend fun parse(contentResolver: ContentResolver, uri: Uri): Result<List<PptxSlide>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val inputStream = contentResolver.openInputStream(uri)
                    ?: error("Unable to open PPTX stream")
                val slides = ArrayList<PptxSlide>(16)

                inputStream.use { rawStream ->
                    ZipInputStream(BufferedInputStream(rawStream, STREAM_BUFFER_BYTES)).use { zip ->
                        var entry = zip.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory) {
                                val match = SLIDE_ENTRY_REGEX.matchEntire(entry.name)
                                val slideNumber = match?.groupValues?.getOrNull(1)?.toIntOrNull()
                                if (slideNumber != null) {
                                    slides.add(parseSlideXml(zip, slideNumber))
                                }
                            }
                            zip.closeEntry()
                            entry = zip.nextEntry
                        }
                    }
                }

                slides.sortBy { it.slideNumber }
                slides
            }
        }

    private fun parseSlideXml(xmlStream: InputStream, slideNumber: Int): PptxSlide {
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(xmlStream, "UTF-8")
        }

        var slideTitle: String? = null
        val bodyParagraphs = ArrayList<String>(8)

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
            bodyParagraphs = bodyParagraphs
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
