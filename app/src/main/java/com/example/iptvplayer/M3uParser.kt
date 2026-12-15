package com.example.iptvplayer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class Channel(
    val name: String,
    val url: String,
    val group: String = "Общие",
    val tvgId: String = "",
    val logo: String = "",
    val epgUrl: String = "",
    val headers: Map<String, String> = emptyMap()
) {
    val userAgent: String?
        get() = headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
}

data class ParsedM3u(
    val epgUrls: List<String> = emptyList(),
    val channels: List<Channel> = emptyList()
)

object M3uParser {
    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s,]*))""")
    private val epgAttrKeys = setOf("url-tvg", "x-tvg-url", "tvg-url")

    suspend fun loadFromUrl(url: String): Result<List<Channel>> = withContext(Dispatchers.IO) {
        loadParsedFromUrl(url).map { it.channels }
    }

    suspend fun loadParsedFromUrl(url: String): Result<ParsedM3u> = withContext(Dispatchers.IO) {
        runCatching {
            StreamUtils.openSmartStream(url).use { stream ->
                parseStream(stream)
            }
        }
    }

    fun parseStream(inputStream: InputStream): ParsedM3u {
        val epgUrls = linkedSetOf<String>()
        val playlistHeaders = linkedMapOf<String, String>()
        val channels = mutableListOf<Channel>()

        var pendingName: String? = null
        var pendingGroup = "Общие"
        var pendingTvgId = ""
        var pendingLogo = ""
        var pendingEpgUrl = ""
        var pendingHeaders = linkedMapOf<String, String>()

        BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8), 16 * 1024).use { reader ->
            reader.lineSequence().forEach { rawLine ->
                val line = rawLine.trim().removePrefix("\uFEFF")
                if (line.isEmpty()) return@forEach

                when {
                    line.startsWith("#EXTM3U", ignoreCase = true) -> {
                        val attrs = parseAttrs(line.removePrefix("#EXTM3U"))
                        for ((k, v) in attrs) {
                            when (k.lowercase()) {
                                in epgAttrKeys -> if (v.isNotBlank()) {
                                    splitUrls(v).forEach { epgUrls.add(it) }
                                }
                                "user-agent" -> if (v.isNotBlank()) {
                                    playlistHeaders["User-Agent"] = v
                                }
                            }
                        }
                    }

                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        val attrs = parseAttrs(line)
                        pendingGroup = attrs["group-title"]?.ifBlank { "Общие" } ?: "Общие"
                        pendingTvgId = attrs["tvg-id"] ?: ""
                        pendingLogo = attrs["tvg-logo"] ?: ""
                        pendingEpgUrl = attrs["url-tvg"]?.ifBlank { attrs["x-tvg-url"] ?: "" }
                            ?: epgUrls.firstOrNull().orEmpty()

                        val commaIndex = findTitleCommaIndex(line)
                        pendingName = if (commaIndex >= 0) {
                            line.substring(commaIndex + 1).trim().ifBlank { "Канал" }
                        } else {
                            attrs["tvg-name"]?.ifBlank { "Канал" } ?: "Канал"
                        }

                        pendingHeaders = linkedMapOf<String, String>().apply {
                            putAll(playlistHeaders)
                        }
                        for ((k, v) in attrs) {
                            if (k.lowercase() in epgAttrKeys && v.isNotBlank()) {
                                splitUrls(v).forEach { epgUrls.add(it) }
                            }
                        }
                    }

                    line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                        applyVlcOption(line.substringAfter(":", "").trim(), pendingHeaders)
                    }

                    line.startsWith("#KODIPROP:", ignoreCase = true) -> {
                        applyKodiProp(line.substringAfter(":", "").trim(), pendingHeaders)
                    }

                    line.startsWith("#") -> Unit

                    else -> {
                        val (cleanUrl, pipeHeaders) = extractPipeHeaders(line)
                        if (cleanUrl.isBlank()) return@forEach

                        val finalHeaders = linkedMapOf<String, String>().apply {
                            putAll(pendingHeaders)
                            putAll(pipeHeaders)
                        }

                        val name = pendingName ?: cleanUrl.substringAfterLast('/').ifBlank { "Канал" }
                        channels.add(
                            Channel(
                                name = name,
                                url = cleanUrl,
                                group = pendingGroup,
                                tvgId = pendingTvgId,
                                logo = pendingLogo,
                                epgUrl = pendingEpgUrl.ifBlank { epgUrls.firstOrNull().orEmpty() },
                                headers = finalHeaders
                            )
                        )

                        pendingName = null
                        pendingGroup = "Общие"
                        pendingTvgId = ""
                        pendingLogo = ""
                        pendingEpgUrl = ""
                        pendingHeaders = linkedMapOf()
                    }
                }
            }
        }

        return ParsedM3u(
            epgUrls = epgUrls.toList(),
            channels = channels
        )
    }

    fun parseReader(reader: BufferedReader): List<Channel> {
        val result = mutableListOf<Channel>()
        val epgUrls = linkedSetOf<String>()
        val playlistHeaders = linkedMapOf<String, String>()

        var pendingName: String? = null
        var pendingGroup = "Общие"
        var pendingTvgId = ""
        var pendingLogo = ""
        var pendingEpgUrl = ""
        var pendingHeaders = linkedMapOf<String, String>()

        reader.lineSequence().forEach { rawLine ->
            val line = rawLine.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) return@forEach

            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    val attrs = parseAttrs(line.removePrefix("#EXTM3U"))
                    for ((k, v) in attrs) {
                        when (k.lowercase()) {
                            in epgAttrKeys -> if (v.isNotBlank()) {
                                splitUrls(v).forEach { epgUrls.add(it) }
                            }
                            "user-agent" -> if (v.isNotBlank()) {
                                playlistHeaders["User-Agent"] = v
                            }
                        }
                    }
                }

                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val attrs = parseAttrs(line)
                    pendingGroup = attrs["group-title"]?.ifBlank { "Общие" } ?: "Общие"
                    pendingTvgId = attrs["tvg-id"] ?: ""
                    pendingLogo = attrs["tvg-logo"] ?: ""
                    pendingEpgUrl = attrs["url-tvg"]?.ifBlank { attrs["x-tvg-url"] ?: "" }
                        ?: epgUrls.firstOrNull().orEmpty()

                    val commaIndex = findTitleCommaIndex(line)
                    pendingName = if (commaIndex >= 0) {
                        line.substring(commaIndex + 1).trim().ifBlank { "Канал" }
                    } else {
                        attrs["tvg-name"]?.ifBlank { "Канал" } ?: "Канал"
                    }

                    pendingHeaders = linkedMapOf<String, String>().apply {
                        putAll(playlistHeaders)
                    }
                    for ((k, v) in attrs) {
                        if (k.lowercase() in epgAttrKeys && v.isNotBlank()) {
                            splitUrls(v).forEach { epgUrls.add(it) }
                        }
                    }
                }

                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    applyVlcOption(line.substringAfter(":", "").trim(), pendingHeaders)
                }

                line.startsWith("#KODIPROP:", ignoreCase = true) -> {
                    applyKodiProp(line.substringAfter(":", "").trim(), pendingHeaders)
                }

                line.startsWith("#") -> Unit

                else -> {
                    val (cleanUrl, pipeHeaders) = extractPipeHeaders(line)
                    if (cleanUrl.isBlank()) return@forEach

                    val finalHeaders = linkedMapOf<String, String>().apply {
                        putAll(pendingHeaders)
                        putAll(pipeHeaders)
                    }

                    val name = pendingName ?: cleanUrl.substringAfterLast('/').ifBlank { "Канал" }
                    result.add(
                        Channel(
                            name = name,
                            url = cleanUrl,
                            group = pendingGroup,
                            tvgId = pendingTvgId,
                            logo = pendingLogo,
                            epgUrl = pendingEpgUrl.ifBlank { epgUrls.firstOrNull().orEmpty() },
                            headers = finalHeaders
                        )
                    )

                    pendingName = null
                    pendingGroup = "Общие"
                    pendingTvgId = ""
                    pendingLogo = ""
                    pendingEpgUrl = ""
                    pendingHeaders = linkedMapOf()
                }
            }
        }
        return result
    }

    private fun parseAttrs(line: String): Map<String, String> {
        return attrRegex.findAll(line).associate { match ->
            val key = match.groupValues[1].lowercase()
            val value = when {
                match.groupValues[2].isNotEmpty() -> match.groupValues[2]
                match.groupValues[3].isNotEmpty() -> match.groupValues[3]
                else -> match.groupValues[4]
            }.trim()
            key to value
        }
    }

    private fun findTitleCommaIndex(line: String): Int {
        var inQuotes = false
        var quoteChar = '\u0000'
        for (i in line.indices) {
            val c = line[i]
            if (inQuotes) {
                if (c == quoteChar) inQuotes = false
            } else {
                if (c == '"' || c == '\'') {
                    inQuotes = true
                    quoteChar = c
                } else if (c == ',') {
                    return i
                }
            }
        }
        return -1
    }

    private fun splitUrls(raw: String): List<String> {
        return raw.split(',', ';', ' ')
            .map { it.trim() }
            .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
    }

    private fun applyVlcOption(option: String, targetHeaders: MutableMap<String, String>) {
        val eqIdx = option.indexOf('=')
        if (eqIdx <= 0) return
        val key = option.substring(0, eqIdx).trim().lowercase()
        val value = option.substring(eqIdx + 1).trim().trim('"', '\'')
        if (value.isEmpty()) return

        when (key) {
            "http-user-agent" -> targetHeaders["User-Agent"] = value
            "http-referrer", "http-referer" -> targetHeaders["Referer"] = value
            "http-cookie" -> targetHeaders["Cookie"] = value
            "http-header" -> {
                val colonIdx = value.indexOf(':')
                if (colonIdx > 0) {
                    val hName = value.substring(0, colonIdx).trim()
                    val hVal = value.substring(colonIdx + 1).trim()
                    if (hName.isNotEmpty()) targetHeaders[hName] = hVal
                }
            }
        }
    }

    private fun applyKodiProp(prop: String, targetHeaders: MutableMap<String, String>) {
        val eqIdx = prop.indexOf('=')
        if (eqIdx <= 0) return
        val key = prop.substring(0, eqIdx).trim().lowercase()
        val value = prop.substring(eqIdx + 1).trim()
        if (value.isEmpty()) return

        if (key.endsWith("stream_headers") || key.endsWith("http_headers")) {
            for (pair in value.split('&')) {
                val pEq = pair.indexOf('=')
                if (pEq > 0) {
                    val hName = URLDecoder.decode(pair.substring(0, pEq).trim(), StandardCharsets.UTF_8.name())
                    val hVal = URLDecoder.decode(pair.substring(pEq + 1).trim(), StandardCharsets.UTF_8.name())
                    if (hName.isNotEmpty()) targetHeaders[hName] = hVal
                }
            }
        }
    }

    private fun extractPipeHeaders(rawUrl: String): Pair<String, Map<String, String>> {
        val pipeIdx = rawUrl.indexOf('|')
        if (pipeIdx < 0) return rawUrl.trim() to emptyMap()

        val cleanUrl = rawUrl.substring(0, pipeIdx).trim()
        val headerSpec = rawUrl.substring(pipeIdx + 1).trim()
        if (headerSpec.isEmpty()) return cleanUrl to emptyMap()

        val headers = linkedMapOf<String, String>()
        for (part in headerSpec.split('&')) {
            val eqIdx = part.indexOf('=')
            if (eqIdx > 0) {
                val name = URLDecoder.decode(part.substring(0, eqIdx).trim(), StandardCharsets.UTF_8.name())
                val value = URLDecoder.decode(part.substring(eqIdx + 1).trim(), StandardCharsets.UTF_8.name())
                if (name.isNotEmpty()) headers[name] = value
            }
        }
        return cleanUrl to headers
    }
}
