package com.example.iptvplayer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader

data class Channel(
    val name: String,
    val url: String,
    val group: String = "Общие",
    val tvgId: String = "",
    val logo: String = ""
)

object M3uParser {
    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*"([^"]*)"""")

    suspend fun loadFromUrl(url: String): Result<List<Channel>> = withContext(Dispatchers.IO) {
        runCatching {
            StreamUtils.openSmartStream(url).use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    parseReader(reader)
                }
            }
        }
    }

    fun parseReader(reader: BufferedReader): List<Channel> {
        val result = mutableListOf<Channel>()
        var pendingName: String? = null
        var pendingGroup = "Общие"
        var pendingTvgId = ""
        var pendingLogo = ""

        reader.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val attrs = attrRegex.findAll(line)
                    .associate { it.groupValues[1].lowercase() to it.groupValues[2].trim() }

                pendingGroup = attrs["group-title"]?.ifBlank { "Общие" } ?: "Общие"
                pendingTvgId = attrs["tvg-id"] ?: ""
                pendingLogo = attrs["tvg-logo"] ?: ""

                val commaIndex = line.indexOf(',')
                pendingName = if (commaIndex >= 0) {
                    line.substring(commaIndex + 1).trim().ifBlank { "Канал" }
                } else {
                    attrs["tvg-name"]?.ifBlank { "Канал" } ?: "Канал"
                }
            } else if (!line.startsWith("#")) {
                val name = pendingName ?: line.substringAfterLast('/').ifBlank { "Канал" }
                result.add(
                    Channel(
                        name = name,
                        url = line,
                        group = pendingGroup,
                        tvgId = pendingTvgId,
                        logo = pendingLogo
                    )
                )
                pendingName = null
                pendingGroup = "Общие"
                pendingTvgId = ""
                pendingLogo = ""
            }
        }
        return result
    }
}
