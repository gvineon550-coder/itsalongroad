package com.example.iptvplayer

import android.app.Activity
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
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
    onActivate: () -> Unit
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
                shape = RoundedCornerShape(10.dp)
            )
        } else {
            Modifier
        }
    )

@OptIn(UnstableApi::class)
private fun PlayerView.updateProgressBarVisibility(showForArchive: Boolean) {
    findViewById<View>(androidx.media3.ui.R.id.exo_progress)?.visibility =
        if (showForArchive) View.VISIBLE else View.GONE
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

    var showPlaylistBar by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var showOverlayEpg by remember { mutableStateOf(false) }
    var scheduleChannel by remember { mutableStateOf<Channel?>(null) }
    var archiveLabel by remember { mutableStateOf<String?>(null) }

    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var selectedGroup by remember { mutableStateOf("Все") }
    var searchQuery by remember { mutableStateOf("") }
    var currentChannel by remember { mutableStateOf<Channel?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var retryCounter by remember { mutableIntStateOf(0) }

    val groups = remember(channels) {
        val dynamic = channels.map { it.group.ifBlank { "Общие" } }.distinct()
        listOf("Все") + dynamic
    }

    val filteredChannels = remember(channels, selectedGroup, searchQuery) {
        channels.filter { ch ->
            val groupMatch = selectedGroup == "Все" || ch.group.equals(selectedGroup, ignoreCase = true)
            val query = searchQuery.trim()
            val queryMatch = query.isEmpty() ||
                ch.name.contains(query, ignoreCase = true) ||
                ch.group.contains(query, ignoreCase = true)
            groupMatch && queryMatch
        }
    }

    fun syncEpg(discoveredUrls: List<String> = emptyList(), force: Boolean = false) {
        if (discoveredUrls.isNotEmpty()) {
            autoEpgUrls = prefs.mergeAutoEpgUrls(discoveredUrls)
        }
        customEpgUrl = prefs.getCustomEpgUrl()
        val sources = prefs.getEffectiveEpgUrls()
        effectiveEpgUrls = sources

        if (sources.isEmpty()) {
            epgStatus = "EPG: не задан"
            epgVersion += 1
            return
        }

        scope.launch {
            epgStatus = "EPG: загрузка..."
            EpgRepository.loadEpgSources(sources, forceReload = force).fold(
                onSuccess = { count ->
                    epgStatus = if (count > 0) "EPG: $count передач" else "EPG: пусто"
                    epgVersion += 1
                },
                onFailure = {
                    epgStatus = "EPG: ошибка загрузки"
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

    BackHandler(enabled = scheduleChannel != null || showOverlayEpg || isFullscreen || showPlaylistBar) {
        when {
            scheduleChannel != null -> scheduleChannel = null
            showOverlayEpg -> showOverlayEpg = false
            isFullscreen -> isFullscreen = false
            showPlaylistBar -> showPlaylistBar = false
        }
    }

    val httpFactory = remember {
        DefaultHttpDataSource.Factory()
            .setUserAgent(defaultUserAgent)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(25000)
            .setAllowCrossProtocolRedirects(true)
    }

    val loadControl = remember {
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(8000, 30000, 1500, 3000)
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
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                playWhenReady = true
                repeatMode = Player.REPEAT_MODE_OFF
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
        customArchiveTitle: String? = null
    ) {
        errorText = null
        currentChannel = channel
        archiveLabel = customArchiveTitle
        retryCounter = 0
        prefs.setLastChannelUrl(channel.url)
        applyChannelHeaders(channel)
        val targetUri = customStreamUrl ?: channel.url
        val mediaItem = MediaItem.Builder()
            .setUri(targetUri)
            .setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setMaxPlaybackSpeed(1.03f)
                    .setMinPlaybackSpeed(0.97f)
                    .build()
            )
            .build()
        exoPlayer.setMediaItem(mediaItem)
        exoPlayer.prepare()
        exoPlayer.play()
    }

    LaunchedEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    errorText = null
                    retryCounter = 0
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val active = currentChannel ?: return
                if (retryCounter < 4) {
                    retryCounter += 1
                    errorText = "Сбой потока, переподключение ($retryCounter/4)..."
                    scope.launch {
                        delay(700L * retryCounter)
                        if (currentChannel?.url == active.url) {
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
        onDispose { exoPlayer.release() }
    }

    fun loadPlaylist(url: String, saveAsPlaylist: Boolean = false) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        scope.launch {
            isLoading = true
            errorText = null
            prefs.setActivePlaylistUrl(clean)
            if (saveAsPlaylist) {
                savedPlaylists = prefs.addOrSelectPlaylist(clean)
                activePlaylistId = prefs.getActivePlaylistId()
            }
            M3uParser.loadParsedFromUrl(clean).fold(
                onSuccess = { parsed ->
                    val list = parsed.channels
                    channels = list
                    selectedGroup = "Все"

                    val discovered = buildList {
                        addAll(parsed.epgUrls)
                        list.mapNotNull { it.epgUrl.takeIf(String::isNotBlank) }.forEach { add(it) }
                    }
                    syncEpg(discoveredUrls = discovered, force = false)

                    val lastUrl = prefs.getLastChannelUrl()
                    val targetChannel = list.firstOrNull { it.url == lastUrl } ?: list.firstOrNull()
                    if (targetChannel != null && (currentChannel == null || list.none { it.url == currentChannel?.url })) {
                        startMedia(targetChannel)
                    }
                },
                onFailure = { err ->
                    errorText = "Ошибка плейлиста: ${err.localizedMessage ?: "нет связи"}"
                }
            )
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        syncEpg(force = false)
        loadPlaylist(playlistUrl, saveAsPlaylist = false)
    }

    val activeEpgNow = remember(currentChannel, epgVersion) {
        currentChannel?.let { EpgRepository.getNowProgram(it) }
    }

    val listState = rememberLazyListState()
    var focusedIndex by remember { mutableIntStateOf(-1) }
    var playlistBtnFocused by remember { mutableStateOf(false) }
    var fullscreenBtnFocused by remember { mutableStateOf(false) }
    var overlayEpgBtnFocused by remember { mutableStateOf(false) }
    var loadBtnFocused by remember { mutableStateOf(false) }

    LaunchedEffect(focusedIndex) {
        if (focusedIndex in filteredChannels.indices) {
            listState.animateScrollToItem(focusedIndex)
        }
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
                                    .clickable(enabled = catchupUrl != null) {
                                        if (catchupUrl != null) {
                                            scheduleChannel = null
                                            showOverlayEpg = false
                                            startMedia(
                                                channel = targetCh,
                                                customStreamUrl = catchupUrl,
                                                customArchiveTitle = "Архив: ${prog.title}"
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

    if (isFullscreen) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        setShowNextButton(false)
                        setShowPreviousButton(false)
                        updateProgressBarVisibility(archiveLabel != null)
                    }
                },
                update = { it.updateProgressBarVisibility(archiveLabel != null) },
                modifier = Modifier.fillMaxSize()
            )

            if (showOverlayEpg) {
                Surface(
                    color = Color(0xE60F172A),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp)
                        .fillMaxWidth(0.75f)
                        .clickable {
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
                        .tvSelectable(
                            isFocused = overlayEpgBtnFocused,
                            onFocusChange = { overlayEpgBtnFocused = it },
                            onActivate = { showOverlayEpg = !showOverlayEpg }
                        )
                        .clickable { showOverlayEpg = !showOverlayEpg }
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
                            onActivate = { isFullscreen = false }
                        )
                        .clickable { isFullscreen = false }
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
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        setShowNextButton(false)
                        setShowPreviousButton(false)
                        updateProgressBarVisibility(archiveLabel != null)
                    }
                },
                update = { it.updateProgressBarVisibility(archiveLabel != null) },
                modifier = Modifier.fillMaxSize()
            )
            if (currentChannel == null) {
                Text("Выберите канал", color = Color(0xFF94A3B8))
            }

            if (showOverlayEpg && currentChannel != null) {
                Surface(
                    color = Color(0xE60F172A),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .fillMaxWidth(0.78f)
                        .clickable { scheduleChannel = currentChannel }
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
                        .tvSelectable(
                            isFocused = overlayEpgBtnFocused,
                            onFocusChange = { overlayEpgBtnFocused = it },
                            onActivate = { showOverlayEpg = !showOverlayEpg }
                        )
                        .clickable { showOverlayEpg = !showOverlayEpg }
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
                            onActivate = { isFullscreen = true }
                        )
                        .clickable { isFullscreen = true }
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

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1E293B))
                .clickable(enabled = currentChannel != null) {
                    scheduleChannel = currentChannel
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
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
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = { showPlaylistBar = !showPlaylistBar },
                    border = BorderStroke(
                        1.dp,
                        if (playlistBtnFocused) Color(0xFF38BDF8) else Color(0xFF334155)
                    ),
                    modifier = Modifier
                        .onFocusChanged { playlistBtnFocused = it.isFocused }
                        .focusable()
                ) {
                    Text(if (showPlaylistBar) "Скрыть URL" else "Плейлист")
                }
            }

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
            }
        }

        if (showPlaylistBar) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF1E293B))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (savedPlaylists.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(savedPlaylists, key = { it.id }) { item ->
                            val isCurrent = item.url.equals(playlistUrl.trim(), ignoreCase = true) || item.id == activePlaylistId
                            FilterChip(
                                selected = isCurrent,
                                onClick = {
                                    playlistUrl = item.url
                                    prefs.setActivePlaylistId(item.id)
                                    activePlaylistId = item.id
                                    loadPlaylist(item.url, saveAsPlaylist = false)
                                    showPlaylistBar = false
                                },
                                label = { Text(item.title, maxLines = 1) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = playlistUrl,
                        onValueChange = { playlistUrl = it },
                        singleLine = true,
                        label = { Text("M3U URL") },
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            loadPlaylist(playlistUrl, saveAsPlaylist = true)
                            showPlaylistBar = false
                        },
                        modifier = Modifier
                            .onFocusChanged { loadBtnFocused = it.isFocused }
                            .focusable()
                            .then(
                                if (loadBtnFocused) {
                                    Modifier.border(2.dp, Color.White, RoundedCornerShape(20.dp))
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        Text("Загрузить")
                    }
                }

                Text(
                    text = epgStatus ?: if (customEpgUrl.isNotBlank()) {
                        "EPG (свой): $customEpgUrl"
                    } else if (effectiveEpgUrls.isNotEmpty()) {
                        "EPG (авто): ${effectiveEpgUrls.first()}"
                    } else {
                        "EPG: не задан"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF94A3B8),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            placeholder = { Text("Поиск канала...") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 6.dp)
        ) {
            items(groups) { group ->
                val active = group == selectedGroup
                FilterChip(
                    selected = active,
                    onClick = { selectedGroup = group },
                    label = { Text(group, maxLines = 1) }
                )
            }
        }

        if (errorText != null) {
            Text(
                text = errorText!!,
                color = Color(0xFFF87171),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        if (isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(filteredChannels, key = { idx, ch -> "${ch.url}#$idx" }) { index, channel ->
                    val selected = channel == currentChannel
                    val focused = index == focusedIndex
                    val itemEpg = remember(channel, epgVersion) {
                        EpgRepository.getNowProgram(channel)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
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
                            .padding(12.dp)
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
