#!/usr/bin/env bash
set -euo pipefail

mkdir -p app/src/main/java/com/example/iptvplayer
mkdir -p app/src/main/res/drawable
mkdir -p app/src/main/res/mipmap-anydpi-v26

cat << 'EOF' > settings.gradle.kts
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "IPTVPlayer"
include(":app")
EOF

cat << 'EOF' > build.gradle.kts
plugins {
    id("com.android.application") version "8.7.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
EOF

cat << 'EOF' > gradle.properties
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
android.useAndroidX=true
kotlin.code.style=official
android.nonTransitiveRClass=true
EOF

cat << 'EOF' > app/build.gradle.kts
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.example.iptvplayer"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.iptvplayer"
        minSdk = 24
        targetSdk = 35
        versionCode = 11
        versionName = "3.1.4"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}
dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.11.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    val media3Version = "1.5.0"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-exoplayer-hls:$media3Version")
    implementation("androidx.media3:media3-exoplayer-dash:$media3Version")
    implementation("androidx.media3:media3-datasource:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
}
EOF

cat << 'EOF' > app/proguard-rules.pro
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class androidx.media3.** { *; }
-keep interface androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class org.xmlpull.** { *; }
-keep class org.json.** { *; }
EOF

cat << 'EOF' > app/src/main/res/drawable/ic_launcher_foreground.xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="#0F172A"
        android:pathData="M0,0h108v108h-108z" />
    <path
        android:fillColor="#1E293B"
        android:strokeColor="#38BDF8"
        android:strokeWidth="3"
        android:pathData="M22,30h64a6,6 0 0,1 6,6v36a6,6 0 0,1 -6,6h-64a6,6 0 0,1 -6,-6v-36a6,6 0 0,1 6,-6z" />
    <path
        android:fillColor="#38BDF8"
        android:pathData="M46,43l22,11l-22,11z" />
</vector>
EOF

cat << 'EOF' > app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_foreground" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
EOF

cat << 'EOF' > app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_foreground" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
EOF

cat << 'EOF' > app/src/main/AndroidManifest.xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <application
        android:allowBackup="true"
        android:icon="@mipmap/ic_launcher"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:label="IPTV Плеер"
        android:supportsRtl="true"
        android:usesCleartextTraffic="true"
        android:theme="@android:style/Theme.Material.NoActionBar">
        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
EOF

cat << 'EOF' > app/src/main/java/com/example/iptvplayer/StreamUtils.kt
package com.example.iptvplayer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

enum class StreamHealth {
    UNKNOWN,
    ALIVE,
    DEAD
}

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

    suspend fun probeChannel(channel: Channel): StreamHealth = withContext(Dispatchers.IO) {
        try {
            val url = URL(channel.url.trim())
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                instanceFollowRedirects = true
                setRequestProperty(
                    "User-Agent",
                    channel.userAgent ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                channel.referer?.let { setRequestProperty("Referer", it) }
            }
            val code = conn.responseCode
            conn.inputStream.use { stream ->
                val buf = ByteArray(64)
                stream.read(buf)
            }
            conn.disconnect()
            if (code in 200..399) StreamHealth.ALIVE else StreamHealth.DEAD
        } catch (_: Exception) {
            StreamHealth.DEAD
        }
    }
}
EOF

cat << 'EOF' > app/src/main/java/com/example/iptvplayer/M3uParser.kt
package com.example.iptvplayer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Channel(
    val name: String,
    val url: String,
    val group: String = "Все каналы",
    val tvgId: String = "",
    val userAgent: String? = null,
    val referer: String? = null
)

object M3uParser {
    suspend fun loadFromUrl(playlistUrl: String): Result<List<Channel>> = withContext(Dispatchers.IO) {
        try {
            val trimmed = playlistUrl.trim()
            val text = StreamUtils.openSmartStream(trimmed).bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (!text.contains("#EXTM3U") && !text.contains("#EXTINF")) {
                return@withContext Result.success(listOf(Channel(name = "Прямой поток", url = trimmed)))
            }
            val channels = parseText(text)
            if (channels.isEmpty()) Result.success(listOf(Channel(name = "Прямой эфир", url = trimmed)))
            else Result.success(channels)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseText(content: String): List<Channel> {
        val channels = mutableListOf<Channel>()
        var currentName = "Без названия"
        var currentGroup = "Все каналы"
        var currentTvgId = ""
        var currentUserAgent: String? = null
        var currentReferer: String? = null

        content.lines().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTINF:") -> {
                    currentGroup = Regex("""group-title="([^"]*)"""").find(line)?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: "Все каналы"
                    currentTvgId = Regex("""tvg-id="([^"]*)"""").find(line)?.groupValues?.get(1)?.trim().orEmpty()
                    val tvgName = Regex("""tvg-name="([^"]*)"""").find(line)?.groupValues?.get(1)?.trim()
                    val titleAfterComma = line.substringAfterLast(",").trim()
                    currentName = titleAfterComma.ifBlank { tvgName?.takeIf { it.isNotBlank() } ?: "Канал" }
                }
                line.startsWith("#EXTVLCOPT:http-user-agent=", ignoreCase = true) -> {
                    currentUserAgent = line.substringAfter("=").trim().takeIf { it.isNotBlank() }
                }
                line.startsWith("#EXTVLCOPT:http-referrer=", ignoreCase = true) -> {
                    currentReferer = line.substringAfter("=").trim().takeIf { it.isNotBlank() }
                }
                line.startsWith("#EXTHTTP:", ignoreCase = true) -> {
                    val rawJson = line.substringAfter(":").trim()
                    val uaMatch = Regex(""""user-agent"\s*:\s*"([^"]+)"""", RegexOption.IGNORE_CASE).find(rawJson)
                    val refMatch = Regex(""""referer"\s*:\s*"([^"]+)"""", RegexOption.IGNORE_CASE).find(rawJson)
                    if (uaMatch != null) currentUserAgent = uaMatch.groupValues[1]
                    if (refMatch != null) currentReferer = refMatch.groupValues[1]
                }
                line.isNotEmpty() && !line.startsWith("#") -> {
                    channels.add(
                        Channel(
                            name = currentName,
                            url = line,
                            group = currentGroup,
                            tvgId = currentTvgId,
                            userAgent = currentUserAgent,
                            referer = currentReferer
                        )
                    )
                    currentName = "Без названия"
                    currentTvgId = ""
                    currentUserAgent = null
                    currentReferer = null
                }
            }
        }
        return channels
    }
}
EOF

cat << 'EOF' > app/src/main/java/com/example/iptvplayer/XmltvEpgParser.kt
package com.example.iptvplayer

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.text.SimpleDateFormat
import java.util.Locale

data class EpgProgramme(
    val channelId: String,
    val title: String,
    val startMillis: Long,
    val stopMillis: Long
) {
    fun progress(nowMillis: Long): Float {
        if (stopMillis <= startMillis || nowMillis <= startMillis) return 0f
        if (nowMillis >= stopMillis) return 1f
        return ((nowMillis - startMillis).toFloat() / (stopMillis - startMillis).toFloat()).coerceIn(0f, 1f)
    }
}

data class ChannelEpgInfo(
    val current: EpgProgramme?,
    val next: EpgProgramme?
)

class EpgRepository {
    private var programmesByKey: Map<String, List<EpgProgramme>> = emptyMap()

    suspend fun loadEpg(epgUrl: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val trimmed = epgUrl.trim()
            if (trimmed.isBlank()) {
                programmesByKey = emptyMap()
                return@withContext Result.success(0)
            }
            val channelDisplayToId = mutableMapOf<String, String>()
            val tempList = mutableListOf<EpgProgramme>()

            StreamUtils.openSmartStream(trimmed).use { inputStream ->
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                parser.setInput(inputStream, null)

                var eventType = parser.eventType
                var currentProgChannel = ""
                var currentStart = 0L
                var currentStop = 0L
                var currentTitle = ""
                var inProgramme = false
                var currentTag: String? = null
                var currentChannelId = ""
                var inChannel = false

                while (eventType != XmlPullParser.END_DOCUMENT) {
                    when (eventType) {
                        XmlPullParser.START_TAG -> {
                            currentTag = parser.name
                            when (currentTag) {
                                "channel" -> {
                                    inChannel = true
                                    currentChannelId = parser.getAttributeValue(null, "id").orEmpty().trim()
                                }
                                "programme" -> {
                                    inProgramme = true
                                    currentProgChannel = parser.getAttributeValue(null, "channel").orEmpty().trim()
                                    currentStart = parseXmltvTime(parser.getAttributeValue(null, "start"))
                                    currentStop = parseXmltvTime(parser.getAttributeValue(null, "stop"))
                                    currentTitle = ""
                                }
                            }
                        }
                        XmlPullParser.TEXT -> {
                            val text = parser.text?.trim().orEmpty()
                            if (text.isNotEmpty()) {
                                if (inChannel && currentTag == "display-name" && currentChannelId.isNotEmpty()) {
                                    channelDisplayToId[text.lowercase(Locale.ROOT)] = currentChannelId.lowercase(Locale.ROOT)
                                } else if (inProgramme && currentTag == "title" && currentTitle.isEmpty()) {
                                    currentTitle = text
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.name) {
                                "channel" -> { inChannel = false; currentChannelId = "" }
                                "programme" -> {
                                    if (inProgramme && currentProgChannel.isNotEmpty() && currentTitle.isNotEmpty() && currentStart > 0L) {
                                        tempList.add(EpgProgramme(currentProgChannel.lowercase(Locale.ROOT), currentTitle, currentStart, currentStop))
                                    }
                                    inProgramme = false
                                }
                            }
                            currentTag = null
                        }
                    }
                    eventType = parser.next()
                }
            }

            val grouped = mutableMapOf<String, MutableList<EpgProgramme>>()
            for (prog in tempList) grouped.getOrPut(prog.channelId) { mutableListOf() }.add(prog)
            for ((displayNameKey, xmlChannelId) in channelDisplayToId) {
                grouped[xmlChannelId]?.let { progs ->
                    if (progs.isNotEmpty()) grouped.getOrPut(displayNameKey) { mutableListOf() }.addAll(progs)
                }
            }
            programmesByKey = grouped.mapValues { (_, list) -> list.distinct().sortedBy { it.startMillis } }
            Result.success(tempList.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun getEpgInfo(channel: Channel, nowMillis: Long = System.currentTimeMillis()): ChannelEpgInfo {
        if (programmesByKey.isEmpty()) return ChannelEpgInfo(null, null)
        val candidates = listOfNotNull(
            channel.tvgId.takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT),
            channel.name.lowercase(Locale.ROOT)
        )
        for (key in candidates) {
            val list = programmesByKey[key] ?: continue
            val currentIndex = list.indexOfFirst { prog ->
                nowMillis >= prog.startMillis && (prog.stopMillis <= 0L || nowMillis <= prog.stopMillis)
            }
            if (currentIndex >= 0) {
                val current = list[currentIndex]
                val next = list.getOrNull(currentIndex + 1)
                return ChannelEpgInfo(current, next)
            }
            val upcoming = list.firstOrNull { it.startMillis > nowMillis }
            if (upcoming != null) return ChannelEpgInfo(null, upcoming)
        }
        return ChannelEpgInfo(null, null)
    }

    private fun parseXmltvTime(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val digitsOnly = raw.trim().split(" ").firstOrNull()?.take(14) ?: return 0L
        if (digitsOnly.length < 12) return 0L
        val pattern = if (digitsOnly.length == 14) "yyyyMMddHHmmss" else "yyyyMMddHHmm"
        return try { SimpleDateFormat(pattern, Locale.US).parse(digitsOnly)?.time ?: 0L } catch (_: Exception) { 0L }
    }
}
EOF

cat << 'EOF' > app/src/main/java/com/example/iptvplayer/MainActivity.kt
package com.example.iptvplayer

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class TrackOption(
    val label: String,
    val isDefaultOrOff: Boolean,
    val mediaTrackGroup: TrackGroup? = null,
    val trackIndex: Int = -1
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF38BDF8),
                    background = Color(0xFF0F172A),
                    surface = Color(0xFF1E293B),
                    onSurface = Color(0xFFF8FAFC)
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    IptvAppScreen()
                }
            }
        }
    }
}

private fun isAdultKeywordMatch(text: String): Boolean {
    val lower = text.lowercase(Locale.ROOT)
    val keywords = listOf("18+", "adult", "xxx", "erotic", "эротик", "взросл", "porno", "porn")
    return keywords.any { lower.contains(it) }
}

private fun formatPlaybackError(error: PlaybackException): String {
    return when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Нет соединения с сервером потока"
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "Сервер отклонил запрос (HTTP ошибка / доступ запрещён)"
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> "Некорректный формат потока или плейлиста"
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED -> "Ошибка аппаратного декодера видео"
        else -> "Ошибка потока: ${error.errorCodeName}"
    }
}

@OptIn(UnstableApi::class)
private fun extractTrackOptions(tracks: Tracks, trackType: Int): List<TrackOption> {
    val defaultLabel = when (trackType) {
        C.TRACK_TYPE_VIDEO -> "Авто (адаптивно)"
        C.TRACK_TYPE_AUDIO -> "Авто"
        C.TRACK_TYPE_TEXT -> "Выключены"
        else -> "Авто"
    }
    val options = mutableListOf(TrackOption(label = defaultLabel, isDefaultOrOff = true))
    for (group in tracks.groups) {
        if (group.type == trackType) {
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val format = group.getTrackFormat(i)
                val label = when (trackType) {
                    C.TRACK_TYPE_VIDEO -> {
                        val res = if (format.width > 0 && format.height > 0) "${format.width}×${format.height}"
                        else if (format.height > 0) "${format.height}p" else "Видео ${i + 1}"
                        val fps = if (format.frameRate > 1f) " ${format.frameRate.toInt()}fps" else ""
                        val br = if (format.bitrate > 0) " • ${format.bitrate / 1000} kbps" else ""
                        "$res$fps$br"
                    }
                    C.TRACK_TYPE_AUDIO -> {
                        val lang = format.language?.takeIf { it.isNotBlank() && it != "und" } ?: "Аудио ${i + 1}"
                        val name = format.label?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                        val ch = if (format.channelCount > 0) " • ${format.channelCount}ch" else ""
                        "$lang$name$ch"
                    }
                    C.TRACK_TYPE_TEXT -> {
                        val lang = format.language?.takeIf { it.isNotBlank() && it != "und" } ?: "Субтитры ${i + 1}"
                        val name = format.label?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                        "$lang$name"
                    }
                    else -> format.label ?: "Дорожка ${i + 1}"
                }
                options.add(TrackOption(label, false, group.mediaTrackGroup, i))
            }
        }
    }
    return options
}

@OptIn(UnstableApi::class)
@Composable
fun IptvAppScreen() {
    val context = LocalContext.current
    val view = LocalView.current
    val clipboard = LocalClipboardManager.current
    val prefs = remember { context.getSharedPreferences("iptv_prefs", Context.MODE_PRIVATE) }
    val epgRepo = remember { EpgRepository() }
    val scope = rememberCoroutineScope()

    var playlistUrl by remember { mutableStateOf(prefs.getString("last_url", "https://iptv-org.github.io/iptv/languages/rus.m3u") ?: "") }
    var savedPlaylists by remember {
        mutableStateOf(
            (prefs.getStringSet("saved_playlists", setOf("https://iptv-org.github.io/iptv/languages/rus.m3u")) ?: emptySet()).toList()
        )
    }
    var epgUrl by remember { mutableStateOf(prefs.getString("last_epg_url", "") ?: "") }
    var epgStatus by remember { mutableStateOf<String?>(null) }

    var favorites by remember {
        mutableStateOf((prefs.getStringSet("favorite_urls", emptySet()) ?: emptySet()).toSet())
    }
    var recentUrls by remember {
        mutableStateOf((prefs.getString("recent_urls", "") ?: "").split("|").filter { it.isNotBlank() })
    }
    var lastPlayedUrl by remember { mutableStateOf(prefs.getString("last_played_url", "") ?: "") }

    var parentalPin by remember { mutableStateOf(prefs.getString("parental_pin", "") ?: "") }
    var lockedUrls by remember {
        mutableStateOf((prefs.getStringSet("locked_urls", emptySet()) ?: emptySet()).toSet())
    }
    var autoBlockAdult by remember { mutableStateOf(prefs.getBoolean("auto_block_adult", true)) }
    var unlockedSessionUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingUnlockChannel by remember { mutableStateOf<Channel?>(null) }
    var pendingLockToggleChannel by remember { mutableStateOf<Channel?>(null) }
    var showParentalDialog by remember { mutableStateOf(false) }

    var healthMap by remember { mutableStateOf>(emptyMap()) }
    var isCheckingStreams by remember { mutableStateOf(false) }
    var onlyAliveStreams by remember { mutableStateOf(false) }
    var checkJob by remember { mutableStateOf<Job?>(null) }

    var sleepRemainingSeconds by remember { mutableIntStateOf(0) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }

    var reconnectAttempt by remember { mutableIntStateOf(0) }
    var reconnectTrigger by remember { mutableIntStateOf(0) }

    var isFullscreen by remember { mutableStateOf(false) }
    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var currentChannel by remember { mutableStateOf<Channel?>(null) }
    var selectedGroup by remember { mutableStateOf("Все") }
    var onlyWithEpg by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var showPlaylistDialog by remember { mutableStateOf(false) }
    var showEpgDialog by remember { mutableStateOf(false) }
    var showTracksDialog by remember { mutableStateOf(false) }
    var selectedTrackTab by remember { mutableIntStateOf(0) }

    var currentTracks by remember { mutableStateOf(Tracks.EMPTY) }
    var selectedVideoLabel by remember { mutableStateOf("Авто") }
    var selectedAudioLabel by remember { mutableStateOf("Авто") }
    var selectedTextLabel by remember { mutableStateOf("Выкл") }

    fun isChannelLocked(channel: Channel): Boolean {
        if (parentalPin.isBlank()) return false
        if (unlockedSessionUrls.contains(channel.url)) return false
        if (lockedUrls.contains(channel.url)) return true
        if (autoBlockAdult && (isAdultKeywordMatch(channel.group) || isAdultKeywordMatch(channel.name))) return true
        return false
    }

    fun startStreamHealthCheck(targetList: List<Channel>) {
        checkJob?.cancel()
        if (targetList.isEmpty()) return
        checkJob = scope.launch {
            isCheckingStreams = true
            val semaphore = Semaphore(8)
            val jobs = targetList.take(150).map { ch ->
                launch {
                    semaphore.withPermit {
                        val status = StreamUtils.probeChannel(ch)
                        healthMap = healthMap + (ch.url to status)
                    }
                }
            }
            jobs.joinAll()
            isCheckingStreams = false
        }
    }

    val httpFactory = remember {
        DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36")
            .setAllowCrossProtocolRedirects(true)
    }

    val exoPlayer = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .apply {
                playWhenReady = true
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        errorMessage = formatPlaybackError(error)
                        reconnectTrigger += 1
                    }
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            reconnectAttempt = 0
                            errorMessage = null
                            currentChannel?.let { healthMap = healthMap + (it.url to StreamHealth.ALIVE) }
                        }
                    }
                    override fun onTracksChanged(tracks: Tracks) {
                        currentTracks = tracks
                    }
                })
            }
    }

    DisposableEffect(Unit) {
        onDispose {
            checkJob?.cancel()
            exoPlayer.release()
        }
    }

    LaunchedEffect(reconnectTrigger) {
        val target = currentChannel ?: return@LaunchedEffect
        if (reconnectTrigger == 0) return@LaunchedEffect
        if (reconnectAttempt < 5) {
            val nextAttempt = reconnectAttempt + 1
            reconnectAttempt = nextAttempt
            errorMessage = "Переподключение ($nextAttempt/5)..."
            delay(2000L * nextAttempt)
            if (currentChannel?.url == target.url) {
                exoPlayer.setMediaItem(MediaItem.fromUri(target.url))
                exoPlayer.prepare()
                exoPlayer.play()
            }
        } else {
            errorMessage = "Не удалось восстановить поток после 5 попыток"
        }
    }

    LaunchedEffect(sleepRemainingSeconds) {
        if (sleepRemainingSeconds > 0) {
            delay(1000L)
            if (sleepRemainingSeconds == 1) {
                sleepRemainingSeconds = 0
                exoPlayer.pause()
                (context as? Activity)?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                sleepRemainingSeconds -= 1
            }
        }
    }

    LaunchedEffect(isFullscreen) {
        val activity = context as? Activity ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(activity.window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isFullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val activity = context as? Activity
            if (activity != null) {
                WindowCompat.getInsetsController(activity.window, view).show(WindowInsetsCompat.Type.systemBars())
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    BackHandler(enabled = isFullscreen) {
        isFullscreen = false
    }

    fun toggleFavorite(channel: Channel) {
        val updated = favorites.toMutableSet()
        if (updated.contains(channel.url)) updated.remove(channel.url) else updated.add(channel.url)
        favorites = updated
        prefs.edit().putStringSet("favorite_urls", updated).apply()
    }

    fun toggleManualLock(channel: Channel) {
        val updated = lockedUrls.toMutableSet()
        if (updated.contains(channel.url)) updated.remove(channel.url) else updated.add(channel.url)
        lockedUrls = updated
        prefs.edit().putStringSet("locked_urls", updated).apply()
    }

    fun recordRecent(url: String) {
        val updated = (listOf(url) + recentUrls.filterNot { it == url }).take(25)
        recentUrls = updated
        lastPlayedUrl = url
        prefs.edit()
            .putString("recent_urls", updated.joinToString("|"))
            .putString("last_played_url", url)
            .apply()
    }

    fun startPlaybackDirect(channel: Channel) {
        errorMessage = null
        reconnectAttempt = 0
        currentChannel = channel
        recordRecent(channel.url)
        selectedVideoLabel = "Авто"
        selectedAudioLabel = "Авто"
        selectedTextLabel = "Выкл"

        (context as? Activity)?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val headers = mutableMapOf<String, String>()
        channel.userAgent?.let { headers["User-Agent"] = it }
        channel.referer?.let { headers["Referer"] = it }
        httpFactory.setDefaultRequestProperties(headers)

        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        exoPlayer.setMediaItem(MediaItem.fromUri(channel.url))
        exoPlayer.prepare()
        exoPlayer.play()
    }

    fun selectChannel(channel: Channel) {
        if (isChannelLocked(channel)) {
            pendingUnlockChannel = channel
        } else {
            startPlaybackDirect(channel)
        }
    }

    fun applyTrackSelection(trackType: Int, option: TrackOption) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon().clearOverridesOfType(trackType)
        if (trackType == C.TRACK_TYPE_TEXT) {
            if (option.isDefaultOrOff || option.mediaTrackGroup == null || option.trackIndex < 0) {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                selectedTextLabel = "Выкл"
            } else {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                builder.setOverrideForType(TrackSelectionOverride(option.mediaTrackGroup, option.trackIndex))
                selectedTextLabel = option.label
            }
        } else {
            if (option.isDefaultOrOff || option.mediaTrackGroup == null || option.trackIndex < 0) {
                if (trackType == C.TRACK_TYPE_VIDEO) selectedVideoLabel = "Авто"
                if (trackType == C.TRACK_TYPE_AUDIO) selectedAudioLabel = "Авто"
            } else {
                builder.setOverrideForType(TrackSelectionOverride(option.mediaTrackGroup, option.trackIndex))
                if (trackType == C.TRACK_TYPE_VIDEO) selectedVideoLabel = option.label.substringBefore(" •")
                if (trackType == C.TRACK_TYPE_AUDIO) selectedAudioLabel = option.label.substringBefore(" •")
            }
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    fun loadEpg(url: String) {
        scope.launch {
            prefs.edit().putString("last_epg_url", url).apply()
            if (url.isBlank()) { epgRepo.loadEpg(""); epgStatus = "EPG отключен"; return@launch }
            epgStatus = "Загрузка EPG..."
            epgRepo.loadEpg(url).fold(
                onSuccess = { count -> epgStatus = "EPG загружен ($count передач)" },
                onFailure = { err -> epgStatus = "Ошибка EPG: ${err.localizedMessage}" }
            )
        }
    }

    fun loadPlaylist(url: String) {
        scope.launch {
            val cleanUrl = url.trim()
            if (cleanUrl.isBlank()) return@launch
            isLoading = true
            errorMessage = null
            healthMap = emptyMap()
            val updatedPlaylists = (listOf(cleanUrl) + savedPlaylists.filterNot { it == cleanUrl }).take(10)
            savedPlaylists = updatedPlaylists
            prefs.edit()
                .putString("last_url", cleanUrl)
                .putStringSet("saved_playlists", updatedPlaylists.toSet())
                .apply()
            M3uParser.loadFromUrl(cleanUrl).fold(
                onSuccess = { list ->
                    channels = list
                    selectedGroup = "Все"
                    if (list.isNotEmpty()) {
                        if (currentChannel == null) {
                            val candidate = list.firstOrNull { it.url == lastPlayedUrl } ?: list.first()
                            if (!isChannelLocked(candidate)) {
                                startPlaybackDirect(candidate)
                            }
                        }
                        startStreamHealthCheck(list)
                    }
                },
                onFailure = { err -> errorMessage = "Не удалось загрузить плейлист: ${err.localizedMessage}" }
            )
            isLoading = false
        }
    }

    fun exportBackupJson(): String {
        val root = JSONObject()
        root.put("last_url", playlistUrl)
        root.put("last_epg_url", epgUrl)
        root.put("saved_playlists", JSONArray(savedPlaylists))
        root.put("favorite_urls", JSONArray(favorites.toList()))
        root.put("locked_urls", JSONArray(lockedUrls.toList()))
        root.put("auto_block_adult", autoBlockAdult)
        return root.toString(2)
    }

    fun importBackupJson(raw: String): Boolean {
        return try {
            val root = JSONObject(raw.trim())
            val newUrl = root.optString("last_url", playlistUrl)
            val newEpg = root.optString("last_epg_url", epgUrl)
            val plArr = root.optJSONArray("saved_playlists")
            val favArr = root.optJSONArray("favorite_urls")
            val lockArr = root.optJSONArray("locked_urls")

            val newPlaylists = mutableListOf<String>()
            if (plArr != null) {
                for (i in 0 until plArr.length()) {
                    plArr.optString(i).takeIf { it.isNotBlank() }?.let { newPlaylists.add(it) }
                }
            }
            val newFavs = mutableSetOf<String>()
            if (favArr != null) {
                for (i in 0 until favArr.length()) {
                    favArr.optString(i).takeIf { it.isNotBlank() }?.let { newFavs.add(it) }
                }
            }
            val newLocks = mutableSetOf<String>()
            if (lockArr != null) {
                for (i in 0 until lockArr.length()) {
                    lockArr.optString(i).takeIf { it.isNotBlank() }?.let { newLocks.add(it) }
                }
            }
            val newAutoAdult = root.optBoolean("auto_block_adult", autoBlockAdult)

            if (newPlaylists.isNotEmpty()) savedPlaylists = newPlaylists
            favorites = newFavs
            lockedUrls = newLocks
            autoBlockAdult = newAutoAdult
            playlistUrl = newUrl
            epgUrl = newEpg

            prefs.edit()
                .putString("last_url", newUrl)
                .putString("last_epg_url", newEpg)
                .putStringSet("saved_playlists", savedPlaylists.toSet())
                .putStringSet("favorite_urls", newFavs)
                .putStringSet("locked_urls", newLocks)
                .putBoolean("auto_block_adult", newAutoAdult)
                .apply()

            if (newUrl.isNotBlank()) loadPlaylist(newUrl)
            if (newEpg.isNotBlank()) loadEpg(newEpg)
            true
        } catch (_: Exception) {
            false
        }
    }

    LaunchedEffect(Unit) {
        if (playlistUrl.isNotBlank()) loadPlaylist(playlistUrl)
        if (epgUrl.isNotBlank()) loadEpg(epgUrl)
    }

    val groups = remember(channels, favorites, recentUrls) {
        val extra = buildList {
            add("Все")
            if (recentUrls.isNotEmpty()) add("Недавние")
            if (favorites.isNotEmpty()) add("Избранное")
        }
        extra + channels.map { it.group }.distinct()
    }

    val filteredChannels = remember(channels, selectedGroup, searchQuery, favorites, recentUrls, onlyWithEpg, onlyAliveStreams, healthMap, epgStatus) {
        channels.filter { ch ->
            val matchesGroup = when (selectedGroup) {
                "Все" -> true
                "Недавние" -> recentUrls.contains(ch.url)
                "Избранное" -> favorites.contains(ch.url)
                else -> ch.group == selectedGroup
            }
            val matchesEpg = !onlyWithEpg || epgRepo.getEpgInfo(ch).current != null
            val matchesAlive = !onlyAliveStreams || healthMap[ch.url] == StreamHealth.ALIVE
            matchesGroup && matchesEpg && matchesAlive && (searchQuery.isBlank() || ch.name.contains(searchQuery, ignoreCase = true))
        }.let { list ->
            if (selectedGroup == "Недавние") list.sortedBy { recentUrls.indexOf(it.url).let { idx -> if (idx < 0) Int.MAX_VALUE else idx } }
            else list
        }
    }

    fun switchRelativeChannel(delta: Int) {
        if (filteredChannels.isEmpty()) return
        val idx = filteredChannels.indexOfFirst { it.url == currentChannel?.url }
        val nextIdx = if (idx < 0) 0 else (idx + delta + filteredChannels.size) % filteredChannels.size
        selectChannel(filteredChannels[nextIdx])
    }

    val nowMillis = System.currentTimeMillis()
    val currentEpgInfo = remember(currentChannel, epgStatus) {
        currentChannel?.let { epgRepo.getEpgInfo(it, nowMillis) }
    }
    val aliveCount = remember(healthMap) { healthMap.values.count { it == StreamHealth.ALIVE } }

    Column(modifier = Modifier.fillMaxSize().background(Color(0xFF0F172A))) {
        Box(
            modifier = Modifier
                .then(
                    if (isFullscreen) Modifier.fillMaxSize()
                    else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                )
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            if (currentChannel == null) {
                Text("Выберите канал из списка", color = Color.Gray)
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (sleepRemainingSeconds > 0) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.65f)
                    ) {
                        Text(
                            text = "Сон: ${(sleepRemainingSeconds + 59) / 60} мин",
                            color = Color(0xFF38BDF8),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
                IconButton(
                    onClick = { isFullscreen = !isFullscreen },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                ) {
                    Icon(
                        imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = if (isFullscreen) "Выйти из полного экрана" else "Полноэкранный режим",
                        tint = Color.White
                    )
                }
            }
        }

        if (!isFullscreen) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF1E293B))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentChannel?.name ?: "Нет активного канала",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val statusPrefix = if (isCheckingStreams) {
                            "Проверка потоков: $aliveCount/${healthMap.size}"
                        } else if (aliveCount > 0) {
                            "Живых: $aliveCount/${channels.size}"
                        } else {
                            "Каналов: ${channels.size}"
                        }
                        val epgLine = when {
                            currentEpgInfo?.current != null && currentEpgInfo.next != null ->
                                "Сейчас: ${currentEpgInfo.current.title} • Далее: ${currentEpgInfo.next.title}"
                            currentEpgInfo?.current != null ->
                                "Сейчас: ${currentEpgInfo.current.title}"
                            currentEpgInfo?.next != null ->
                                "Далее: ${currentEpgInfo.next.title}"
                            else -> statusPrefix
                        }
                        Text(
                            text = epgLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (currentEpgInfo?.current != null || currentEpgInfo?.next != null) Color(0xFF38BDF8) else Color(0xFF94A3B8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { switchRelativeChannel(-1) }, enabled = filteredChannels.isNotEmpty()) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Предыдущий канал", tint = Color(0xFF94A3B8))
                    }
                    IconButton(onClick = { switchRelativeChannel(1) }, enabled = filteredChannels.isNotEmpty()) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Следующий канал", tint = Color(0xFF94A3B8))
                    }
                    Button(
                        onClick = { showPlaylistDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("M3U")
                    }
                }

                val prog = currentEpgInfo?.current
                if (prog != null && prog.stopMillis > prog.startMillis) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { prog.progress(nowMillis) },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                        color = Color(0xFF38BDF8),
                        trackColor = Color(0xFF334155)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showTracksDialog = true }) {
                        Icon(Icons.Default.HighQuality, contentDescription = "Дорожки плеера", tint = Color(0xFF38BDF8))
                    }
                    IconButton(onClick = { startStreamHealthCheck(channels) }) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Проверить потоки",
                            tint = if (isCheckingStreams) Color(0xFFFBBF24) else Color(0xFF34D399)
                        )
                    }
                    IconButton(onClick = { showEpgDialog = true }) {
                        Icon(Icons.Default.Tv, contentDescription = "Настройки EPG", tint = Color(0xFF94A3B8))
                    }
                    IconButton(onClick = { showParentalDialog = true }) {
                        Icon(
                            imageVector = if (parentalPin.isNotBlank()) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = "Родительский контроль",
                            tint = if (parentalPin.isNotBlank()) Color(0xFFFBBF24) else Color(0xFF94A3B8)
                        )
                    }
                    IconButton(onClick = { showSleepDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Bedtime,
                            contentDescription = "Таймер сна",
                            tint = if (sleepRemainingSeconds > 0) Color(0xFF38BDF8) else Color(0xFF94A3B8)
                        )
                    }
                    IconButton(onClick = { showBackupDialog = true }) {
                        Icon(Icons.Default.ImportExport, contentDescription = "Резервная копия", tint = Color(0xFF94A3B8))
                    }
                    IconButton(onClick = {
                        currentChannel?.let { startPlaybackDirect(it) } ?: loadPlaylist(playlistUrl)
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Перезапустить поток", tint = Color(0xFF94A3B8))
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Поиск канала...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Очистить поиск")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 6.dp)
            ) {
                item {
                    FilterChip(
                        selected = onlyAliveStreams,
                        onClick = { onlyAliveStreams = !onlyAliveStreams },
                        label = { Text(if (aliveCount > 0) "Живые ($aliveCount)" else "Только живые") }
                    )
                }
                if (epgUrl.isNotBlank()) {
                    item {
                        FilterChip(
                            selected = onlyWithEpg,
                            onClick = { onlyWithEpg = !onlyWithEpg },
                            label = { Text("С программой") }
                        )
                    }
                }
                items(groups) { group ->
                    FilterChip(
                        selected = selectedGroup == group,
                        onClick = { selectedGroup = group },
                        label = { Text(group) }
                    )
                }
            }

            if (errorMessage != null) {
                Text(
                    text = errorMessage!!,
                    color = Color(0xFFF87171),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filteredChannels) { channel ->
                        val isSelected = channel == currentChannel
                        val isFav = favorites.contains(channel.url)
                        val locked = isChannelLocked(channel)
                        val health = healthMap[channel.url] ?: StreamHealth.UNKNOWN
                        val epgInfo = epgRepo.getEpgInfo(channel, nowMillis)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) Color(0xFF0284C7).copy(alpha = 0.25f) else Color(0xFF1E293B))
                                .clickable { selectChannel(channel) }
                                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val healthDotColor = when (health) {
                                StreamHealth.ALIVE -> Color(0xFF34D399)
                                StreamHealth.DEAD -> Color(0xFFF87171)
                                StreamHealth.UNKNOWN -> Color(0xFF64748B)
                            }
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(healthDotColor)
                            )
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = if (locked) Icons.Default.Lock else Icons.Default.LiveTv,
                                contentDescription = null,
                                tint = when {
                                    locked -> Color(0xFFFBBF24)
                                    isSelected -> Color(0xFF38BDF8)
                                    else -> Color(0xFF64748B)
                                }
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = channel.name,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (locked) "Заблокировано PIN-кодом"
                                    else epgInfo.current?.let { "▶ ${it.title}" } ?: channel.group,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        locked -> Color(0xFFFBBF24)
                                        epgInfo.current != null -> Color(0xFF38BDF8)
                                        else -> Color(0xFF94A3B8)
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (parentalPin.isNotBlank()) {
                                IconButton(onClick = { pendingLockToggleChannel = channel }) {
                                    Icon(
                                        imageVector = if (lockedUrls.contains(channel.url)) Icons.Default.Lock else Icons.Default.LockOpen,
                                        contentDescription = "Блокировка канала",
                                        tint = if (lockedUrls.contains(channel.url)) Color(0xFFFBBF24) else Color(0xFF475569)
                                    )
                                }
                            }
                            IconButton(onClick = { toggleFavorite(channel) }) {
                                Icon(
                                    imageVector = if (isFav) Icons.Default.Star else Icons.Default.StarBorder,
                                    contentDescription = if (isFav) "Убрать из избранного" else "В избранное",
                                    tint = if (isFav) Color(0xFFFBBF24) else Color(0xFF64748B)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (pendingUnlockChannel != null) {
        var pinInput by remember { mutableStateOf("") }
        var pinError by remember { mutableStateOf(false) }
        val target = pendingUnlockChannel!!
        AlertDialog(
            onDismissRequest = { pendingUnlockChannel = null },
            title = { Text("Родительский контроль") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Канал «${target.name}» защищён PIN-кодом.")
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 4) { pinInput = it; pinError = false } },
                        label = { Text("Введите 4-значный PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (pinError) Text("Неверный PIN-код", color = Color(0xFFF87171), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (pinInput == parentalPin) {
                        unlockedSessionUrls = unlockedSessionUrls + target.url
                        pendingUnlockChannel = null
                        startPlaybackDirect(target)
                    } else {
                        pinError = true
                    }
                }) { Text("Открыть") }
            },
            dismissButton = { TextButton(onClick = { pendingUnlockChannel = null }) { Text("Отмена") } }
        )
    }

    if (pendingLockToggleChannel != null) {
        var pinInput by remember { mutableStateOf("") }
        var pinError by remember { mutableStateOf(false) }
        val target = pendingLockToggleChannel!!
        AlertDialog(
            onDismissRequest = { pendingLockToggleChannel = null },
            title = { Text("Блокировка канала") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Подтвердите PIN для изменения статуса канала «${target.name}».")
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 4) { pinInput = it; pinError = false } },
                        label = { Text("PIN-код") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (pinError) Text("Неверный PIN-код", color = Color(0xFFF87171), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (pinInput == parentalPin) {
                        toggleManualLock(target)
                        pendingLockToggleChannel = null
                    } else {
                        pinError = true
                    }
                }) { Text("Подтвердить") }
            },
            dismissButton = { TextButton(onClick = { pendingLockToggleChannel = null }) { Text("Отмена") } }
        )
    }

    if (showParentalDialog) {
        var currentPinInput by remember { mutableStateOf("") }
        var newPinInput by remember { mutableStateOf("") }
        var statusMsg by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showParentalDialog = false },
            title = { Text("Родительский контроль") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (parentalPin.isNotBlank()) {
                        OutlinedTextField(
                            value = currentPinInput,
                            onValueChange = { if (it.length <= 4) currentPinInput = it },
                            label = { Text("Текущий PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = newPinInput,
                        onValueChange = { if (it.length <= 4) newPinInput = it },
                        label = { Text(if (parentalPin.isBlank()) "Новый PIN (4 цифры)" else "Новый PIN (пусто — отключить)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = autoBlockAdult,
                            onCheckedChange = {
                                autoBlockAdult = it
                                prefs.edit().putBoolean("auto_block_adult", it).apply()
                            }
                        )
                        Text("Автоблокировка категорий 18+ / XXX", style = MaterialTheme.typography.bodySmall)
                    }
                    if (statusMsg != null) {
                        Text(statusMsg!!, color = Color(0xFFF87171), style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (parentalPin.isNotBlank() && currentPinInput != parentalPin) {
                        statusMsg = "Неверный текущий PIN"
                        return@Button
                    }
                    if (newPinInput.isNotBlank() && newPinInput.length != 4) {
                        statusMsg = "PIN должен состоять из 4 цифр"
                        return@Button
                    }
                    parentalPin = newPinInput
                    unlockedSessionUrls = emptySet()
                    prefs.edit().putString("parental_pin", newPinInput).apply()
                    showParentalDialog = false
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { showParentalDialog = false }) { Text("Закрыть") } }
        )
    }

    if (showSleepDialog) {
        val presets = listOf(0 to "Выключить таймер", 15 to "15 минут", 30 to "30 минут", 45 to "45 минут", 60 to "60 минут", 90 to "90 минут")
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("Таймер сна") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    presets.forEach { (mins, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    sleepRemainingSeconds = mins * 60
                                    showSleepDialog = false
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleepDialog = false }) { Text("Закрыть") } }
        )
    }

    if (showBackupDialog) {
        var jsonText by remember { mutableStateOf(exportBackupJson()) }
        var backupMsg by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            title = { Text("Резервная копия (JSON)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = jsonText,
                        onValueChange = { jsonText = it },
                        label = { Text("JSON настроек, плейлистов и избранного") },
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            clipboard.setText(AnnotatedString(jsonText))
                            backupMsg = "Скопировано в буфер обмена"
                        }) { Text("Копировать") }
                        OutlinedButton(onClick = {
                            val clip = clipboard.getText()?.text
                            if (!clip.isNullOrBlank()) jsonText = clip
                        }) { Text("Вставить") }
                    }
                    if (backupMsg != null) {
                        Text(backupMsg!!, style = MaterialTheme.typography.bodySmall, color = Color(0xFF38BDF8))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (importBackupJson(jsonText)) {
                        showBackupDialog = false
                    } else {
                        backupMsg = "Ошибка чтения JSON"
                    }
                }) { Text("Импортировать") }
            },
            dismissButton = { TextButton(onClick = { showBackupDialog = false }) { Text("Закрыть") } }
        )
    }

    if (showTracksDialog) {
        val videoOptions = remember(currentTracks) { extractTrackOptions(currentTracks, C.TRACK_TYPE_VIDEO) }
        val audioOptions = remember(currentTracks) { extractTrackOptions(currentTracks, C.TRACK_TYPE_AUDIO) }
        val textOptions = remember(currentTracks) { extractTrackOptions(currentTracks, C.TRACK_TYPE_TEXT) }
        val activeType = when (selectedTrackTab) { 0 -> C.TRACK_TYPE_VIDEO; 1 -> C.TRACK_TYPE_AUDIO; else -> C.TRACK_TYPE_TEXT }
        val activeOptions = when (selectedTrackTab) { 0 -> videoOptions; 1 -> audioOptions; else -> textOptions }

        AlertDialog(
            onDismissRequest = { showTracksDialog = false },
            title = {
                Column {
                    Text("Дорожки плеера")
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Видео: $selectedVideoLabel • Аудио: $selectedAudioLabel • Субтитры: $selectedTextLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF94A3B8),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            text = {
                Column {
                    TabRow(selectedTabIndex = selectedTrackTab) {
                        Tab(selected = selectedTrackTab == 0, onClick = { selectedTrackTab = 0 }, text = { Text("Видео") })
                        Tab(selected = selectedTrackTab == 1, onClick = { selectedTrackTab = 1 }, text = { Text("Аудио") })
                        Tab(selected = selectedTrackTab == 2, onClick = { selectedTrackTab = 2 }, text = { Text("Субтитры") })
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        activeOptions.forEach { option ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { applyTrackSelection(activeType, option); showTracksDialog = false }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(option.label, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTracksDialog = false }) { Text("Закрыть") } }
        )
    }

    if (showPlaylistDialog) {
        var tempUrl by remember { mutableStateOf(playlistUrl) }
        AlertDialog(
            onDismissRequest = { showPlaylistDialog = false },
            title = { Text("Ссылка на M3U / поток") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tempUrl, onValueChange = { tempUrl = it }, label = { Text("URL плейлиста (.m3u / .m3u.gz / .m3u8)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (savedPlaylists.isNotEmpty()) {
                        Text("Сохранённые плейлисты:", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
                        savedPlaylists.take(4).forEach { saved ->
                            Text(
                                text = saved,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF38BDF8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { tempUrl = saved }
                                    .padding(vertical = 4.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { playlistUrl = tempUrl; showPlaylistDialog = false; loadPlaylist(tempUrl) }) { Text("Загрузить") } },
            dismissButton = { TextButton(onClick = { showPlaylistDialog = false }) { Text("Отмена") } }
        )
    }

    if (showEpgDialog) {
        var tempEpg by remember { mutableStateOf(epgUrl) }
        AlertDialog(
            onDismissRequest = { showEpgDialog = false },
            title = { Text("Телепрограмма (XMLTV EPG)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tempEpg, onValueChange = { tempEpg = it }, label = { Text("URL файла XMLTV (.xml / .xml.gz)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (epgStatus != null) Text(text = epgStatus!!, style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
                }
            },
            confirmButton = { Button(onClick = { epgUrl = tempEpg; showEpgDialog = false; loadEpg(tempEpg) }) { Text("Применить") } },
            dismissButton = { TextButton(onClick = { showEpgDialog = false }) { Text("Отмена") } }
        )
    }
}
EOF
