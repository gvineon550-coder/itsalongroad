package com.example.iptvplayer

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val GITHUB_OWNER = "gvineon550-coder"
private const val GITHUB_REPO = "itsalongroad"

private data class GhReleaseInfo(
    val tagName: String,
    val versionCode: Int,
    val apkUrl: String,
    val apkName: String
)

private suspend fun queryLatestGitHubRelease(
    owner: String,
    repo: String,
    userAgent: String
): Result<GhReleaseInfo?> = withContext(Dispatchers.IO) {
    runCatching {
        val apiUrl = "https://api.github.com/repos/${owner.trim()}/${repo.trim()}/releases/latest"
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 15000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        val body = conn.inputStream.use { it.bufferedReader(Charsets.UTF_8).readText() }
        val json = JSONObject(body)
        val tag = json.optString("tag_name", "").trim()
        val assets = json.optJSONArray("assets")
        var apkUrl = ""
        var apkName = ""
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val item = assets.optJSONObject(i) ?: continue
                val name = item.optString("name", "")
                val url = item.optString("browser_download_url", "")
                if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                    apkName = name
                    apkUrl = url
                    break
                }
            }
        }
        if (apkUrl.isEmpty()) return@runCatching null
        val code = tag.filter { it.isDigit() }.toIntOrNull() ?: 0
        GhReleaseInfo(
            tagName = tag.ifEmpty { "latest" },
            versionCode = code,
            apkUrl = apkUrl,
            apkName = apkName.ifEmpty { "update.apk" }
        )
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        AppLog.log("APP", "MainActivity создан")
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF38BDF8),
                    background = Color(0xFF0F172A),
                    surface = Color(0xFF1E293B),
                    onSurface = Color(0xFFF8FAFC)
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0F172A)
                ) {
                    IptvPlayerScreen()
                }
            }
        }
    }
}

private fun Modifier.tvSelectable(
    isFocused: Boolean,
    onFocusChange: (Boolean) -> Unit,
    onActivate: () -> Unit,
    borderRadiusDp: Int = 10
): Modifier = this
    .onFocusChanged { onFocusChange(it.isFocused) }
    .focusable()
    .onKeyEvent { event ->
        if (event.type == KeyEventType.KeyUp &&
            (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter)
        ) {
            onActivate()
            true
        } else {
            false
        }
    }
    .then(
        if (isFocused) {
            Modifier.border(
                width = 2.dp,
                color = Color(0xFF38BDF8),
                shape = RoundedCornerShape(borderRadiusDp.dp)
            )
        } else {
            Modifier
        }
    )

private fun buildOffsetArchiveUri(baseChannelUrl: String, offsetSec: Long): String {
    val cleanBase = baseChannelUrl
        .substringBefore("?offset=")
        .substringBefore("&offset=")
    val sep = if (cleanBase.contains("?")) "&" else "?"
    return "${cleanBase}${sep}offset=-${offsetSec.coerceAtLeast(1L)}"
}

@OptIn(UnstableApi::class)
private fun PlayerView.syncPlaybackUi(
    isArchive: Boolean,
    showControls: Boolean,
    revealNow: Boolean,
    onArchiveSeek: ((Long) -> Unit)? = null
) {
    findViewById<View>(androidx.media3.ui.R.id.exo_progress)?.visibility =
        if (isArchive) View.VISIBLE else View.GONE
    setShowFastForwardButton(isArchive)
    setShowRewindButton(isArchive)

    val rewBtn = findViewById<View>(androidx.media3.ui.R.id.exo_rew)
    val ffwdBtn = findViewById<View>(androidx.media3.ui.R.id.exo_ffwd)
    if (isArchive && onArchiveSeek != null) {
        rewBtn?.setOnClickListener { onArchiveSeek(-15_000L) }
        ffwdBtn?.setOnClickListener { onArchiveSeek(30_000L) }
    } else {
        rewBtn?.setOnClickListener(null)
        ffwdBtn?.setOnClickListener(null)
    }

    useController = showControls
    if (showControls) {
        controllerShowTimeoutMs = 3500
        controllerAutoShow = false
        if (revealNow) {
            showController()
        }
    } else {
        hideController()
    }
}

@OptIn(UnstableApi::class)
@Composable
fun IptvPlayerScreen() {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val prefs = remember { AppPrefs(context) }

    val defaultUserAgent = remember {
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }

    var savedPlaylists by remember { mutableStateOf(prefs.getPlaylists()) }
    var activePlaylistId by remember { mutableStateOf(prefs.getActivePlaylistId()) }
    var playlistUrl by remember { mutableStateOf(prefs.getActivePlaylistUrl()) }
    var customEpgUrl by remember { mutableStateOf(prefs.getCustomEpgUrl()) }
    var autoEpgUrls by remember { mutableStateOf(prefs.getAutoEpgUrls()) }
    var effectiveEpgUrls by remember { mutableStateOf(prefs.getEffectiveEpgUrls()) }
    var epgVersion by remember { mutableIntStateOf(0) }
    var epgStatus by remember { mutableStateOf<String?>(null) }

    var otaStatus by remember { mutableStateOf<String?>(null) }
    var otaRelease by remember { mutableStateOf<GhReleaseInfo?>(null) }
    var otaDownloading by remember { mutableStateOf(false) }
    var otaProgress by remember { mutableIntStateOf(0) }
    var downloadedApkFile by remember { mutableStateOf<File?>(null) }

    var showSettingsScreen by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var showPlayerControls by remember { mutableStateOf(false) }
    var revealControllerTick by remember { mutableIntStateOf(0) }
    var showOverlayEpg by remember { mutableStateOf(false) }
    var showOverlayChannelList by remember { mutableStateOf(false) }
    var uiActivityTick by remember { mutableIntStateOf(0) }
    var scheduleChannel by remember { mutableStateOf<Channel?>(null) }
    var archiveLabel by remember { mutableStateOf<String?>(null) }
    var isArchiveMode by remember { mutableStateOf(false) }
    var lastArchiveUrl by remember { mutableStateOf<String?>(null) }
    var lastArchiveDurationMs by remember { mutableStateOf<Long?>(null) }
    var archiveBaseUrl by remember { mutableStateOf<String?>(null) }
    var archiveStartEpochSec by remember { mutableStateOf<Long?>(null) }
    var archiveCurrentOffsetSec by remember { mutableStateOf<Long?>(null) }

    var lastBackPressMs by remember { mutableLongStateOf(0L) }
    var exitHintVisible by remember { mutableStateOf(false) }

    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var selectedGroup by remember { mutableStateOf("Все") }
    var searchQuery by remember { mutableStateOf("") }
    var currentChannel by remember { mutableStateOf<Channel?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var retryCounter by remember { mutableIntStateOf(0) }

    val overlayEpgFocusRequester = remember { FocusRequester() }
    val overlayChannelFocusRequester = remember { FocusRequester() }
    val settingsBtnFocusRequester = remember { FocusRequester() }
    val firstChannelFocusRequester = remember { FocusRequester() }

    LaunchedEffect(exitHintVisible) {
        if (exitHintVisible) {
            delay(2500L)
            exitHintVisible = false
        }
    }

    fun bumpPlayerUi(revealControls: Boolean = true) {
        if (revealControls) {
            showPlayerControls = true
            revealControllerTick += 1
        }
        uiActivityTick += 1
    }

    LaunchedEffect(showPlayerControls, showOverlayEpg, showOverlayChannelList, uiActivityTick) {
        if (showPlayerControls || showOverlayEpg || showOverlayChannelList) {
            delay(4500L)
            showPlayerControls = false
            showOverlayEpg = false
            showOverlayChannelList = false
        }
    }

    LaunchedEffect(showPlayerControls, showOverlayChannelList, isFullscreen) {
        if (showOverlayChannelList) {
            delay(60L)
            runCatching { overlayChannelFocusRequester.requestFocus() }
        } else if (showPlayerControls) {
            delay(50L)
            runCatching { overlayEpgFocusRequester.requestFocus() }
        }
    }

    fun launchDownloadedOrPromptPermission(apk: File) {
        if (activity != null && !OtaUpdater.canRequestPackageInstalls(context)) {
            downloadedApkFile = apk
            otaStatus = "Разрешите установку из неизвестных источников для этого приложения"
            OtaUpdater.openUnknownSourcesSettings(activity)
            return
        }
        OtaUpdater.installApk(context, apk).fold(
            onSuccess = {
                otaStatus = "Запущен установщик APK"
                AppLog.log("OTA", "Запущен установщик: ${apk.absolutePath}")
            },
            onFailure = { err ->
                otaStatus = "Ошибка запуска установщика: ${err.localizedMessage}"
                AppLog.log("OTA", "Ошибка установки APK: ${err.localizedMessage}")
            }
        )
    }

    fun checkGitHubUpdate() {
        scope.launch {
            otaStatus = "GitHub: проверка последнего релиза..."
            otaRelease = null
            downloadedApkFile = null
            val curCode = OtaUpdater.currentVersionCode(context)
            queryLatestGitHubRelease(GITHUB_OWNER, GITHUB_REPO, defaultUserAgent).fold(
                onSuccess = { rel ->
                    if (rel == null) {
                        otaStatus = "GitHub: в последнем релизе нет .apk"
                    } else if (rel.versionCode > curCode || (rel.versionCode == 0 && rel.tagName.isNotBlank())) {
                        otaRelease = rel
                        otaStatus = "Найден релиз ${rel.tagName} (${rel.apkName})"
                        AppLog.log("OTA", "Релиз ${rel.tagName}: ${rel.apkUrl}")
                    } else {
                        otaStatus = "Установлена актуальная версия (code=$curCode)"
                    }
                },
                onFailure = { err ->
                    otaStatus = "GitHub ошибка: ${err.localizedMessage ?: "нет связи"}"
                    AppLog.log("OTA", "Ошибка GitHub Releases: ${err.localizedMessage}")
                }
            )
        }
    }

    fun downloadAndInstallGitHub(release: GhReleaseInfo) {
        if (otaDownloading) return
        scope.launch {
            otaDownloading = true
            otaProgress = 0
            otaStatus = "Скачивание ${release.apkName} (0%)..."
            OtaUpdater.downloadApk(context, release.apkUrl) { pct ->
                otaProgress = pct
                otaStatus = "Скачивание ${release.apkName} ($pct%)..."
            }.fold(
                onSuccess = { file ->
                    otaDownloading = false
                    otaProgress = 100
                    downloadedApkFile = file
                    launchDownloadedOrPromptPermission(file)
                },
                onFailure = { err ->
                    otaDownloading = false
                    otaStatus = "Ошибка скачивания: ${err.localizedMessage ?: "сбой"}"
                    AppLog.log("OTA", "Ошибка скачивания APK: ${err.localizedMessage}")
                }
            )
        }
    }

    val groups = remember(channels) {
        val dynamic = channels.map { it.group.ifBlank { "Общие" } }.distinct()
        listOf("Все") + dynamic
    }

    val filteredChannels = remember(channels, selectedGroup, searchQuery) {
        val query = searchQuery.trim()
        channels.filter { ch ->
            val groupMatch = selectedGroup == "Все" || ch.group.equals(selectedGroup, ignoreCase = true)
            val queryMatch = query.isEmpty() ||
                ch.name.contains(query, ignoreCase = true) ||
                ch.group.contains(query, ignoreCase = true)
            groupMatch && queryMatch
        }
    }

    fun syncEpg(
        discoveredUrls: List<String> = emptyList(),
        force: Boolean = false,
        allowAutoForPlaylist: Boolean = prefs.isActivePlaylistEpgEnabled()
    ) {
        if (discoveredUrls.isNotEmpty() && allowAutoForPlaylist) {
            autoEpgUrls = prefs.mergeAutoEpgUrls(discoveredUrls.take(3))
        }
        customEpgUrl = prefs.getCustomEpgUrl()
        val sources = prefs.getEffectiveEpgUrls(allowAutoForPlaylist = allowAutoForPlaylist).take(3)
        effectiveEpgUrls = sources

        if (sources.isEmpty()) {
            epgStatus = if (!allowAutoForPlaylist && customEpgUrl.isBlank()) {
                "EPG: отключён для плейлиста"
            } else {
                "EPG: не задан"
            }
            AppLog.log("EPG", epgStatus ?: "EPG пуст")
            epgVersion += 1
            return
        }

        scope.launch {
            epgStatus = "EPG: загрузка..."
            AppLog.log("EPG", "Загрузка источников (${sources.size}): ${sources.joinToString()}")
            EpgRepository.loadEpgSources(sources, forceReload = force).fold(
                onSuccess = { count ->
                    epgStatus = if (count > 0) "EPG: $count передач" else "EPG: пусто"
                    AppLog.log("EPG", "Успешно загружено передач: $count")
                    epgVersion += 1
                },
                onFailure = { err ->
                    epgStatus = "EPG: ошибка загрузки"
                    AppLog.log("EPG", "Ошибка загрузки EPG: ${err.localizedMessage ?: err.javaClass.simpleName}")
                    epgVersion += 1
                }
            )
        }
    }

    fun applyFullscreenMode(fullscreen: Boolean) {
        activity?.let { act ->
            val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
            if (fullscreen) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    DisposableEffect(isFullscreen) {
        applyFullscreenMode(isFullscreen)
        onDispose {
            if (isFullscreen) {
                applyFullscreenMode(false)
            }
        }
    }

    val httpFactory = remember {
        DefaultHttpDataSource.Factory()
            .setUserAgent(defaultUserAgent)
            .setConnectTimeoutMs(12000)
            .setReadTimeoutMs(20000)
            .setAllowCrossProtocolRedirects(true)
    }

    val loadControl = remember {
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(15000, 120000, 1500, 3000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
    }

    val renderersFactory = remember {
        DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)
    }

    val exoPlayer = remember {
        ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .setLoadControl(loadControl)
            .setSeekBackIncrementMs(15_000L)
            .setSeekForwardIncrementMs(30_000L)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                playWhenReady = true
                repeatMode = Player.REPEAT_MODE_OFF
            }
    }

    fun exitApplication(reason: String) {
        AppLog.log("APP", "Выход из приложения ($reason)")
        exitHintVisible = false
        exoPlayer.stop()
        activity?.finish()
    }

    val hasOverlayOrSubscreen =
        showDiagnosticsDialog ||
            scheduleChannel != null ||
            showOverlayChannelList ||
            showOverlayEpg ||
            showPlayerControls ||
            isFullscreen ||
            showSettingsScreen

    BackHandler(enabled = hasOverlayOrSubscreen) {
        exitHintVisible = false
        when {
            showDiagnosticsDialog -> showDiagnosticsDialog = false
            scheduleChannel != null -> scheduleChannel = null
            showOverlayChannelList -> showOverlayChannelList = false
            showOverlayEpg -> showOverlayEpg = false
            showPlayerControls -> showPlayerControls = false
            isFullscreen -> isFullscreen = false
            showSettingsScreen -> showSettingsScreen = false
        }
    }

    BackHandler(enabled = !hasOverlayOrSubscreen) {
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs <= 2500L) {
            exitApplication("двойное Назад")
        } else {
            lastBackPressMs = now
            exitHintVisible = true
        }
    }

    fun applyChannelHeaders(channel: Channel) {
        val ua = channel.userAgent?.takeIf { it.isNotBlank() } ?: defaultUserAgent
        val extraHeaders = channel.headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
        httpFactory.setUserAgent(ua)
        httpFactory.setDefaultRequestProperties(extraHeaders)
    }

    fun startMedia(
        channel: Channel,
        customStreamUrl: String? = null,
        customArchiveTitle: String? = null,
        archiveDurationMs: Long? = null,
        archiveStartSec: Long? = null,
        archiveOffsetSec: Long? = null
    ) {
        errorText = null
        currentChannel = channel
        archiveLabel = customArchiveTitle
        isArchiveMode = customStreamUrl != null
        showPlayerControls = false
        showOverlayEpg = false
        showOverlayChannelList = false
        retryCounter = 0
        if (!isArchiveMode) {
            prefs.setLastChannelUrl(channel.url)
            archiveBaseUrl = null
            archiveStartEpochSec = null
            archiveCurrentOffsetSec = null
        } else {
            lastArchiveUrl = customStreamUrl
            lastArchiveDurationMs = archiveDurationMs
            archiveBaseUrl = channel.url
            archiveStartEpochSec = archiveStartSec
            archiveCurrentOffsetSec = archiveOffsetSec
        }
        applyChannelHeaders(channel)
        val targetUri = customStreamUrl ?: channel.url
        AppLog.log(
            if (isArchiveMode) "ARCHIVE" else "LIVE",
            "Канал='${channel.name}', title='${customArchiveTitle ?: "Эфир"}', durMs=${archiveDurationMs ?: -1L}, offsetSec=${archiveOffsetSec ?: -1L}, uri=$targetUri"
        )
        val mediaItem = if (isArchiveMode) {
            exoPlayer.setSeekParameters(SeekParameters.EXACT)
            MediaItem.fromUri(targetUri)
        } else {
            exoPlayer.setSeekParameters(SeekParameters.DEFAULT)
            MediaItem.Builder()
                .setUri(targetUri)
                .setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setMaxPlaybackSpeed(1.03f)
                        .setMinPlaybackSpeed(0.97f)
                        .build()
                )
                .build()
        }
        exoPlayer.setMediaItem(mediaItem)
        exoPlayer.prepare()
        exoPlayer.play()
    }

    fun stepChannelBy(delta: Int) {
        val list = filteredChannels.ifEmpty { channels }
        if (list.isEmpty()) return
        val currentIdx = list.indexOfFirst { it.url == currentChannel?.url }
        val nextIdx = if (currentIdx < 0) {
            0
        } else {
            (currentIdx + delta).mod(list.size)
        }
        startMedia(list[nextIdx])
    }

    fun seekArchiveBy(deltaMs: Long) {
        val activeCh = currentChannel ?: return
        if (!isArchiveMode) return
        exoPlayer.setSeekParameters(SeekParameters.EXACT)

        val currentPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val windowDur = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val candidatePos = currentPos + deltaMs

        if (windowDur > 0L && candidatePos in 0L..windowDur) {
            AppLog.log("SEEK", "Внутри окна: cur=${currentPos}ms, delta=${deltaMs}ms -> pos=${candidatePos}ms")
            exoPlayer.seekTo(candidatePos)
            bumpPlayerUi(true)
            return
        }

        val baseUrl = archiveBaseUrl ?: activeCh.url
        val nowSec = System.currentTimeMillis() / 1000L
        val progDurSec = ((lastArchiveDurationMs ?: 0L) / 1000L).coerceAtLeast(60L)
        val startSec = archiveStartEpochSec ?: (nowSec - (archiveCurrentOffsetSec ?: progDurSec))
        val endSec = startSec + progDurSec

        val currentOffset = archiveCurrentOffsetSec ?: (nowSec - startSec).coerceAtLeast(1L)
        val approxPlaybackSecInProgram = ((nowSec - currentOffset) - startSec + (currentPos / 1000L))
            .coerceIn(0L, progDurSec)
        val targetProgramSec = (approxPlaybackSecInProgram + (deltaMs / 1000L))
            .coerceIn(0L, progDurSec.coerceAtLeast(1L))
        val targetEpochSec = (startSec + targetProgramSec).coerceAtMost(endSec)
        val newOffsetSec = (nowSec - targetEpochSec).coerceAtLeast(1L)
        val nextUrl = buildOffsetArchiveUri(baseUrl, newOffsetSec)

        AppLog.log(
            "SEEK",
            "За пределы окна (${windowDur}ms): delta=${deltaMs}ms, progSec=$approxPlaybackSecInProgram -> $targetProgramSec, newOffset=-${newOffsetSec}s"
        )
        startMedia(
            channel = activeCh,
            customStreamUrl = nextUrl,
            customArchiveTitle = archiveLabel ?: "Архив",
            archiveDurationMs = lastArchiveDurationMs,
            archiveStartSec = startSec,
            archiveOffsetSec = newOffsetSec
        )
        bumpPlayerUi(true)
    }

    LaunchedEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val stateName = when (playbackState) {
                    Player.STATE_IDLE -> "IDLE"
                    Player.STATE_BUFFERING -> "BUFFERING"
                    Player.STATE_READY -> "READY"
                    Player.STATE_ENDED -> "ENDED"
                    else -> "UNKNOWN($playbackState)"
                }
                AppLog.log(
                    "PLAYER",
                    "state=$stateName, isArchive=$isArchiveMode, pos=${exoPlayer.currentPosition}ms, dur=${exoPlayer.duration}ms"
                )
                if (playbackState == Player.STATE_READY) {
                    errorText = null
                    retryCounter = 0
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                AppLog.log(
                    "ERROR",
                    "code=${error.errorCodeName} (${error.errorCode}), isArchive=$isArchiveMode, msg=${error.localizedMessage}"
                )
                val active = currentChannel ?: return
                if (!isArchiveMode && retryCounter < 4) {
                    retryCounter += 1
                    errorText = "Сбой потока, переподключение ($retryCounter/4)..."
                    scope.launch {
                        delay(700L * retryCounter)
                        if (currentChannel?.url == active.url && !isArchiveMode) {
                            applyChannelHeaders(active)
                            exoPlayer.setMediaItem(MediaItem.fromUri(active.url))
                            exoPlayer.prepare()
                            exoPlayer.play()
                        }
                    }
                } else {
                    errorText = "Поток недоступен (${error.errorCodeName})"
                }
            }
        }
        exoPlayer.addListener(listener)
    }

    DisposableEffect(Unit) {
        onDispose {
            AppLog.log("PLAYER", "Освобождение ExoPlayer")
            exoPlayer.release()
        }
    }

    fun loadPlaylist(
        url: String,
        saveAsPlaylist: Boolean = false,
        title: String = "",
        epgEnabled: Boolean? = null
    ) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        scope.launch {
            isLoading = true
            errorText = null
            AppLog.log("PLAYLIST", "Загрузка плейлиста: $clean")
            prefs.setActivePlaylistUrl(clean)
            if (saveAsPlaylist) {
                savedPlaylists = prefs.addOrSelectPlaylist(
                    url = clean,
                    title = title,
                    epgEnabled = epgEnabled ?: true
                )
                activePlaylistId = prefs.getActivePlaylistId()
            }
            val allowAutoEpg = epgEnabled ?: prefs.isActivePlaylistEpgEnabled()
            M3uParser.loadParsedFromUrl(clean).fold(
                onSuccess = { parsed ->
                    val list = parsed.channels
                    channels = list
                    selectedGroup = "Все"
                    AppLog.log("PLAYLIST", "Загружено каналов: ${list.size}, авто-EPG: ${parsed.epgUrls.size}")

                    val lastUrl = prefs.getLastChannelUrl()
                    val targetChannel = list.firstOrNull { it.url == lastUrl } ?: list.firstOrNull()
                    if (targetChannel != null && (currentChannel == null || list.none { it.url == currentChannel?.url })) {
                        startMedia(targetChannel)
                    }

                    val discovered = if (allowAutoEpg) parsed.epgUrls.take(3) else emptyList()
                    syncEpg(
                        discoveredUrls = discovered,
                        force = false,
                        allowAutoForPlaylist = allowAutoEpg
                    )
                },
                onFailure = { err ->
                    val msg = "Ошибка плейлиста: ${err.localizedMessage ?: "нет связи"}"
                    errorText = msg
                    AppLog.log("PLAYLIST", msg)
                }
            )
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        if (playlistUrl.isNotBlank()) {
            loadPlaylist(
                url = playlistUrl,
                saveAsPlaylist = false,
                epgEnabled = prefs.isActivePlaylistEpgEnabled()
            )
        } else {
            syncEpg(force = false)
        }
    }

    val activeEpgNow = remember(currentChannel, epgVersion) {
        currentChannel?.let { EpgRepository.getNowProgram(it) }
    }

    val listState = rememberLazyListState()
    var focusedIndex by remember { mutableIntStateOf(-1) }
    var settingsBtnFocused by remember { mutableStateOf(false) }
    var scheduleCardFocused by remember { mutableStateOf(false) }
    var fullscreenBtnFocused by remember { mutableStateOf(false) }
    var overlayEpgBtnFocused by remember { mutableStateOf(false) }

    LaunchedEffect(filteredChannels.size, selectedGroup, searchQuery) {
        if (filteredChannels.isEmpty()) {
            focusedIndex = -1
        } else if (focusedIndex >= filteredChannels.size) {
            focusedIndex = filteredChannels.lastIndex
        }
    }

    LaunchedEffect(focusedIndex) {
        if (focusedIndex in filteredChannels.indices) {
            listState.animateScrollToItem(focusedIndex)
        }
    }

    LaunchedEffect(showSettingsScreen, isFullscreen, isLoading, filteredChannels.size) {
        if (!showSettingsScreen && !isFullscreen && !isLoading) {
            delay(80L)
            if (filteredChannels.isNotEmpty()) {
                runCatching { firstChannelFocusRequester.requestFocus() }
            } else {
                runCatching { settingsBtnFocusRequester.requestFocus() }
            }
        }
    }

    if (showDiagnosticsDialog) {
        DiagnosticsDialog(
            channelName = currentChannel?.name ?: "Нет",
            isArchiveMode = isArchiveMode,
            lastArchiveUrl = lastArchiveUrl,
            lastArchiveDurationMs = lastArchiveDurationMs,
            playerDurationMs = exoPlayer.duration,
            playerPositionMs = exoPlayer.currentPosition,
            epgStatus = epgStatus,
            onDismiss = { showDiagnosticsDialog = false }
        )
    }

    if (scheduleChannel != null) {
        val targetCh = scheduleChannel!!
        val scheduleList = remember(targetCh, epgVersion) {
            EpgRepository.getChannelSchedule(targetCh)
        }
        val canCatchup = remember(targetCh) {
            EpgRepository.hasCatchup(targetCh)
        }
        AlertDialog(
            onDismissRequest = { scheduleChannel = null },
            containerColor = Color(0xFF1E293B),
            title = {
                Column {
                    Text(targetCh.name, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (canCatchup) {
                            "Архив доступен для прошедших передач"
                        } else {
                            "Телепрограмма канала"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF94A3B8)
                    )
                }
            },
            text = {
                if (scheduleList.isEmpty()) {
                    Text("Программа передач для этого канала не найдена.", color = Color(0xFF94A3B8))
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.heightIn(max = 360.dp)
                    ) {
                        items(scheduleList) { prog ->
                            val catchupUrl = if (prog.isPast) {
                                EpgRepository.buildCatchupUrl(targetCh, prog)
                            } else {
                                null
                            }
                            val durationMs = (prog.stopMillis - prog.startMillis).coerceAtLeast(0L)
                            val startSec = prog.startMillis / 1000L
                            val nowSec = System.currentTimeMillis() / 1000L
                            val offsetSec = (nowSec - startSec).coerceAtLeast(1L)
                            var itemFocused by remember(prog.startMillis, prog.title) { mutableStateOf(false) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        when {
                                            prog.isCurrent -> Color(0xFF0284C7).copy(alpha = 0.25f)
                                            catchupUrl != null -> Color(0xFF0F172A)
                                            else -> Color(0xFF0F172A).copy(alpha = 0.6f)
                                        }
                                    )
                                    .tvSelectable(
                                        isFocused = itemFocused,
                                        onFocusChange = { itemFocused = it },
                                        onActivate = {
                                            if (catchupUrl != null) {
                                                scheduleChannel = null
                                                showOverlayEpg = false
                                                startMedia(
                                                    channel = targetCh,
                                                    customStreamUrl = catchupUrl,
                                                    customArchiveTitle = "Архив: ${prog.title}",
                                                    archiveDurationMs = durationMs,
                                                    archiveStartSec = startSec,
                                                    archiveOffsetSec = offsetSec
                                                )
                                            }
                                        },
                                        borderRadiusDp = 8
                                    )
                                    .clickable(enabled = catchupUrl != null) {
                                        if (catchupUrl != null) {
                                            scheduleChannel = null
                                            showOverlayEpg = false
                                            startMedia(
                                                channel = targetCh,
                                                customStreamUrl = catchupUrl,
                                                customArchiveTitle = "Архив: ${prog.title}",
                                                archiveDurationMs = durationMs,
                                                archiveStartSec = startSec,
                                                archiveOffsetSec = offsetSec
                                            )
                                        }
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = EpgRepository.formatHm(prog.startMillis),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (prog.isCurrent) Color(0xFF38BDF8) else Color(0xFF94A3B8)
                                )
                                Text(
                                    text = prog.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (prog.isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (catchupUrl != null) {
                                    Text(
                                        text = "Архив",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF38BDF8)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { scheduleChannel = null }) {
                    Text("Закрыть")
                }
            }
        )
    }

    if (showSettingsScreen) {
        SettingsScreen(
            savedPlaylists = savedPlaylists,
            activePlaylistId = activePlaylistId,
            activePlaylistUrl = playlistUrl,
            customEpgUrl = customEpgUrl,
            autoEpgUrls = autoEpgUrls,
            effectiveEpgUrls = effectiveEpgUrls,
            epgStatus = epgStatus,
            otaStatus = otaStatus,
            otaRelease = otaRelease,
            otaDownloading = otaDownloading,
            otaProgress = otaProgress,
            downloadedApkFile = downloadedApkFile,
            onBack = { showSettingsScreen = false },
            onExitApp = { exitApplication("кнопка Выход") },
            onOpenDiagnostics = { showDiagnosticsDialog = true },
            onSelectPlaylist = { item ->
                playlistUrl = item.url
                prefs.setActivePlaylistId(item.id)
                activePlaylistId = item.id
                loadPlaylist(
                    url = item.url,
                    saveAsPlaylist = false,
                    epgEnabled = item.epgEnabled
                )
                showSettingsScreen = false
            },
            onTogglePlaylistEpg = { item, enabled ->
                savedPlaylists = prefs.setPlaylistEpgEnabled(item.id, enabled)
                val isCurrent = item.id == activePlaylistId ||
                    item.url.equals(playlistUrl.trim(), ignoreCase = true)
                if (isCurrent) {
                    syncEpg(force = true, allowAutoForPlaylist = enabled)
                }
            },
            onAddAndLoadPlaylist = { title, url, epgEnabled ->
                playlistUrl = url.trim()
                loadPlaylist(
                    url = url,
                    saveAsPlaylist = true,
                    title = title,
                    epgEnabled = epgEnabled
                )
                showSettingsScreen = false
            },
            onDeletePlaylist = { id ->
                savedPlaylists = prefs.removePlaylist(id)
                activePlaylistId = prefs.getActivePlaylistId()
                playlistUrl = prefs.getActivePlaylistUrl()
                syncEpg(force = true)
            },
            onSaveEpg = { epgInput, forceReload ->
                prefs.setCustomEpgUrl(epgInput.trim())
                customEpgUrl = prefs.getCustomEpgUrl()
                syncEpg(force = forceReload)
            },
            onCheckGitHubUpdate = { checkGitHubUpdate() },
            onDownloadAndInstallGitHub = { rel -> downloadAndInstallGitHub(rel) },
            onInstallDownloadedApk = { file -> launchDownloadedOrPromptPermission(file) }
        )
        return
    }

    if (isFullscreen) {
        val overlayList = filteredChannels.ifEmpty { channels }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusable()
                .onKeyEvent { event ->
                    if (event.type == KeyEventType.KeyUp) {
                        when {
                            event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter -> {
                                if (!showOverlayChannelList) {
                                    bumpPlayerUi(!showPlayerControls)
                                }
                                true
                            }
                            event.key == Key.DirectionUp || event.key == Key.DirectionDown -> {
                                if (!showOverlayChannelList && overlayList.isNotEmpty()) {
                                    showOverlayChannelList = true
                                    uiActivityTick += 1
                                    true
                                } else {
                                    false
                                }
                            }
                            event.key == Key.DirectionLeft -> {
                                if (!showOverlayChannelList) {
                                    if (isArchiveMode) seekArchiveBy(-15_000L) else stepChannelBy(-1)
                                    true
                                } else {
                                    false
                                }
                            }
                            event.key == Key.DirectionRight -> {
                                if (!showOverlayChannelList) {
                                    if (isArchiveMode) seekArchiveBy(30_000L) else stepChannelBy(1)
                                    true
                                } else {
                                    false
                                }
                            }
                            isArchiveMode && (event.key == Key.MediaRewind || event.key == Key.MediaPrevious) -> {
                                seekArchiveBy(-15_000L)
                                true
                            }
                            isArchiveMode && (event.key == Key.MediaFastForward || event.key == Key.MediaNext) -> {
                                seekArchiveBy(30_000L)
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                }
                .clickable {
                    val nextState = !showPlayerControls
                    showPlayerControls = nextState
                    if (nextState) {
                        revealControllerTick += 1
                    } else {
                        showOverlayEpg = false
                        showOverlayChannelList = false
                    }
                    uiActivityTick += 1
                },
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        setShowNextButton(false)
                        setShowPreviousButton(false)
                        syncPlaybackUi(
                            isArchive = isArchiveMode,
                            showControls = showPlayerControls,
                            revealNow = showPlayerControls,
                            onArchiveSeek = { delta -> seekArchiveBy(delta) }
                        )
                    }
                },
                update = {
                    it.syncPlaybackUi(
                        isArchive = isArchiveMode,
                        showControls = showPlayerControls,
                        revealNow = revealControllerTick > 0 && showPlayerControls,
                        onArchiveSeek = { delta -> seekArchiveBy(delta) }
                    )
                },
                modifier = Modifier.fillMaxSize()
            )

            if (showOverlayChannelList && overlayList.isNotEmpty()) {
                Surface(
                    color = Color(0xF00F172A),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(16.dp)
                        .fillMaxWidth(0.38f)
                        .fillMaxHeight(0.82f)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Каналы (Назад — закрыть)",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF38BDF8),
                            fontWeight = FontWeight.Bold
                        )
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(overlayList, key = { idx, ch -> "ov_${ch.url}#$idx" }) { idx, ch ->
                                var ovFocused by remember(ch.url, idx) { mutableStateOf(false) }
                                val isCurrent = ch.url == currentChannel?.url
                                val mod = if (idx == 0) {
                                    Modifier.focusRequester(overlayChannelFocusRequester)
                                } else {
                                    Modifier
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(mod)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            when {
                                                isCurrent -> Color(0xFF0284C7).copy(alpha = 0.30f)
                                                ovFocused -> Color(0xFF334155)
                                                else -> Color(0xFF1E293B)
                                            }
                                        )
                                        .tvSelectable(
                                            isFocused = ovFocused,
                                            onFocusChange = { ovFocused = it },
                                            onActivate = { startMedia(ch) },
                                            borderRadiusDp = 8
                                        )
                                        .clickable { startMedia(ch) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = ch.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (showOverlayEpg && currentChannel != null) {
                Surface(
                    color = Color(0xE60F172A),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp)
                        .fillMaxWidth(0.75f)
                        .clickable {
                            bumpPlayerUi(true)
                            currentChannel?.let { scheduleChannel = it }
                        }
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = currentChannel?.name ?: "Канал",
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (archiveLabel != null) {
                            Text(
                                text = archiveLabel!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF38BDF8)
                            )
                        }
                        if (activeEpgNow != null) {
                            val nowLine = if (activeEpgNow.currentTitle != null) {
                                "Сейчас: ${activeEpgNow.currentTitle} (${activeEpgNow.timeRange})"
                            } else {
                                "Далее: ${activeEpgNow.nextTitle.orEmpty()} (${activeEpgNow.timeRange})"
                            }
                            Text(
                                text = nowLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF38BDF8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            activeEpgNow.nextTitle?.let { next ->
                                if (activeEpgNow.currentTitle != null) {
                                    Text(
                                        text = "Далее: $next",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFCBD5E1),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "EPG не загружен",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8)
                            )
                        }
                        Text(
                            text = "Нажмите для расписания и архива",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF94A3B8)
                        )
                    }
                }
            }

            if (showPlayerControls) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                ) {
                    Surface(
                        color = Color(0xCC0F172A),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .focusRequester(overlayEpgFocusRequester)
                            .tvSelectable(
                                isFocused = overlayEpgBtnFocused,
                                onFocusChange = { overlayEpgBtnFocused = it },
                                onActivate = {
                                    showOverlayEpg = !showOverlayEpg
                                    bumpPlayerUi(true)
                                },
                                borderRadiusDp = 8
                            )
                            .clickable {
                                showOverlayEpg = !showOverlayEpg
                                bumpPlayerUi(true)
                            }
                    ) {
                        Text(
                            text = if (showOverlayEpg) "Скрыть EPG" else "EPG",
                            color = Color(0xFF38BDF8),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }

                    Surface(
                        color = Color(0xCC0F172A),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .tvSelectable(
                                isFocused = fullscreenBtnFocused,
                                onFocusChange = { fullscreenBtnFocused = it },
                                onActivate = {
                                    showPlayerControls = false
                                    showOverlayEpg = false
                                    showOverlayChannelList = false
                                    isFullscreen = false
                                },
                                borderRadiusDp = 8
                            )
                            .clickable {
                                showPlayerControls = false
                                showOverlayEpg = false
                                showOverlayChannelList = false
                                isFullscreen = false
                            }
                    ) {
                        Text(
                            text = "Свернуть",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp) {
                    when {
                        !isArchiveMode && event.key == Key.DirectionLeft && searchQuery.isBlank() -> {
                            stepChannelBy(-1)
                            true
                        }
                        !isArchiveMode && event.key == Key.DirectionRight && searchQuery.isBlank() -> {
                            stepChannelBy(1)
                            true
                        }
                        isArchiveMode && searchQuery.isBlank() && (event.key == Key.MediaRewind || event.key == Key.MediaPrevious) -> {
                            seekArchiveBy(-15_000L)
                            true
                        }
                        isArchiveMode && searchQuery.isBlank() && (event.key == Key.MediaFastForward || event.key == Key.MediaNext) -> {
                            seekArchiveBy(30_000L)
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(0.56f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black)
                        .clickable {
                            val nextState = !showPlayerControls
                            showPlayerControls = nextState
                            if (nextState) revealControllerTick += 1 else showOverlayEpg = false
                            uiActivityTick += 1
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                setShowNextButton(false)
                                setShowPreviousButton(false)
                                syncPlaybackUi(
                                    isArchive = isArchiveMode,
                                    showControls = showPlayerControls,
                                    revealNow = showPlayerControls,
                                    onArchiveSeek = { delta -> seekArchiveBy(delta) }
                                )
                            }
                        },
                        update = {
                            it.syncPlaybackUi(
                                isArchive = isArchiveMode,
                                showControls = showPlayerControls,
                                revealNow = revealControllerTick > 0 && showPlayerControls,
                                onArchiveSeek = { delta -> seekArchiveBy(delta) }
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    if (currentChannel == null) {
                        Text(
                            text = if (isLoading) "Загрузка плейлиста..." else "Выберите канал или откройте Настройки",
                            color = Color(0xFF94A3B8)
                        )
                    }

                    if (showOverlayEpg && currentChannel != null) {
                        Surface(
                            color = Color(0xE60F172A),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFF334155)),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                                .fillMaxWidth(0.82f)
                                .clickable {
                                    bumpPlayerUi(true)
                                    scheduleChannel = currentChannel
                                }
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (archiveLabel != null) {
                                    Text(
                                        text = archiveLabel!!,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF38BDF8),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (activeEpgNow != null) {
                                    Text(
                                        text = if (activeEpgNow.currentTitle != null) {
                                            "Сейчас: ${activeEpgNow.currentTitle} (${activeEpgNow.timeRange})"
                                        } else {
                                            "Далее: ${activeEpgNow.nextTitle.orEmpty()} (${activeEpgNow.timeRange})"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFF38BDF8),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    activeEpgNow.nextTitle?.let { next ->
                                        if (activeEpgNow.currentTitle != null) {
                                            Text(
                                                text = "Далее: $next",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFFCBD5E1),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "Нажмите для расписания и архива",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF94A3B8),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (showPlayerControls) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                        ) {
                            Surface(
                                color = Color(0xCC0F172A),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .focusRequester(overlayEpgFocusRequester)
                                    .tvSelectable(
                                        isFocused = overlayEpgBtnFocused,
                                        onFocusChange = { overlayEpgBtnFocused = it },
                                        onActivate = {
                                            showOverlayEpg = !showOverlayEpg
                                            bumpPlayerUi(true)
                                        },
                                        borderRadiusDp = 8
                                    )
                                    .clickable {
                                        showOverlayEpg = !showOverlayEpg
                                        bumpPlayerUi(true)
                                    }
                            ) {
                                Text(
                                    text = if (showOverlayEpg) "Скрыть EPG" else "EPG",
                                    color = Color(0xFF38BDF8),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }

                            Surface(
                                color = Color(0xCC0F172A),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .tvSelectable(
                                        isFocused = fullscreenBtnFocused,
                                        onFocusChange = { fullscreenBtnFocused = it },
                                        onActivate = {
                                            showPlayerControls = false
                                            isFullscreen = true
                                        },
                                        borderRadiusDp = 8
                                    )
                                    .clickable {
                                        showPlayerControls = false
                                        isFullscreen = true
                                    }
                            ) {
                                Text(
                                    text = "Полный экран",
                                    color = Color(0xFF38BDF8),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1E293B))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = currentChannel?.name ?: "Нет активного канала",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        OutlinedButton(
                            onClick = {
                                showPlayerControls = false
                                showOverlayEpg = false
                                exitHintVisible = false
                                showSettingsScreen = true
                            },
                            border = BorderStroke(
                                if (settingsBtnFocused) 2.dp else 1.dp,
                                if (settingsBtnFocused) Color(0xFF38BDF8) else Color(0xFF475569)
                            ),
                            modifier = Modifier
                                .focusRequester(settingsBtnFocusRequester)
                                .onFocusChanged { settingsBtnFocused = it.isFocused }
                        ) {
                            Text("Настройки")
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0F172A).copy(alpha = 0.55f))
                            .onFocusChanged { scheduleCardFocused = it.isFocused }
                            .focusable(enabled = currentChannel != null)
                            .onKeyEvent { event ->
                                if (currentChannel != null && event.type == KeyEventType.KeyUp &&
                                    (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter)
                                ) {
                                    bumpPlayerUi(true)
                                    scheduleChannel = currentChannel
                                    true
                                } else {
                                    false
                                }
                            }
                            .then(
                                if (scheduleCardFocused) {
                                    Modifier.border(1.5.dp, Color(0xFF38BDF8), RoundedCornerShape(8.dp))
                                } else {
                                    Modifier
                                }
                            )
                            .clickable(enabled = currentChannel != null) {
                                bumpPlayerUi(true)
                                scheduleChannel = currentChannel
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (archiveLabel != null) {
                            Text(
                                text = archiveLabel!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF38BDF8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (activeEpgNow != null) {
                            Text(
                                text = if (activeEpgNow.currentTitle != null) {
                                    "Сейчас: ${activeEpgNow.currentTitle} (${activeEpgNow.timeRange})"
                                } else {
                                    "Далее: ${activeEpgNow.nextTitle.orEmpty()} (${activeEpgNow.timeRange})"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF38BDF8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            activeEpgNow.nextTitle?.let { next ->
                                if (activeEpgNow.currentTitle != null) {
                                    Text(
                                        text = "Далее: $next • Нажмите для расписания",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF94A3B8),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        } else if (errorText != null) {
                            Text(
                                text = errorText!!,
                                color = Color(0xFFF87171),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = if (currentChannel != null) "Расписание канала (OK)" else "Программа передач недоступна",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(0.44f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = { Text("Поиск канала...") },
                    modifier = Modifier.fillMaxWidth()
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(groups) { group ->
                        val active = group == selectedGroup
                        var groupFocused by remember(group) { mutableStateOf(false) }
                        FilterChip(
                            selected = active,
                            onClick = { selectedGroup = group },
                            label = { Text(group, maxLines = 1) },
                            modifier = Modifier
                                .onFocusChanged { groupFocused = it.isFocused }
                                .then(
                                    if (groupFocused) Modifier.border(2.dp, Color(0xFF38BDF8), RoundedCornerShape(8.dp))
                                    else Modifier
                                )
                        )
                    }
                }

                if (errorText != null && currentChannel != null) {
                    Text(
                        text = errorText!!,
                        color = Color(0xFFF87171),
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (isLoading && filteredChannels.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (filteredChannels.isEmpty()) {
                    Surface(
                        color = Color(0xFF1E293B),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Список каналов пуст",
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Откройте «Настройки» слева, чтобы указать M3U-плейлист или посмотреть лог.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF94A3B8)
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(filteredChannels, key = { idx, ch -> "${ch.url}#$idx" }) { index, channel ->
                            val selected = channel == currentChannel
                            val focused = index == focusedIndex
                            val itemEpg = remember(channel, epgVersion) {
                                EpgRepository.getNowProgram(channel)
                            }
                            val firstItemModifier = if (index == 0) {
                                Modifier.focusRequester(firstChannelFocusRequester)
                            } else {
                                Modifier
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(firstItemModifier)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            selected -> Color(0xFF0284C7).copy(alpha = 0.28f)
                                            focused -> Color(0xFF334155)
                                            else -> Color(0xFF1E293B)
                                        }
                                    )
                                    .tvSelectable(
                                        isFocused = focused,
                                        onFocusChange = { isNowFocused ->
                                            if (isNowFocused) focusedIndex = index
                                        },
                                        onActivate = { startMedia(channel) }
                                    )
                                    .clickable {
                                        focusedIndex = index
                                        startMedia(channel)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = channel.name,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subLine = if (itemEpg?.currentTitle != null) {
                                    "${channel.group} • ${itemEpg.timeRange} ${itemEpg.currentTitle}"
                                } else if (itemEpg?.nextTitle != null) {
                                    "${channel.group} • ${itemEpg.timeRange}: ${itemEpg.nextTitle}"
                                } else {
                                    channel.group
                                }
                                Text(
                                    text = subLine,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (itemEpg?.currentTitle != null) Color(0xFF93C5FD) else Color(0xFF94A3B8),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        if (exitHintVisible) {
            Surface(
                color = Color(0xF01E293B),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color(0xFF38BDF8)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                Text(
                    text = "Нажмите Назад ещё раз для выхода",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun DiagnosticsDialog(
    channelName: String,
    isArchiveMode: Boolean,
    lastArchiveUrl: String?,
    lastArchiveDurationMs: Long?,
    playerDurationMs: Long,
    playerPositionMs: Long,
    epgStatus: String?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var copiedNotice by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E293B),
        title = {
            Text("Диагностика и лог", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = Color(0xFF0F172A),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Канал: $channelName (${if (isArchiveMode) "АРХИВ" else "ЭФИР"})",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF38BDF8)
                        )
                        Text(
                            text = "EPG dur: ${lastArchiveDurationMs?.let { "${it / 1000}s" } ?: "нет"} | Player dur: ${if (playerDurationMs > 0 && playerDurationMs != C.TIME_UNSET) "${playerDurationMs / 1000}s" else "unset"} | Pos: ${playerPositionMs / 1000}s",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFCBD5E1)
                        )
                        Text(
                            text = epgStatus ?: "EPG: нет данных",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF94A3B8)
                        )
                        Text(
                            text = "Archive URL: ${lastArchiveUrl ?: "ещё не запускался"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFBBF24),
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("IPTV Log", AppLog.dump()))
                            copiedNotice = true
                        }
                    ) {
                        Text(if (copiedNotice) "Скопировано" else "Копировать лог")
                    }
                    OutlinedButton(
                        onClick = {
                            AppLog.clear()
                            copiedNotice = false
                        }
                    ) {
                        Text("Очистить")
                    }
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF0F172A))
                        .padding(8.dp)
                ) {
                    items(AppLog.entries.reversed()) { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = when {
                                "ERROR" in line -> Color(0xFFF87171)
                                "ARCHIVE" in line || "SEEK" in line -> Color(0xFF38BDF8)
                                else -> Color(0xFFE2E8F0)
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        }
    )
}

@Composable
private fun SettingsScreen(
    savedPlaylists: List<SavedPlaylist>,
    activePlaylistId: String?,
    activePlaylistUrl: String,
    customEpgUrl: String,
    autoEpgUrls: List<String>,
    effectiveEpgUrls: List<String>,
    epgStatus: String?,
    otaStatus: String?,
    otaRelease: GhReleaseInfo?,
    otaDownloading: Boolean,
    otaProgress: Int,
    downloadedApkFile: File?,
    onBack: () -> Unit,
    onExitApp: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onSelectPlaylist: (SavedPlaylist) -> Unit,
    onTogglePlaylistEpg: (SavedPlaylist, Boolean) -> Unit,
    onAddAndLoadPlaylist: (title: String, url: String, epgEnabled: Boolean) -> Unit,
    onDeletePlaylist: (id: String) -> Unit,
    onSaveEpg: (epgUrl: String, forceReload: Boolean) -> Unit,
    onCheckGitHubUpdate: () -> Unit,
    onDownloadAndInstallGitHub: (GhReleaseInfo) -> Unit,
    onInstallDownloadedApk: (File) -> Unit
) {
    val context = LocalContext.current
    var newTitle by remember { mutableStateOf("") }
    var newUrl by remember(activePlaylistUrl) { mutableStateOf(activePlaylistUrl) }
    var newPlaylistEpgEnabled by remember { mutableStateOf(true) }
    var epgInput by remember(customEpgUrl) { mutableStateOf(customEpgUrl) }

    var backFocused by remember { mutableStateOf(false) }
    var exitFocused by remember { mutableStateOf(false) }
    var diagFocused by remember { mutableStateOf(false) }
    var savePlaylistFocused by remember { mutableStateOf(false) }
    var saveEpgFocused by remember { mutableStateOf(false) }
    var checkOtaFocused by remember { mutableStateOf(false) }
    var installOtaFocused by remember { mutableStateOf(false) }
    val backFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(50L)
        runCatching { backFocusRequester.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Настройки",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onOpenDiagnostics,
                    border = BorderStroke(
                        1.dp,
                        if (diagFocused) Color(0xFF38BDF8) else Color(0xFF334155)
                    ),
                    modifier = Modifier.onFocusChanged { diagFocused = it.isFocused }
                ) {
                    Text("Лог и диагностика")
                }
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier
                        .focusRequester(backFocusRequester)
                        .onFocusChanged { backFocused = it.isFocused }
                        .then(
                            if (backFocused) Modifier.border(2.dp, Color(0xFF38BDF8), RoundedCornerShape(20.dp))
                            else Modifier
                        )
                ) {
                    Text("Назад")
                }
                Button(
                    onClick = onExitApp,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF991B1B),
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .onFocusChanged { exitFocused = it.isFocused }
                        .then(
                            if (exitFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(20.dp))
                            else Modifier
                        )
                ) {
                    Text("Выход")
                }
            }
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                Surface(
                    color = Color(0xFF1E293B),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Плейлисты M3U", fontWeight = FontWeight.Bold)

                        OutlinedTextField(
                            value = newTitle,
                            onValueChange = { newTitle = it },
                            singleLine = true,
                            label = { Text("Название (необязательно)") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = newUrl,
                            onValueChange = { newUrl = it },
                            singleLine = true,
                            label = { Text("Ссылка на плейлист M3U") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Загружать EPG для этого плейлиста",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Switch(
                                checked = newPlaylistEpgEnabled,
                                onCheckedChange = { newPlaylistEpgEnabled = it }
                            )
                        }

                        Button(
                            onClick = {
                                if (newUrl.isNotBlank()) {
                                    onAddAndLoadPlaylist(newTitle, newUrl, newPlaylistEpgEnabled)
                                    newTitle = ""
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { savePlaylistFocused = it.isFocused }
                                .then(
                                    if (savePlaylistFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(20.dp))
                                    else Modifier
                                )
                        ) {
                            Text("Сохранить и загрузить плейлист")
                        }

                        if (savedPlaylists.isNotEmpty()) {
                            Text(
                                text = "Сохранённые плейлисты:",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF94A3B8)
                            )
                            savedPlaylists.forEach { item ->
                                val isSelected = item.id == activePlaylistId ||
                                    item.url.equals(activePlaylistUrl.trim(), ignoreCase = true)
                                var rowFocused by remember(item.id) { mutableStateOf(false) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (isSelected) Color(0xFF0284C7).copy(alpha = 0.25f)
                                            else Color(0xFF0F172A)
                                        )
                                        .tvSelectable(
                                            isFocused = rowFocused,
                                            onFocusChange = { rowFocused = it },
                                            onActivate = { onSelectPlaylist(item) },
                                            borderRadiusDp = 8
                                        )
                                        .clickable { onSelectPlaylist(item) }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (item.epgEnabled) "EPG: вкл • ${item.url}" else "EPG: выкл • ${item.url}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (item.epgEnabled) Color(0xFF94A3B8) else Color(0xFFFBBF24),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Switch(
                                        checked = item.epgEnabled,
                                        onCheckedChange = { checked -> onTogglePlaylistEpg(item, checked) }
                                    )
                                    TextButton(onClick = { onDeletePlaylist(item.id) }) {
                                        Text("Удалить", color = Color(0xFFF87171))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    color = Color(0xFF1E293B),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Телепрограмма (EPG XMLTV / .gz)", fontWeight = FontWeight.Bold)

                        OutlinedTextField(
                            value = epgInput,
                            onValueChange = { epgInput = it },
                            singleLine = true,
                            label = { Text("Свой URL EPG (пусто = авто из плейлиста)") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onSaveEpg(epgInput, true) },
                                modifier = Modifier
                                    .weight(1f)
                                    .onFocusChanged { saveEpgFocused = it.isFocused }
                                    .then(
                                        if (saveEpgFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(20.dp))
                                        else Modifier
                                    )
                            ) {
                                Text("Применить и обновить")
                            }
                            OutlinedButton(
                                onClick = {
                                    epgInput = ""
                                    onSaveEpg("", true)
                                }
                            ) {
                                Text("Авто")
                            }
                        }

                        Text(
                            text = epgStatus ?: "EPG: не загружен",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF38BDF8)
                        )

                        if (effectiveEpgUrls.isNotEmpty()) {
                            Text(
                                text = "Активные источники: ${effectiveEpgUrls.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (autoEpgUrls.isNotEmpty()) {
                            Text(
                                text = "Найдено в плейлистах: ${autoEpgUrls.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8)
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    color = Color(0xFF1E293B),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Обновление с GitHub ($GITHUB_OWNER/$GITHUB_REPO) • код ${OtaUpdater.currentVersionCode(context)}",
                            fontWeight = FontWeight.Bold
                        )

                        Button(
                            onClick = onCheckGitHubUpdate,
                            enabled = !otaDownloading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { checkOtaFocused = it.isFocused }
                                .then(
                                    if (checkOtaFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(20.dp))
                                    else Modifier
                                )
                        ) {
                            Text("Проверить релиз на GitHub")
                        }

                        if (otaDownloading) {
                            LinearProgressIndicator(
                                progress = { otaProgress / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        val availableRelease = otaRelease
                        if (availableRelease != null && !otaDownloading) {
                            Button(
                                onClick = { onDownloadAndInstallGitHub(availableRelease) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { installOtaFocused = it.isFocused }
                                    .then(
                                        if (installOtaFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(20.dp))
                                        else Modifier
                                    )
                            ) {
                                Text("Скачать и установить ${availableRelease.tagName}")
                            }
                        } else if (downloadedApkFile != null && downloadedApkFile.exists() && !otaDownloading) {
                            val readyApk = downloadedApkFile!!
                            OutlinedButton(
                                onClick = { onInstallDownloadedApk(readyApk) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Установить скачанный APK")
                            }
                        }

                        Text(
                            text = otaStatus ?: "Нажмите «Проверить релиз на GitHub»",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF38BDF8)
                        )
                    }
                }
            }
        }
    }
}
