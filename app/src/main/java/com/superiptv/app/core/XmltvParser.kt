package com.superiptv.app.core

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.InputStream
import java.time.ZoneId
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Low-memory streaming XMLTV parser. It never builds a DOM: programmes are pushed to [onProgramme]
 * as they are read. Supports plain and gzip-compressed XMLTV, timezone offsets and channel aliases.
 */
class XmltvParser(
    private val defaultZone: ZoneId = ZoneId.systemDefault(),
    private val onAlias: (xmltvId: String, normalizedDisplayName: String) -> Unit = { _, _ -> },
    private val onProgramme: (epgId: String, start: Long, end: Long, title: String, desc: String, category: String) -> Unit,
) {
    private val titleBuf = StringBuilder()
    private val descBuf = StringBuilder()
    private val categoryBuf = StringBuilder()
    private val captureBuf = StringBuilder()
    private var captureKind = 0
    private var captureDepth = 0

    fun parse(input: InputStream): Int {
        val buffered = if (input is BufferedInputStream) input else BufferedInputStream(input, 64 * 1024)
        buffered.mark(2)
        val b0 = buffered.read()
        val b1 = buffered.read()
        buffered.reset()
        val source: InputStream = if (b0 == 0x1f && b1 == 0x8b) GZIPInputStream(buffered, 64 * 1024) else buffered

        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = false
        val parser = factory.newPullParser()
        parser.setInput(source, null)

        var count = 0
        var inChannel = false
        var currentChannelId = ""
        var inProgramme = false
        var progChannel = ""
        var progStart = 0L
        var progEnd = 0L
        captureKind = 0
        captureDepth = 0

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.orEmpty().substringAfter(':').lowercase(Locale.ROOT)
                    when (tag) {
                        "channel" -> {
                            currentChannelId = attr(parser, "id").orEmpty().trim().uppercase(Locale.ROOT)
                            inChannel = currentChannelId.isNotEmpty()
                        }
                        "display-name" -> {
                            if (inChannel && currentChannelId.isNotEmpty() && captureKind == 0) {
                                captureBuf.setLength(0)
                                captureKind = 1
                                captureDepth = parser.depth
                            }
                        }
                        "programme" -> {
                            progChannel = attr(parser, "channel").orEmpty().trim().uppercase(Locale.ROOT)
                            val start = Fmt.parseXmltvTime(attr(parser, "start"), defaultZone)
                            val end = Fmt.parseXmltvTime(attr(parser, "stop"), defaultZone)
                            inProgramme = progChannel.isNotEmpty() && start != null && end != null && end > start
                            progStart = start ?: 0L
                            progEnd = end ?: 0L
                            titleBuf.setLength(0)
                            descBuf.setLength(0)
                            categoryBuf.setLength(0)
                        }
                        "title" -> if (inProgramme && titleBuf.isEmpty() && captureKind == 0) startCapture(parser, 2)
                        "desc" -> if (inProgramme && descBuf.isEmpty() && captureKind == 0) startCapture(parser, 3)
                        "category" -> if (inProgramme && categoryBuf.isEmpty() && captureKind == 0) startCapture(parser, 4)
                    }
                }
                XmlPullParser.TEXT -> {
                    if (captureKind != 0) captureBuf.append(parser.text ?: "")
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.orEmpty().substringAfter(':').lowercase(Locale.ROOT)
                    if (captureKind != 0 && parser.depth == captureDepth) {
                        val text = captureBuf.toString().trim()
                        when (captureKind) {
                            1 -> {
                                val norm = Fmt.normalizeEpgName(text)
                                if (norm.isNotEmpty()) onAlias(currentChannelId, norm)
                            }
                            2 -> titleBuf.append(text)
                            3 -> descBuf.append(text)
                            4 -> categoryBuf.append(text)
                        }
                        captureKind = 0
                        captureBuf.setLength(0)
                    }
                    when (tag) {
                        "channel" -> {
                            inChannel = false
                            currentChannelId = ""
                        }
                        "programme" -> {
                            if (inProgramme) {
                                val title = titleBuf.toString().trim().ifEmpty { "Sin título" }
                                onProgramme(
                                    progChannel,
                                    progStart,
                                    progEnd,
                                    title,
                                    descBuf.toString().trim(),
                                    categoryBuf.toString().trim(),
                                )
                                count++
                            }
                            inProgramme = false
                            titleBuf.setLength(0)
                            descBuf.setLength(0)
                            categoryBuf.setLength(0)
                        }
                    }
                }
            }
            event = parser.next()
        }
        return count
    }

    private fun startCapture(parser: XmlPullParser, kind: Int) {
        captureBuf.setLength(0)
        captureKind = kind
        captureDepth = parser.depth
    }

    private fun attr(parser: XmlPullParser, key: String): String? {
        for (i in 0 until parser.attributeCount) {
            val name = parser.getAttributeName(i)
            if (name.equals(key, ignoreCase = true) || name.substringAfter(':').equals(key, ignoreCase = true)) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }
}
