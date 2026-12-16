package com.superiptv.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.superiptv.app.AppGraph
import com.superiptv.app.R
import com.superiptv.app.core.Fmt
import com.superiptv.app.core.MediaItem
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.data.RefreshManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Movie / series detail sheet: metadata, resume button, lazy-loaded seasons & episodes. */
class MediaDetailActivity : FragmentActivity() {

    private lateinit var scroll: ScrollView
    private lateinit var loading: ProgressBar
    private lateinit var errorBox: View
    private lateinit var errorText: TextView
    private lateinit var poster: RemoteImageView
    private lateinit var title: TextView
    private lateinit var topTitle: TextView
    private lateinit var kindBadge: TextView
    private lateinit var meta: TextView
    private lateinit var rating: TextView
    private lateinit var plot: TextView
    private lateinit var playBtn: TextView
    private lateinit var seriesSection: View
    private lateinit var seasonTabs: LinearLayout
    private lateinit var episodesContainer: LinearLayout
    private lateinit var seriesLoading: View
    private lateinit var seriesError: TextView
    private lateinit var seriesRetryBtn: TextView

    private var mediaId = 0L
    private var media: MediaItem? = null
    private var provider: Provider? = null
    private var episodes: List<MediaItem> = emptyList()
    private var selectedSeason = -1
    private var seriesJob: Job? = null
    private var bound = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_media_detail)
        applySystemBarPadding(findViewById(R.id.detailRoot))

        scroll = findViewById(R.id.detailScroll)
        loading = findViewById(R.id.detailLoading)
        errorBox = findViewById(R.id.detailErrorBox)
        errorText = findViewById(R.id.detailErrorText)
        poster = findViewById(R.id.detailPoster)
        title = findViewById(R.id.detailTitle)
        topTitle = findViewById(R.id.detailTopTitle)
        kindBadge = findViewById(R.id.detailKindBadge)
        meta = findViewById(R.id.detailMeta)
        rating = findViewById(R.id.detailRating)
        plot = findViewById(R.id.detailPlot)
        playBtn = findViewById(R.id.detailPlayBtn)
        seriesSection = findViewById(R.id.seriesSection)
        seasonTabs = findViewById(R.id.seasonTabs)
        episodesContainer = findViewById(R.id.episodesContainer)
        seriesLoading = findViewById(R.id.seriesLoading)
        seriesError = findViewById(R.id.seriesError)
        seriesRetryBtn = findViewById(R.id.seriesRetryBtn)

        if (isTelevisionOrTablet()) {
            val content = scroll.getChildAt(0)
            val pad = 56.dp
            content.setPadding(pad, content.paddingTop, pad, content.paddingBottom)
        }

        mediaId = intent.getLongExtra(EXTRA_MEDIA_ID, 0L)
        findViewById<View>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<View>(R.id.detailErrorBackBtn).setOnClickListener { finish() }
        playBtn.setOnClickListener { media?.let { play(it) } }
        seriesRetryBtn.setOnClickListener { media?.let { loadSeries(it, force = true) } }

        load()
    }

    private fun load() {
        loading.show()
        scroll.hide()
        errorBox.hide()
        lifecycleScope.launch {
            val item = withContext(Dispatchers.IO) { AppGraph.repo.getMediaById(mediaId) }
            if (item == null) {
                showError("No se encontró este contenido. Puede que la lista se haya actualizado.")
                return@launch
            }
            val prov = AppGraph.providers.value.firstOrNull { it.id == item.providerId }
                ?: withContext(Dispatchers.IO) { AppGraph.repo.getProvider(item.providerId) }
            if (prov == null) {
                showError("No se encontró la lista a la que pertenece este contenido.")
                return@launch
            }
            media = item
            provider = prov
            loading.hide()
            scroll.show()
            scroll.scrollTo(0, 0)
            bind(item)
            bound = true
            if (item.kind == MediaKind.SERIES) {
                loadSeries(item, force = false)
            } else if (item.kind == MediaKind.MOVIE) {
                maybeEnrichMovie(item, prov)
            }
        }
    }

    private fun showError(message: String) {
        loading.hide()
        scroll.hide()
        errorText.text = message
        errorBox.show()
    }

    private fun bind(item: MediaItem) {
        poster.setSource(item.logo, item.name)
        title.text = item.name
        topTitle.text = item.name
        when (item.kind) {
            MediaKind.MOVIE -> {
                kindBadge.text = "PELÍCULA"
                kindBadge.setTextColor(0xFFFBBF24.toInt())
                kindBadge.setBackgroundResource(R.drawable.bg_badge_gold)
            }
            MediaKind.SERIES -> {
                kindBadge.text = "SERIE"
                kindBadge.setTextColor(0xFF93C5FD.toInt())
                kindBadge.setBackgroundResource(R.drawable.bg_badge_neutral)
            }
            else -> kindBadge.text = "EPISODIO"
        }
        val metaText = item.metaLine().ifEmpty { if (item.kind == MediaKind.MOVIE) "Película" else "Serie" }
        meta.text = metaText
        if (item.rating.isNotBlank()) {
            rating.text = "★ ${item.rating}"
            rating.show()
        } else rating.hide()
        plot.text = item.plot.ifBlank {
            if (item.kind == MediaKind.SERIES) "Sin sinopsis disponible para esta serie." else "Sin sinopsis disponible."
        }
        if (item.kind == MediaKind.MOVIE) {
            playBtn.show()
            seriesSection.hide()
            updatePlayButton()
        } else {
            playBtn.hide()
            seriesSection.show()
        }
    }

    private fun updatePlayButton() {
        val item = media ?: return
        if (item.kind != MediaKind.MOVIE) return
        lifecycleScope.launch {
            val hist = withContext(Dispatchers.IO) { AppGraph.repo.getHistory(item.id) }
            val resumeMs = hist?.positionMs ?: 0L
            val durationMs = hist?.durationMs ?: 0L
            val canResume = resumeMs > 10_000L && (durationMs <= 0L || resumeMs < durationMs - 15_000L)
            if (!isFinishing) {
                playBtn.text = if (canResume) "Continuar desde ${Fmt.formatPosition(resumeMs)}" else "Reproducir"
            }
        }
    }

    private fun maybeEnrichMovie(item: MediaItem, prov: Provider) {
        if (prov.type != ProviderType.XTREAM) return
        if (item.plot.isNotBlank() && item.genre.isNotBlank() && item.durationSec > 0) return
        lifecycleScope.launch {
            val ok = runCatching { AppGraph.refreshManager.fetchVodDetails(prov, item) }.getOrDefault(false)
            if (!ok || isFinishing) return@launch
            val updated = withContext(Dispatchers.IO) { AppGraph.repo.getMediaById(item.id) } ?: return@launch
            if (media?.id == updated.id) {
                media = updated
                bind(updated)
            }
        }
    }

    private fun loadSeries(item: MediaItem, force: Boolean) {
        val prov = provider ?: return
        seriesJob?.cancel()
        if (episodes.isEmpty()) {
            seriesLoading.show()
            seriesError.hide()
            seriesRetryBtn.hide()
        }
        seriesJob = lifecycleScope.launch {
            if (episodes.isEmpty() || force) {
                val local = withContext(Dispatchers.IO) { AppGraph.repo.getSeriesEpisodes(item.providerId, item.remoteId) }
                if (local.isNotEmpty() && episodes.isEmpty()) {
                    episodes = local
                    renderEpisodes(local)
                    seriesLoading.hide()
                }
            }
            if (prov.type != ProviderType.XTREAM) {
                seriesLoading.hide()
                if (episodes.isEmpty()) {
                    seriesError.text = "Esta serie no tiene episodios disponibles en la lista."
                    seriesError.show()
                }
                return@launch
            }
            seriesLoading.show()
            val result = runCatching { AppGraph.refreshManager.fetchSeriesEpisodes(prov, item) }
            val fetched = withContext(Dispatchers.IO) { AppGraph.repo.getSeriesEpisodes(item.providerId, item.remoteId) }
            if (isFinishing) return@launch
            seriesLoading.hide()
            if (fetched.isNotEmpty()) {
                episodes = fetched
                renderEpisodes(fetched)
                val err = result.exceptionOrNull()
                if (err != null && episodes.isNotEmpty()) {
                    seriesError.text = "No se pudieron actualizar los episodios (${RefreshManager.friendlyError(err)}). Mostrando los guardados."
                    seriesError.show()
                    seriesRetryBtn.show()
                } else {
                    seriesError.hide()
                    seriesRetryBtn.hide()
                }
            } else {
                val err = result.exceptionOrNull()
                val reason = if (err != null) RefreshManager.friendlyError(err) else "La serie no tiene episodios."
                seriesError.text = "No se pudieron cargar los episodios: $reason"
                seriesError.show()
                seriesRetryBtn.show()
                if (episodes.isEmpty()) episodesContainer.removeAllViews()
            }
        }
    }

    private fun renderEpisodes(list: List<MediaItem>) {
        val seasons = list.map { it.season }.distinct().sorted()
        if (seasons.isEmpty()) {
            seasonTabs.removeAllViews()
            episodesContainer.removeAllViews()
            return
        }
        if (selectedSeason !in seasons) selectedSeason = seasons.first()
        seasonTabs.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (season in seasons) {
            val chip = inflater.inflate(R.layout.item_chip, seasonTabs, false) as TextView
            val count = list.count { it.season == season }
            chip.text = "Temporada $season · $count"
            chip.isSelected = season == selectedSeason
            chip.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 40.dp).apply {
                rightMargin = 8.dp
            }
            chip.setOnClickListener {
                if (selectedSeason != season) {
                    selectedSeason = season
                    renderEpisodes(list)
                }
            }
            seasonTabs.addView(chip)
        }
        renderSeasonRows(list.filter { it.season == selectedSeason })
    }

    private fun renderSeasonRows(list: List<MediaItem>) {
        episodesContainer.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (ep in list) {
            val row = inflater.inflate(R.layout.item_episode, episodesContainer, false)
            val number = row.findViewById<TextView>(R.id.episodeNumber)
            val epTitle = row.findViewById<TextView>(R.id.episodeTitle)
            val epMeta = row.findViewById<TextView>(R.id.episodeMeta)
            number.text = ep.episode.toString()
            if (ep.episode >= 100) number.textSize = 10f
            epTitle.text = ep.name
            val parts = ArrayList<String>(3)
            parts.add("T${ep.season}E${ep.episode}")
            if (ep.durationSec > 0) parts.add(Fmt.formatDuration(ep.durationSec))
            if (ep.rating.isNotBlank()) parts.add("★ ${ep.rating}")
            epMeta.text = parts.joinToString(" · ")
            row.contentDescription = "Episodio ${ep.episode}: ${ep.name}"
            row.setOnClickListener { play(ep) }
            episodesContainer.addView(row)
        }
    }

    private fun play(item: MediaItem) {
        startActivity(
            Intent(this, PlayerActivity::class.java)
                .putExtra(PlayerActivity.EXTRA_PROVIDER_ID, item.providerId)
                .putExtra(PlayerActivity.EXTRA_MEDIA_ID, item.id)
                .putExtra(PlayerActivity.EXTRA_QUEUE_SCOPE, 0L)
        )
    }

    override fun onResume() {
        super.onResume()
        if (bound && media?.kind == MediaKind.MOVIE) updatePlayButton()
    }

    companion object {
        const val EXTRA_MEDIA_ID = "media_id"
        const val EXTRA_PROVIDER_ID = "provider_id"
    }
}
