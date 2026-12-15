package com.example.iptvplayer

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

data class EpgProgram(
    val channelId: String,
    val title: String,
    val startMillis: Long,
    val stopMillis: Long
)

data class ChannelEpgNow(
    val currentTitle: String? = null,
    val nextTitle: String? = null,
    val progress: Float = 0f,
    val timeRange: String = ""
)

object EpgRepository {

    private val channelNameById = HashMap<String, String>()
    private val programsByChannelId = HashMap<String, List<EpgProgram>>()
    private var loadedSourceKey: String = ""

    private val xmltvFormats = listOf(
        SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US),
        SimpleDateFormat("yyyyMMddHHmmssZ", Locale.US),
        SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    )

    suspend fun loadEpgSources(
        urls: List<String>,
        forceReload: Boolean = false
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrls = urls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val key = cleanUrls.joinToString("|")
            if (!forceReload && key == loadedSourceKey && programsByChannelId.isNotEmpty()) {
                return@runCatching programsByChannelId.values.sumOf { it.size }
            }

            if (cleanUrls.isEmpty()) {
                channelNameById.clear()
                programsByChannelId.clear()
                loadedSourceKey = ""
                return@runCatching 0
            }

            val tempNames = HashMap<String, String>()
            val tempPrograms = HashMap<String, MutableList<EpgProgram>>()

            for (url in cleanUrls) {
                runCatching {
                    StreamUtils.openSmartStream(url).use { rawStream ->
                        val stream = wrapPossibleGzip(url, rawStream)
                        parseXmltvStream(stream, tempNames, tempPrograms)
                    }
                }
            }

            val sortedMap = HashMap<String, List<EpgProgram>>(tempPrograms.size)
            for ((chId, list) in tempPrograms) {
                sortedMap[chId] = list.sortedBy { it.startMillis }
            }

            channelNameById.clear()
            channelNameById.putAll(tempNames)

            programsByChannelId.clear()
            programsByChannelId.putAll(sortedMap)

            loadedSourceKey = key
            programsByChannelId.values.sumOf { it.size }
        }
    }

    fun getNowProgram(
        channel: Channel,
        nowMillis: Long = System.currentTimeMillis()
    ): ChannelEpgNow? {
        if (programsByChannelId.isEmpty()) return null

        val resolvedId = resolveChannelId(channel) ?: return null
        val list = programsByChannelId[resolvedId] ?: return null
        if (list.isEmpty()) return null

        val currentIdx = list.indexOfFirst { nowMillis >= it.startMillis && nowMillis < it.stopMillis }
        if (currentIdx >= 0) {
            val current = list[currentIdx]
            val next = list.getOrNull(currentIdx + 1)
            val duration = (current.stopMillis - current.startMillis).coerceAtLeast(1L)
            val progress = ((nowMillis - current.startMillis).toFloat() / duration.toFloat())
                .coerceIn(0f, 1f)
            return ChannelEpgNow(
                currentTitle = current.title,
                nextTitle = next?.title,
                progress = progress,
                timeRange = "${formatHm(current.startMillis)}–${formatHm(current.stopMillis)}"
            )
        }

        val upcoming = list.firstOrNull { it.startMillis > nowMillis } ?: return null
        return ChannelEpgNow(
            currentTitle = null,
            nextTitle = upcoming.title,
            progress = 0f,
            timeRange = "Далее в ${formatHm(upcoming.startMillis)}"
        )
    }

    private fun resolveChannelId(channel: Channel): String? {
        val rawTvgId = channel.tvgId.trim()
        if (rawTvgId.isNotEmpty()) {
            if (programsByChannelId.containsKey(rawTvgId)) return rawTvgId
            val lower = rawTvgId.lowercase(Locale.ROOT)
            programsByChannelId.keys.firstOrNull { it.lowercase(Locale.ROOT) == lower }?.let { return it }
        }

        val targetName = normalizeName(channel.name)
        if (targetName.isEmpty()) return null

        channelNameById.entries.firstOrNull { (chId, xmlName) ->
            val normXml = normalizeName(xmlName)
            normXml == targetName && programsByChannelId.containsKey(chId)
        }?.let { return it.key }

        channelNameById.entries.firstOrNull { (chId, xmlName) ->
            val normXml = normalizeName(xmlName)
            normXml.isNotEmpty() &&
                (normXml.contains(targetName) || targetName.contains(normXml)) &&
                programsByChannelId.containsKey(chId)
        }?.let { return it.key }

        return null
    }

    private fun normalizeName(value: String): String {
        return value.lowercase(Locale.ROOT)
            .replace(Regex("""\b(hd|fhd|uhd|4k|hevc|\+0|\+2|\+3|\+4|\+7)\b"""), " ")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
    }

    private fun wrapPossibleGzip(url: String, rawStream: InputStream): InputStream {
        val buffered = BufferedInputStream(rawStream, 16 * 1024)
        buffered.mark(2)
        val b1 = buffered.read()
        val b2 = buffered.read()
        buffered.reset()
        val isGzipMagic = b1 == 0x1F && b2 == 0x8B
        val isGzName = url.substringBefore('?').endsWith(".gz", ignoreCase = true)
        return if (isGzipMagic || isGzName) {
            GZIPInputStream(buffered)
        } else {
            buffered
        }
    }

    private fun parseXmltvStream(
        inputStream: InputStream,
        channelNames: HashMap<String, String>,
        programsMap: HashMap<String, MutableList<EpgProgram>>
    ) {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, null)

        var eventType = parser.eventType
        var currentChannelId: String? = null
        var inDisplayName = false
        val displayNameBuilder = StringBuilder()

        var progChannelId: String? = null
        var progStart: Long = 0L
        var progStop: Long = 0L
        var progTitle: String? = null
        var inTitle = false
        val titleBuilder = StringBuilder()

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "channel" -> {
                            currentChannelId = parser.getAttributeValue(null, "id")?.trim()
                        }
                        "display-name" -> {
                            if (currentChannelId != null) {
                                inDisplayName = true
                                displayNameBuilder.clear()
                            }
                        }
                        "programme" -> {
                            progChannelId = parser.getAttributeValue(null, "channel")?.trim()
                            progStart = parseXmltvTime(parser.getAttributeValue(null, "start"))
                            progStop = parseXmltvTime(parser.getAttributeValue(null, "stop"))
                            progTitle = null
                        }
                        "title" -> {
                            if (progChannelId != null) {
                                inTitle = true
                                titleBuilder.clear()
                            }
                        }
                    }
                }

                XmlPullParser.TEXT -> {
                    if (inDisplayName) {
                        displayNameBuilder.append(parser.text)
                    } else if (inTitle) {
                        titleBuilder.append(parser.text)
                    }
                }

                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "display-name" -> {
                            if (inDisplayName && !currentChannelId.isNullOrEmpty()) {
                                val name = displayNameBuilder.toString().trim()
                                if (name.isNotEmpty() && !channelNames.containsKey(currentChannelId)) {
                                    channelNames[currentChannelId] = name
                                }
                            }
                            inDisplayName = false
                        }
                        "channel" -> {
                            currentChannelId = null
                        }
                        "title" -> {
                            if (inTitle) {
                                val title = titleBuilder.toString().trim()
                                if (title.isNotEmpty()) {
                                    progTitle = title
                                }
                            }
                            inTitle = false
                        }
                        "programme" -> {
                            val chId = progChannelId
                            val title = progTitle
                            if (!chId.isNullOrEmpty() && !title.isNullOrEmpty() && progStart > 0L) {
                                val effectiveStop = if (progStop > progStart) progStop else progStart + 30L * 60_000L
                                val bucket = programsMap.getOrPut(chId) { ArrayList() }
                                bucket.add(
                                    EpgProgram(
                                        channelId = chId,
                                        title = title,
                                        startMillis = progStart,
                                        stopMillis = effectiveStop
                                    )
                                )
                            }
                            progChannelId = null
                            progStart = 0L
                            progStop = 0L
                            progTitle = null
                        }
                    }
                }
            }
            eventType = parser.next()
        }
    }

    private fun parseXmltvTime(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val cleaned = raw.trim()
        for (fmt in xmltvFormats) {
            val parsed: Date? = runCatching { fmt.parse(cleaned) }.getOrNull()
            if (parsed != null) return parsed.time
        }
        return 0L
    }

    private fun formatHm(millis: Long): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        return sdf.format(Date(millis))
    }
}
