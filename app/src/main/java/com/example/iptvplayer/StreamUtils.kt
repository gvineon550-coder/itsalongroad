package com.example.iptvplayer

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

object StreamUtils {
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    fun openSmartStream(rawUrl: String, retries: Int = 3): InputStream {
        val cleanUrl = rawUrl.trim()
        var lastError: IOException? = null

        for (attempt in 1..retries) {
            try {
                val url = URL(cleanUrl)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 25000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "*/*")
                    setRequestProperty("Accept-Encoding", "gzip, identity")
                    setRequestProperty("Connection", "keep-alive")
                }
                val buffered = BufferedInputStream(conn.inputStream, 65536)
                buffered.mark(4)
                val b1 = buffered.read()
                val b2 = buffered.read()
                buffered.reset()

                val isGzipMagic = (b1 == 0x1F && b2 == 0x8B)
                return if (isGzipMagic || cleanUrl.endsWith(".gz", ignoreCase = true)) {
                    GZIPInputStream(buffered, 65536)
                } else {
                    buffered
                }
            } catch (e: IOException) {
                lastError = e
                if (attempt < retries) {
                    try {
                        Thread.sleep(500L * attempt)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
            }
        }
        throw lastError ?: IOException("Не удалось открыть поток: $cleanUrl")
    }
}
