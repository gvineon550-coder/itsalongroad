package com.example.iptvplayer

import java.io.BufferedInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

object StreamUtils {
    fun openSmartStream(rawUrl: String): InputStream {
        val url = URL(rawUrl.trim())
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
        }
        val buffered = BufferedInputStream(conn.inputStream)
        buffered.mark(4)
        val b1 = buffered.read()
        val b2 = buffered.read()
        buffered.reset()
        val isGzipMagic = (b1 == 0x1F && b2 == 0x8B)
        return if (isGzipMagic || rawUrl.trim().endsWith(".gz", ignoreCase = true)) {
            GZIPInputStream(buffered)
        } else {
            buffered
        }
    }
}
