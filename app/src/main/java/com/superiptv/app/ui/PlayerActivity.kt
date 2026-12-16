package com.superiptv.app.ui

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.superiptv.app.AppGraph
import com.superiptv.app.R
import com.superiptv.app.core.EpgNowNext
import com.superiptv.app.core.Fmt
import com.superiptv.app.core.MediaItem
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.Provider
import com.superiptv.app.core.StreamSource
import com.superiptv.app.core.UrlUtils
import com.superiptv.app.data.IptvRepository
import com.superiptv.app.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException

/**
 * Fullscreen player for live channels and VOD (movies/episodes) built on Media3 ExoPlayer.
 * Tuned for low-RAM devices: SurfaceView, RGB-independent rendering, no controller view overhead,
 * bounded image loading, source fallback (.m3u8 <-> .ts) and automatic reconnect.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class PlayerActivity : FragmentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var repo: IptvRepository

    private var providerId = 0L
    private var mediaId = 0L
    private var queueScope = IptvRepository.SCOPE_ALL
    private var provider: Provider? = null
    private var current: MediaItem? = null
    private var queue: List<MediaItem> = emptyList()
    private var queueIndex = -1
    private var isVod = false
    private var sources: List<StreamSource> = emptyList()
    private var attempt = 0
    private var durationMs = 0L
    private var nowNext: EpgNowNext? = null
    private var panelItems: List<MediaItem> = emptyList()

    private var player: ExoPlayer? = null
    private lateinit var trackSelector: DefaultTrackSelector
    private lateinit var httpFactory: DefaultHttpDataSource.Factory
    private lateinit var mediaSourceFactory: DefaultMediaSourceFactory

    private lateinit var playerView: PlayerView
    private lateinit var playerRoot: View
    private lateinit var loading: ProgressBar
    private lateinit var errorContainer: View
    private lateinit var errorTitle: TextView
    private lateinit var errorText: TextView
    private lateinit var retryBtn: TextView
    private lateinit var errorListBtn: TextView
    private lateinit var topOverlay: View
    private lateinit var bottomOverlay: View
    private lateinit var playerLogo: RemoteImageView
    private lateinit var liveBadge: TextView
    private lateinit var channelNumber: TextView
    private lateinit var channelName: TextView
    private lateinit var programTitle: TextView
    private lateinit var programProgress: ProgressBar
    private lateinit var programTime: TextView
    private lateinit var programNext: TextView
    private lateinit var seekContainer: View
    private lateinit var seekCurrent: TextView
    private lateinit var seekDuration: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var controlsRow: LinearLayout
    private lateinit var btnChannels: TextView
    private lateinit var btnFavorite: TextView
    private lateinit var btnRewind: TextView
    private lateinit var btnPlayPause: TextView
    private lateinit var btnForward: TextView
    private lateinit var btnAspect: TextView
    private lateinit var btnAudio: TextView
    private lateinit var btnSubs: TextView
    private lateinit var btnPip: TextView
    private lateinit var panelScrim: View
    private lateinit var channelPanel: View
    private lateinit var panelSearch: EditText
    private lateinit var panelCount: TextView
    private lateinit var panelList: androidx.recyclerview.widget.RecyclerView
    private lateinit var panelAdapter: PlayerChannelAdapter
    private lateinit var panelLayoutManager: androidx.recyclerview.widget.LinearLayoutManager

    private var pipAvailable = false
    private var dataLoaded = false
    private var controlsVisible = false
    private var panelOpen = false
    private var seekingByUser = false
    private var pendingSeekMs = 0L
    private var lastKnownVodPosMs = 0L
    private var progressTick = 0
    private var wasPlayingBeforeStop = false

    private var retryJob: Job? = null
    private var autoHideJob: Job? = null
    private var epgJob: Job? = null
    private var progressJob: Job? = null
    private var tuneJob: Job? = null

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            when {
                panelOpen -> closePanel()
                controlsVisible -> hideControls()
                else -> finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)
        hideSystemBars(window)

        prefs = AppGraph.prefs
        repo = AppGraph.repo
        providerId = intent.getLongExtra(EXTRA_PROVIDER_ID, 0L)
        mediaId = intent.getLongExtra(EXTRA_MEDIA_ID, 0L)
        queueScope = intent.getLongExtra(EXTRA_QUEUE_SCOPE, IptvRepository.SCOPE_ALL)

        bindViews()
        playerRoot.contentDescription = "Cargando reproductor"
        setupOverlayInsets()
        pipAvailable = Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature("android.software.picture_in_picture")
        btnPip.showIf(pipAvailable)
        onBackPressedDispatcher.addCallback(this, backCallback)

        panelAdapter = PlayerChannelAdapter(showNumbers = { prefs.showChannelNumbers }) { picked ->
            closePanel()
            if (picked.id != current?.id) tune(picked)
        }
        panelLayoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
        panelList.layoutManager = panelLayoutManager
        panelList.adapter = panelAdapter
        panelList.itemAnimator = null
        panelList.setHasFixedSize(true)
        if (resources.configuration.screenWidthDp < 356) {
            channelPanel.layoutParams = channelPanel.layoutParams.apply { width = ViewGroup.LayoutParams.MATCH_PARENT }
        }

        setupListeners()
        applyAspect(showToast = false)
        playerView.requestFocus()
        loading.show()
        lifecycleScope.launch { loadDataAndStart() }
    }

    private fun isAddedContext(): Boolean = !isFinishing && !isDestroyed

    private fun bindViews() {
        playerRoot = findViewById(R.id.playerRoot)
        playerView = findViewById(R.id.playerView)
        loading = findViewById(R.id.playerLoading)
        errorContainer = findViewById(R.id.playerErrorContainer)
        errorTitle = findViewById(R.id.playerErrorTitle)
        errorText = findViewById(R.id.playerErrorText)
        retryBtn = findViewById(R.id.playerRetryBtn)
        errorListBtn = findViewById(R.id.playerErrorListBtn)
        topOverlay = findViewById(R.id.topOverlay)
        bottomOverlay = findViewById(R.id.bottomOverlay)
        playerLogo = findViewById(R.id.playerLogo)
        liveBadge = findViewById(R.id.playerLiveBadge)
        channelNumber = findViewById(R.id.playerChannelNumber)
        channelName = findViewById(R.id.playerChannelName)
        programTitle = findViewById(R.id.playerProgramTitle)
        programProgress = findViewById(R.id.playerProgramProgress)
        programTime = findViewById(R.id.playerProgramTime)
        programNext = findViewById(R.id.playerProgramNext)
        seekContainer = findViewById(R.id.seekContainer)
        seekCurrent = findViewById(R.id.seekCurrent)
        seekDuration = findViewById(R.id.seekDuration)
        seekBar = findViewById(R.id.seekBar)
        controlsRow = findViewById(R.id.controlsRow)
        btnChannels = findViewById(R.id.btnChannels)
        btnFavorite = findViewById(R.id.btnFavorite)
        btnRewind = findViewById(R.id.btnRewind)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnForward = findViewById(R.id.btnForward)
        btnAspect = findViewById(R.id.btnAspect)
        btnAudio = findViewById(R.id.btnAudio)
        btnSubs = findViewById(R.id.btnSubs)
        btnPip = findViewById(R.id.btnPip)
        panelScrim = findViewById(R.id.panelScrim)
        channelPanel = findViewById(R.id.channelPanel)
        panelSearch = findViewById(R.id.panelSearch)
        panelCount = findViewById(R.id.panelCount)
        panelList = findViewById(R.id.panelList)
    }

    private fun setupOverlayInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(topOverlay) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(20.dp + bars.left, 14.dp + bars.top, 20.dp + bars.right, 34.dp)
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(bottomOverlay) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(16.dp + bars.left, 44.dp, 16.dp + bars.right, 14.dp + bars.bottom)
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(channelPanel) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(14.dp + bars.left, 14.dp + bars.top, 14.dp + bars.right, 14.dp + bars.bottom)
            insets
        }
    }

    // ------------------------------------------------------------ data / player setup

    private suspend fun loadDataAndStart() {
        dataLoaded = false
        val prov = AppGraph.providers.value.firstOrNull { it.id == providerId }
            ?: withContext(Dispatchers.IO) { repo.getProvider(providerId) }
        val item = withContext(Dispatchers.IO) { repo.getMediaById(mediaId) }
        if (prov == null || item == null) {
            showFatal("No se encontró el contenido o la lista ya no existe.")
            return
        }
        provider = prov
        isVod = item.kind != MediaKind.LIVE
        if (!isVod) {
            // Huge panels can have 20k+ live channels. Loading all of them into the player queue
            // would waste RAM and delay playback, so the queue is bounded and prefers the current
            // category (its neighbours) when "Todos" is too large.
            val scopeForQueue = if (queueScope == IptvRepository.SCOPE_ALL && prov.liveCount > QUEUE_SOFT_LIMIT) {
                item.categoryId.takeIf { it > 0 } ?: IptvRepository.SCOPE_ALL
            } else {
                queueScope
            }
            var list = withContext(Dispatchers.IO) {
                repo.getLiveChannels(prov.id, scopeForQueue, limit = QUEUE_SOFT_LIMIT, offset = 0)
            }
            if (list.isEmpty()) list = listOf(item)
            if (list.none { it.id == item.id }) list = list + item
            queue = list
            queueIndex = list.indexOfFirst { it.id == item.id }
        } else {
            queue = listOf(item)
            queueIndex = 0
        }
        initPlayer()
        dataLoaded = true
        val startItem = if (!isVod) queue.getOrElse(queueIndex) { item } else item
        tune(startItem, initial = true)
    }

    private fun buildLoadControl(profile: String): DefaultLoadControl {
        val (min, max, playback, rebuffer) = when (profile) {
            Prefs.SAVER -> intArrayOf(8_000, 20_000, 1_500, 3_000)
            Prefs.LARGE -> intArrayOf(30_000, 90_000, 3_000, 5_000)
            else -> intArrayOf(15_000, 45_000, 2_000, 4_000)
        }
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(min, max, playback, rebuffer)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
    }

    private fun initPlayer() {
        if (player != null) return
        val ctx = this
        trackSelector = DefaultTrackSelector(ctx).apply {
            parameters = parameters.buildUpon()
                .setPreferredTextLanguage("es")
                .setSelectUndeterminedTextLanguage(false)
                .build()
        }
        httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent(prefs.userAgent)
        mediaSourceFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, httpFactory))
        val renderers = DefaultRenderersFactory(ctx).setEnableDecoderFallback(true)
        val exo = ExoPlayer.Builder(ctx, renderers)
            .setTrackSelector(trackSelector)
            .setLoadControl(buildLoadControl(prefs.bufferProfile))
            .setMediaSourceFactory(mediaSourceFactory)
            .setHandleAudioBecomingNoisy(true)
            .build()
        exo.setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true
        )
        exo.addListener(playerListener)
        player = exo
        playerView.player = exo
        playerView.setKeepContentOnPlayerReset(true)
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    loading.show()
                    if (errorContainer.visibility == View.VISIBLE && retryBtn.visibility != View.VISIBLE) {
                        // automatic reconnect banner stays visible
                    }
                }
                Player.STATE_READY -> {
                    loading.hide()
                    errorContainer.hide()
                    errorListBtn.text = "Canales"
                    playerRoot.contentDescription = "Reproduciendo: ${current?.name.orEmpty()}"
                    val d = player?.duration ?: C.TIME_UNSET
                    if (d != C.TIME_UNSET && d > 0) durationMs = d
                    else if (isVod) durationMs = current?.durationSec?.times(1000L) ?: 0L
                    if (isVod) {
                        updateSeekUi(player?.currentPosition ?: 0L, durationMs, player?.bufferedPosition ?: 0L)
                        startProgressJob()
                    } else {
                        updateProgramInfo()
                    }
                }
                Player.STATE_ENDED -> {
                    loading.hide()
                    playerRoot.contentDescription = "Finalizado: ${current?.name.orEmpty()}"
                    if (isVod) onVodEnded()
                }
                Player.STATE_IDLE -> loading.hide()
            }
        }

        override fun onRenderedFirstFrame() {
            loading.hide()
        }

        override fun onIsPlayingChanged(playing: Boolean) {
            updatePlayButton()
            if (playing) {
                if (controlsVisible) scheduleAutoHide()
            } else {
                autoHideJob?.cancel()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            handlePlaybackError(error)
        }

        override fun onTracksChanged(tracks: Tracks) = Unit
    }

    private fun tune(media: MediaItem, initial: Boolean = false) {
        val prov = provider ?: return
        retryJob?.cancel()
        autoHideJob?.cancel()
        epgJob?.cancel()
        tuneJob?.cancel()
        // Save progress of the previous VOD item (normally none: VOD queues have one item)
        if (isVod && current != null && current?.id != media.id) persistVodProgress()

        current = media
        playerRoot.contentDescription = "Cargando: ${media.name}"
        nowNext = null
        attempt = 0
        durationMs = media.durationSec * 1000L
        lastKnownVodPosMs = 0L
        progressTick = 0
        errorContainer.hide()
        errorListBtn.text = "Canales"
        isVod = media.kind != MediaKind.LIVE
        sources = if (isVod) listOfNotNull(UrlUtils.buildVodSource(prov, media)) else UrlUtils.buildLiveSources(prov, media)
        if (sources.isEmpty()) {
            showFatalPlayback("No se pudo construir la URL de reproducción. Revisa la configuración de la lista.")
            return
        }
        if (!isVod) {
            queueIndex = queue.indexOfFirst { it.id == media.id }.let { if (it >= 0) it else queueIndex }
            prefs.setLastChannel(prov.id, media.id)
            AppGraph.appScope.launch { runCatching { repo.recordLiveWatch(media.id, prov.id) } }
        }
        updateHeaderForMedia(media)
        updateFavoriteButton(media.favorite)
        updateModeUi(media)
        loadEpg(media)
        updatePanelCurrent()

        if (isVod) {
            tuneJob = lifecycleScope.launch {
                val hist = withContext(Dispatchers.IO) { repo.getHistory(media.id) }
                if (current?.id != media.id) return@launch
                val startPos = computeResumePosition(hist?.positionMs ?: 0L, hist?.durationMs ?: 0L, media)
                if (current?.id == media.id) {
                    lastKnownVodPosMs = startPos
                    startPlayback(media, startPos, 0)
                    showControls(autoFocus = isTelevision())
                }
            }
        } else {
            startPlayback(media, 0L, 0)
            showControls(autoFocus = isTelevision())
        }
    }

    private fun computeResumePosition(positionMs: Long, historyDurationMs: Long, media: MediaItem): Long {
        var pos = positionMs
        if (pos < 10_000L) return 0L
        var dur = historyDurationMs.takeIf { it > 0 } ?: (media.durationSec * 1000L)
        if (dur > 0 && pos >= dur - 15_000L) return 0L
        if (dur > 0) pos = pos.coerceAtMost(dur - 5_000L)
        if (pos < 5_000L) return 0L
        return pos
    }

    private fun startPlayback(media: MediaItem, startPositionMs: Long, attemptNumber: Int) {
        val exo = player ?: return
        val prov = provider ?: return
        val source = sources.getOrNull(attemptNumber % sources.size) ?: run {
            showFatalPlayback("No hay una fuente de reproducción disponible.")
            return
        }
        val ua = source.userAgent.ifBlank { prov.userAgent }.ifBlank { prefs.userAgent }.ifBlank { Prefs.DEFAULT_UA }
        httpFactory.setUserAgent(ua)
        val headers = HashMap<String, String>(2)
        if (source.referrer.isNotBlank()) headers["Referer"] = source.referrer
        httpFactory.setDefaultRequestProperties(headers)
        val exoItem = ExoMediaItem.Builder()
            .setUri(source.url)
            .setMediaId(media.id.toString())
            .build()
        val mediaSource = mediaSourceFactory.createMediaSource(exoItem)
        loading.show()
        errorContainer.hide()
        errorListBtn.text = "Canales"
        try {
            exo.setMediaSource(mediaSource, startPositionMs.coerceAtLeast(0L))
            exo.prepare()
            exo.playWhenReady = true
        } catch (t: Throwable) {
            showFatalPlayback("No se pudo iniciar la reproducción: ${t.message ?: "error desconocido"}")
        }
    }

    private fun maxAttempts(): Int = if (sources.size > 1) 6 else 4

    private fun handlePlaybackError(error: PlaybackException) {
        loading.hide()
        val media = current ?: return
        attempt++
        val max = maxAttempts()
        if (attempt < max) {
            val maxRetries = max - 1
            errorTitle.text = "Reconectando…"
            errorText.text = "Se perdió la señal. Reintentando (${attempt}/${maxRetries})…"
            retryBtn.visibility = View.GONE
            errorListBtn.visibility = View.GONE
            errorContainer.show()
            val switchNote = if (sources.size > 1) " · probando fuente alternativa" else ""
            errorText.text = "Se perdió la señal. Reintentando (${attempt}/${maxRetries})$switchNote…"
            retryJob?.cancel()
            retryJob = lifecycleScope.launch {
                delay((1_000L * attempt).coerceAtMost(4_000L))
                if (current?.id != media.id) return@launch
                val resumeAt = if (isVod) {
                    maxOf((player?.currentPosition ?: 0L).coerceAtLeast(0L), lastKnownVodPosMs)
                } else 0L
                startPlayback(media, resumeAt, attempt)
            }
        } else {
            showFinalPlaybackError(humanizePlaybackError(error))
        }
    }

    private fun showFinalPlaybackError(message: String) {
        loading.hide()
        errorTitle.text = "No se pudo reproducir"
        errorText.text = message
        playerRoot.contentDescription = "Error de reproducción: $message"
        retryBtn.visibility = View.VISIBLE
        errorListBtn.visibility = View.VISIBLE
        errorListBtn.text = if (isVod) "Volver" else "Canales"
        errorContainer.show()
        if (isTelevision()) retryBtn.post { retryBtn.requestFocus() }
    }

    private fun showFatal(message: String) {
        loading.hide()
        current = null
        playerRoot.contentDescription = "Error: $message"
        errorTitle.text = "No se pudo abrir"
        errorText.text = message
        retryBtn.visibility = View.GONE
        errorListBtn.visibility = View.VISIBLE
        errorListBtn.text = "Volver"
        errorContainer.show()
        if (isTelevision()) errorListBtn.post { errorListBtn.requestFocus() }
    }

    private fun showFatalPlayback(message: String) {
        loading.hide()
        errorTitle.text = "No se pudo reproducir"
        errorText.text = message
        retryBtn.visibility = View.GONE
        errorListBtn.visibility = View.VISIBLE
        errorListBtn.text = if (isVod) "Volver" else "Canales"
        errorContainer.show()
    }

    private fun humanizePlaybackError(error: Throwable): String {
        var cause: Throwable? = error
        var httpCode: Int? = null
        var depth = 0
        while (cause != null && depth < 8) {
            if (cause is HttpDataSource.InvalidResponseCodeException) {
                httpCode = cause.responseCode
                break
            }
            cause = cause.cause
            depth++
        }
        httpCode?.let { code ->
            return when (code) {
                401, 403 -> "El proveedor rechazó la conexión (HTTP $code). Puede que la cuenta haya caducado o no queden conexiones disponibles."
                404 -> "El canal no está disponible ahora mismo (HTTP 404). Prueba con otro canal."
                429 -> "Demasiadas conexiones (HTTP 429). Espera unos segundos e inténtalo de nuevo."
                in 500..599 -> "El servidor del proveedor tiene un problema (HTTP $code). Inténtalo más tarde."
                else -> "El servidor respondió con un error (HTTP $code)."
            }
        }
        // Look for network exceptions in the cause chain
        cause = error
        depth = 0
        while (cause != null && depth < 8) {
            when (cause) {
                is UnknownHostException -> return "No se encontró el servidor del canal. Comprueba tu conexión a internet."
                is SocketTimeoutException -> return "El canal tardó demasiado en responder. Comprueba tu conexión."
                is ConnectException -> return "No se pudo conectar con el servidor del canal."
                is SSLException -> return "Error de seguridad (SSL) con el servidor del canal."
            }
            cause = cause.cause
            depth++
        }
        val name = (error as? PlaybackException)?.errorCodeName.orEmpty()
        if (name.contains("DECOD", ignoreCase = true)) return "El dispositivo no puede decodificar el formato de este canal (códec no compatible)."
        if (name.contains("PARSING", ignoreCase = true) || name.contains("UNSUPPORTED", ignoreCase = true)) {
            return "El formato del canal no es compatible o la lista ha caducado."
        }
        if (name.contains("TIMEOUT", ignoreCase = true)) return "Tiempo de espera agotado. Comprueba tu conexión."
        return "No se pudo reproducir el contenido. Comprueba tu conexión y que la lista siga activa."
    }

    private fun retryNow() {
        retryJob?.cancel()
        errorContainer.hide()
        errorListBtn.text = "Canales"
        errorListBtn.visibility = View.VISIBLE
        val media = current
        if (!dataLoaded || media == null) {
            if (!dataLoaded) {
                loading.show()
                lifecycleScope.launch { loadDataAndStart() }
            } else finish()
            return
        }
        attempt = 0
        val pos = if (isVod) maxOf((player?.currentPosition ?: 0L).coerceAtLeast(0L), lastKnownVodPosMs) else 0L
        startPlayback(media, pos, 0)
    }

    // ------------------------------------------------------------ header / EPG

    private fun updateHeaderForMedia(media: MediaItem) {
        playerLogo.setSource(media.logo, media.name)
        channelName.text = media.name
        if (isVod) {
            liveBadge.hide()
            channelNumber.hide()
            val metaLine = media.metaLine()
            if (media.kind == MediaKind.EPISODE) {
                programTitle.text = "T${media.season}E${media.episode}${if (metaLine.isNotBlank()) " · $metaLine" else ""}"
                programTitle.show()
            } else if (metaLine.isNotBlank()) {
                programTitle.text = metaLine
                programTitle.show()
            } else {
                programTitle.hide()
            }
            programProgress.hide()
            programTime.hide()
            programNext.hide()
        } else {
            liveBadge.show()
            channelNumber.showIf(prefs.showChannelNumbers && media.channelNumber > 0)
            channelNumber.text = if (media.channelNumber > 0) "Canal ${media.channelNumber}" else ""
            programTitle.hide()
            programProgress.hide()
            programTime.hide()
            programNext.hide()
        }
    }

    private fun updateProgramInfo() {
        if (isVod) return
        val nn = nowNext
        val now = nn?.now
        val next = nn?.next
        if (now != null) {
            programTitle.text = now.title
            programTitle.show()
            programProgress.progress = (now.progress(System.currentTimeMillis()) * 1000f).toInt().coerceIn(0, 1000)
            programProgress.show()
            programTime.text = "${Fmt.timeRange(now.start, now.end)} · quedan ${Fmt.remaining(now.end, System.currentTimeMillis())}"
            programTime.show()
        } else {
            programTitle.hide()
            programProgress.hide()
            programTime.hide()
        }
        if (next != null) {
            programNext.text = "Después: ${next.title} · ${Fmt.clock(next.start)}"
            programNext.show()
        } else {
            programNext.hide()
        }
    }

    private fun loadEpg(media: MediaItem) {
        epgJob?.cancel()
        val prov = provider ?: return
        if (isVod || media.epgId.isBlank()) {
            nowNext = null
            updateProgramInfo()
            return
        }
        val pid = prov.id
        epgJob = lifecycleScope.launch {
            while (isActive) {
                val nn = withContext(Dispatchers.IO) { repo.getNowNext(pid, media.epgId, System.currentTimeMillis()) }
                if (current?.id != media.id) break
                nowNext = nn
                updateProgramInfo()
                delay(30_000L)
            }
        }
    }

    // ------------------------------------------------------------ controls

    private fun setupListeners() {
        playerView.setOnClickListener {
            if (panelOpen) return@setOnClickListener
            if (controlsVisible) hideControls() else showControls(autoFocus = false)
        }
        findViewById<View>(R.id.playerCloseBtn).setOnClickListener { finish() }
        btnChannels.setOnClickListener { openPanel() }
        btnFavorite.setOnClickListener { toggleFavorite() }
        btnPlayPause.setOnClickListener { togglePlayPause() }
        btnRewind.setOnClickListener { seekBy(-10_000L) }
        btnForward.setOnClickListener { seekBy(10_000L) }
        btnAspect.setOnClickListener { cycleAspect() }
        btnAudio.setOnClickListener { showTrackDialog(audio = true) }
        btnSubs.setOnClickListener { showTrackDialog(audio = false) }
        btnPip.setOnClickListener { enterPip() }
        retryBtn.setOnClickListener { retryNow() }
        errorListBtn.setOnClickListener {
            if (!dataLoaded || isVod) finish() else openPanel()
        }
        findViewById<View>(R.id.panelCloseBtn).setOnClickListener { closePanel() }
        panelScrim.setOnClickListener { closePanel() }
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && durationMs > 0) {
                    pendingSeekMs = ((progress / 1000f) * durationMs).toLong()
                    seekingByUser = true
                    seekCurrent.text = Fmt.formatPosition(pendingSeekMs)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                autoHideJob?.cancel()
                seekingByUser = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                seekingByUser = false
                if (durationMs > 0) {
                    lastKnownVodPosMs = pendingSeekMs
                    player?.seekTo(pendingSeekMs)
                }
                scheduleAutoHide()
            }
        })
        panelSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                if (::panelAdapter.isInitialized && panelOpen) filterPanel(s?.toString().orEmpty())
            }
        })
    }

    private fun updateModeUi(media: MediaItem) {
        btnChannels.showIf(!isVod)
        btnFavorite.showIf(!isVod)
        btnRewind.showIf(isVod)
        btnForward.showIf(isVod)
        seekContainer.showIf(isVod)
        btnPip.showIf(pipAvailable && (isVod || queue.size >= 1))
        if (isVod) {
            seekCurrent.text = "00:00"
            seekDuration.text = if (durationMs > 0) Fmt.formatPosition(durationMs) else "--:--"
            seekBar.progress = 0
            seekBar.secondaryProgress = 0
        }
    }

    private fun updatePlayButton() {
        val exo = player ?: return
        val playing = exo.isPlaying
        when {
            exo.playbackState == Player.STATE_ENDED -> {
                btnPlayPause.text = "Repetir"
                btnPlayPause.setCompoundDrawablesWithIntrinsicBounds(0, R.drawable.ic_replay, 0, 0)
            }
            playing -> {
                btnPlayPause.text = "Pausa"
                btnPlayPause.setCompoundDrawablesWithIntrinsicBounds(0, R.drawable.ic_pause, 0, 0)
            }
            else -> {
                btnPlayPause.text = "Reproducir"
                btnPlayPause.setCompoundDrawablesWithIntrinsicBounds(0, R.drawable.ic_play, 0, 0)
            }
        }
    }

    private fun updateFavoriteButton(favorite: Boolean) {
        btnFavorite.setCompoundDrawablesWithIntrinsicBounds(
            0, if (favorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border, 0, 0
        )
        btnFavorite.text = if (favorite) "Guardado" else "Favorito"
    }

    private fun toggleFavorite() {
        val media = current ?: return
        if (isVod) return
        lifecycleScope.launch {
            val fav = withContext(Dispatchers.IO) { repo.toggleFavorite(media.id) }
            val cur = current
            if (cur?.id == media.id) {
                current = cur.copy(favorite = fav)
                updateFavoriteButton(fav)
            }
            if (isAddedContext()) toast(if (fav) "Añadido a favoritos" else "Quitado de favoritos")
        }
    }

    private fun togglePlayPause() {
        val exo = player ?: return
        if (exo.isPlaying) {
            exo.pause()
            updatePlayButton()
        } else {
            if (exo.playbackState == Player.STATE_ENDED) {
                exo.seekTo(0L)
                if (isVod) persistVodProgress()
            } else if (exo.playbackState == Player.STATE_IDLE) {
                return
            }
            exo.play()
            updatePlayButton()
            scheduleAutoHide()
        }
    }

    private fun seekBy(deltaMs: Long) {
        if (!isVod) return
        val exo = player ?: return
        val dur = durationMs.takeIf { it > 0 } ?: exo.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        val target = (exo.currentPosition + deltaMs).coerceIn(0L, dur)
        exo.seekTo(target)
        lastKnownVodPosMs = target
        updateSeekUi(target, dur, exo.bufferedPosition)
        if (!controlsVisible) showControls(autoFocus = false) else scheduleAutoHide()
    }

    private fun applyAspect(showToast: Boolean) {
        val mode = prefs.aspectMode
        playerView.resizeMode = when (mode) {
            1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        val label = when (mode) {
            1 -> "Rellenar"
            2 -> "Estirar"
            else -> "Ajuste"
        }
        btnAspect.text = label
        if (showToast) toast("Relación de aspecto: ${label.lowercase(Locale.forLanguageTag("es"))}")
    }

    private fun cycleAspect() {
        prefs.aspectMode = (prefs.aspectMode + 1) % 3
        applyAspect(showToast = true)
        scheduleAutoHide()
    }

    private fun showControls(autoFocus: Boolean) {
        if (panelOpen || current == null) return
        controlsVisible = true
        topOverlay.visibility = View.VISIBLE
        bottomOverlay.visibility = View.VISIBLE
        updateProgramInfo()
        updatePlayButton()
        if (autoFocus) {
            val target = if (isVod) btnPlayPause else btnChannels
            target.post { if (controlsVisible && !panelOpen) target.requestFocus() }
        }
        scheduleAutoHide()
    }

    private fun hideControls() {
        if (panelOpen) return
        controlsVisible = false
        autoHideJob?.cancel()
        topOverlay.visibility = View.GONE
        bottomOverlay.visibility = View.GONE
        playerView.requestFocus()
    }

    private fun scheduleAutoHide() {
        autoHideJob?.cancel()
        if (!controlsVisible || panelOpen) return
        autoHideJob = lifecycleScope.launch {
            delay(5_000L)
            if (controlsVisible && !panelOpen && player?.isPlaying == true) hideControls()
        }
    }

    // ------------------------------------------------------------ VOD seek / progress

    private fun updateSeekUi(positionMs: Long, durationMs: Long, bufferedMs: Long) {
        if (!isVod || durationMs <= 0) return
        val pos = positionMs.coerceIn(0L, durationMs)
        if (!seekingByUser) {
            seekBar.progress = ((pos.toFloat() / durationMs) * 1000f).toInt().coerceIn(0, 1000)
            seekCurrent.text = Fmt.formatPosition(pos)
        }
        seekDuration.text = Fmt.formatPosition(durationMs)
        seekBar.secondaryProgress = ((bufferedMs.coerceIn(0L, durationMs).toFloat() / durationMs) * 1000f).toInt().coerceIn(0, 1000)
    }

    private fun startProgressJob() {
        if (!isVod || progressJob?.isActive == true) return
        progressJob = lifecycleScope.launch {
            while (isActive) {
                delay(1_000L)
                if (!isVod) continue
                val exo = player ?: continue
                val pos = exo.currentPosition
                val dur = durationMs.takeIf { it > 0 } ?: exo.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
                if (dur > 0) durationMs = dur
                if (exo.playbackState == Player.STATE_READY && pos >= 0) lastKnownVodPosMs = pos
                if (exo.playbackState == Player.STATE_READY || exo.playbackState == Player.STATE_BUFFERING) {
                    updateSeekUi(pos, durationMs, exo.bufferedPosition)
                    progressTick++
                    if (progressTick % 5 == 0 && exo.playbackState == Player.STATE_READY) persistVodProgress()
                }
            }
        }
    }

    private fun persistVodProgress() {
        if (!isVod) return
        val media = current ?: return
        val prov = provider ?: return
        val exo = player ?: return
        if (exo.playbackState == Player.STATE_IDLE || exo.playbackState == Player.STATE_ENDED) return
        val pos = exo.currentPosition
        if (pos < 0) return
        val dur = durationMs.takeIf { it > 0 } ?: exo.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
        AppGraph.appScope.launch { runCatching { repo.saveVodProgress(media.id, prov.id, pos, dur) } }
    }

    private fun onVodEnded() {
        val media = current ?: return
        val prov = provider ?: return
        AppGraph.appScope.launch { runCatching { repo.saveVodProgress(media.id, prov.id, 0L, durationMs) } }
        updatePlayButton()
        showControls(autoFocus = isTelevision())
    }

    // ------------------------------------------------------------ track selection

    private fun showTrackDialog(audio: Boolean) {
        val exo = player ?: return
        val type = if (audio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
        val tracks = exo.currentTracks
        val choices = ArrayList<Pair<Tracks.Group, Int>>()
        val labels = ArrayList<String>()
        var disableIndex = -1
        if (!audio) {
            labels.add("Desactivados")
            disableIndex = 0
        }
        var anySelected = false
        for (group in tracks.groups) {
            if (group.type != type || !group.isSupported) continue
            for (i in 0 until group.length) {
                val fmt = group.getTrackFormat(i)
                val parts = ArrayList<String>(4)
                val lang = fmt.language?.takeIf { it.isNotBlank() && !it.equals("und", true) }
                if (lang != null) parts.add(languageName(lang))
                if (!fmt.label.isNullOrBlank()) parts.add(fmt.label!!)
                if (audio && fmt.channelCount > 0) {
                    parts.add(
                        when (fmt.channelCount) {
                            1 -> "mono"
                            2 -> "estéreo"
                            else -> "${fmt.channelCount} canales"
                        }
                    )
                }
                val base = parts.joinToString(" · ").ifBlank { if (audio) "Pista ${choices.size + 1}" else "Subtítulo ${choices.size + 1}" }
                val selected = group.isTrackSelected(i)
                if (selected) anySelected = true
                labels.add((if (selected) "●  " else "     ") + base)
                choices.add(group to i)
            }
        }
        if (choices.isEmpty()) {
            toast(if (audio) "No hay pistas de audio disponibles" else "No hay subtítulos disponibles")
            return
        }
        val title = if (audio) "Pista de audio" else "Subtítulos"
        val negative = if (audio) "Cerrar" else null
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), -1) { dialog, which ->
                val builder = exo.trackSelectionParameters.buildUpon()
                if (!audio && which == disableIndex) {
                    builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).clearOverridesOfType(C.TRACK_TYPE_TEXT)
                } else {
                    val choiceIndex = if (audio) which else which - 1
                    val (group, trackIdx) = choices[choiceIndex]
                    builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIdx))
                    if (!audio) builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                }
                exo.trackSelectionParameters = builder.build()
                dialog.dismiss()
                scheduleAutoHide()
            }
            .setNegativeButton(negative, null)
            .show()
    }

    private fun languageName(code: String): String {
        val tag = code.replace('_', '-')
        return runCatching {
            val loc = Locale.forLanguageTag(tag)
            val name = loc.getDisplayLanguage(Locale.forLanguageTag("es"))
            if (name.isNotBlank() && !name.equals(tag, true)) name.replaceFirstChar { it.uppercase(Locale.forLanguageTag("es")) } else code.uppercase(Locale.ROOT)
        }.getOrDefault(code.uppercase(Locale.ROOT))
    }

    // ------------------------------------------------------------ channel panel

    private fun updatePanelCurrent() {
        if (::panelAdapter.isInitialized) panelAdapter.setCurrent(current?.id ?: -1L)
    }

    private fun filterPanel(query: String) {
        val q = query.trim().lowercase(Locale.ROOT)
        panelItems = if (q.isEmpty()) queue else queue.filter { it.name.lowercase(Locale.ROOT).contains(q) }
        panelAdapter.submit(panelItems, current?.id ?: -1L)
        panelCount.text = if (q.isEmpty()) "${Fmt.formatCount(queue.size)} canales" else "${Fmt.formatCount(panelItems.size)} de ${Fmt.formatCount(queue.size)} canales"
    }

    private fun openPanel() {
        if (isVod) return
        if (queue.isEmpty()) {
            toast("No hay canales disponibles")
            return
        }
        panelOpen = true
        controlsVisible = false
        autoHideJob?.cancel()
        topOverlay.visibility = View.GONE
        bottomOverlay.visibility = View.GONE
        panelSearch.setText("")
        filterPanel("")
        panelScrim.show()
        channelPanel.show()
        channelPanel.translationX = 24f.dp
        channelPanel.alpha = 0f
        channelPanel.animate().translationX(0f).alpha(1f).setDuration(160L).start()
        panelList.post {
            val idx = panelItems.indexOfFirst { it.id == current?.id }.let { if (it >= 0) it else 0 }
            if (panelItems.isNotEmpty()) {
                panelLayoutManager.scrollToPositionWithOffset((idx - 2).coerceAtLeast(0), 0)
                panelList.post {
                    val vh = panelList.findViewHolderForAdapterPosition(idx)
                    if (vh != null) vh.itemView.requestFocus() else panelList.requestFocus()
                }
            } else {
                panelList.requestFocus()
            }
        }
    }

    private fun closePanel() {
        if (!panelOpen) return
        panelOpen = false
        panelScrim.hide()
        channelPanel.hide()
        channelPanel.animate().cancel()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(panelSearch.windowToken, 0)
        playerView.requestFocus()
        showControls(autoFocus = false)
    }

    // ------------------------------------------------------------ PiP / lifecycle

    private fun enterPip() {
        if (Build.VERSION.SDK_INT < 26 || !pipAvailable) {
            toast("Picture-in-Picture no está disponible en este dispositivo")
            return
        }
        if (current == null) return
        val vs = player?.videoSize
        var ratio = if (vs != null && vs.height > 0 && vs.width > 0) vs.width.toFloat() / vs.height else 16f / 9f
        if (ratio < 0.42f || ratio > 2.39f) ratio = 16f / 9f
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational((ratio * 100f).toInt().coerceAtLeast(1), 100))
            .build()
        try {
            enterPictureInPictureMode(params)
            autoHideJob?.cancel()
        } catch (_: Throwable) {
            toast("No se pudo activar Picture-in-Picture")
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (pipAvailable && prefs.pipEnabled && !isTelevision() && player?.isPlaying == true && current != null && !panelOpen) {
            enterPip()
        }
    }

    private fun isInPipNow(): Boolean = Build.VERSION.SDK_INT >= 24 && isInPictureInPictureMode

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            controlsVisible = false
            panelOpen = false
            autoHideJob?.cancel()
            topOverlay.visibility = View.GONE
            bottomOverlay.visibility = View.GONE
            channelPanel.visibility = View.GONE
            panelScrim.visibility = View.GONE
            loading.visibility = View.GONE
        } else {
            showControls(autoFocus = false)
        }
    }

    override fun onStart() {
        super.onStart()
        hideSystemBars(window)
        if (wasPlayingBeforeStop) {
            wasPlayingBeforeStop = false
            val exo = player
            if (exo != null && !exo.isPlaying && exo.playbackState != Player.STATE_IDLE && exo.playbackState != Player.STATE_ENDED && errorContainer.visibility != View.VISIBLE) {
                exo.play()
            }
        }
    }

    override fun onStop() {
        val exo = player
        if (exo != null && !isInPipNow()) {
            wasPlayingBeforeStop = exo.playWhenReady && exo.playbackState != Player.STATE_ENDED && exo.playbackState != Player.STATE_IDLE
            if (wasPlayingBeforeStop) exo.pause()
            persistVodProgress()
        }
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !isInPipNow()) hideSystemBars(window)
    }

    override fun onDestroy() {
        autoHideJob?.cancel()
        retryJob?.cancel()
        epgJob?.cancel()
        progressJob?.cancel()
        tuneJob?.cancel()
        val exo = player
        if (exo != null) {
            exo.removeListener(playerListener)
            exo.release()
        }
        player = null
        playerView.player = null
        super.onDestroy()
    }

    // ------------------------------------------------------------ remote / keys

    private fun zap(delta: Int) {
        if (isVod || queue.size <= 1) return
        val newIndex = (queueIndex + delta + queue.size) % queue.size
        if (newIndex == queueIndex) return
        queueIndex = newIndex
        tune(queue[newIndex])
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (!panelOpen) {
                if (controlsVisible) {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                            hideControls()
                            return true
                        }
                    }
                    scheduleAutoHide()
                } else {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> if (!isVod && queue.size > 1) {
                            zap(-1)
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> if (!isVod && queue.size > 1) {
                            zap(1)
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> if (isVod) {
                            seekBy(-10_000L)
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> if (isVod) {
                            seekBy(10_000L)
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (current != null && errorContainer.visibility != View.VISIBLE) {
                                showControls(autoFocus = true)
                                return true
                            }
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            togglePlayPause()
                            return true
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY -> {
                            if (player?.isPlaying != true) togglePlayPause()
                            return true
                        }
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                            if (player?.isPlaying == true) togglePlayPause()
                            return true
                        }
                        KeyEvent.KEYCODE_MEDIA_NEXT -> if (!isVod && queue.size > 1) {
                            zap(1)
                            return true
                        }
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (!isVod && queue.size > 1) {
                            zap(-1)
                            return true
                        }
                    }
                }
            }
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    togglePlayPause()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> if (!isVod && queue.size > 1) {
                    zap(1)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (!isVod && queue.size > 1) {
                    zap(-1)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        const val EXTRA_PROVIDER_ID = "provider_id"
        const val EXTRA_MEDIA_ID = "media_id"
        const val EXTRA_QUEUE_SCOPE = "queue_scope"
        private const val QUEUE_SOFT_LIMIT = 1500
    }
}
