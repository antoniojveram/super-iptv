package com.superiptv.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.superiptv.app.AppGraph
import com.superiptv.app.R
import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.EpgNowNext
import com.superiptv.app.core.Fmt
import com.superiptv.app.core.MediaItem
import com.superiptv.app.core.Provider
import com.superiptv.app.data.IptvRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Live TV grid with progressive page loading: only the first [PAGE_SIZE] channels are loaded on
 * open and more pages are fetched while scrolling. This keeps huge panels (tens of thousands of
 * channels) responsive and memory-bounded on 1 GB devices.
 */
class LiveFragment : Fragment(R.layout.fragment_live) {

    private lateinit var grid: RecyclerView
    private lateinit var categoryList: RecyclerView
    private lateinit var adapter: ChannelAdapter
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var state: StateView

    private var providerId = 0L
    private var selectedCategory = IptvRepository.SCOPE_ALL
    private var loadJob: Job? = null
    private var pageJob: Job? = null
    private var channels: List<MediaItem> = emptyList()
    private var programs: Map<String, EpgNowNext> = emptyMap()
    private var hasMore = false
    private var loadingMore = false
    private var autoFocused = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        grid = view.findViewById(R.id.channelGrid)
        categoryList = view.findViewById(R.id.categoryList)
        state = StateView(view)

        val prefs = AppGraph.prefs
        adapter = ChannelAdapter(
            showNumbers = { prefs.showChannelNumbers },
            onClick = { openChannel(it) },
            onLongClick = { toggleFavorite(it) },
        )
        grid.layoutManager = GridLayoutManager(requireContext(), 2)
        grid.adapter = adapter
        grid.itemAnimator = null
        grid.setItemViewCacheSize(24)
        grid.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateSpanCount() }
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0 || !hasMore || loadingMore) return
                val lm = rv.layoutManager as? GridLayoutManager ?: return
                if (adapter.itemCount > 0 && lm.findLastVisibleItemPosition() >= adapter.itemCount - 16) {
                    loadNextPage()
                }
            }
        })

        categoryAdapter = CategoryAdapter { newId ->
            if (newId != selectedCategory) {
                selectedCategory = newId
                categoryAdapter.select(newId)
                loadChannels(showLoading = true)
            }
        }
        categoryList.layoutManager = LinearLayoutManager(requireContext(), RecyclerView.HORIZONTAL, false)
        categoryList.adapter = categoryAdapter
        categoryList.itemAnimator = null

        observeLibrary { reloadAll() }
        runTicker(30_000L) {
            if (providerId != 0L && channels.isNotEmpty()) refreshProgramsTick()
        }
    }

    private fun updateSpanCount() {
        val lm = grid.layoutManager as? GridLayoutManager ?: return
        val widthDp = grid.width / resources.displayMetrics.density
        val span = (widthDp / 205f).toInt().coerceAtLeast(2)
        if (lm.spanCount != span) lm.spanCount = span
    }

    private fun reloadAll() {
        val pid = AppGraph.activeProviderId.value
        if (pid == 0L) return
        val providerChanged = pid != providerId
        if (providerChanged) {
            providerId = pid
            selectedCategory = IptvRepository.SCOPE_ALL
            autoFocused = false
            channels = emptyList()
            programs = emptyMap()
            hasMore = false
        }
        loadJob?.cancel()
        pageJob?.cancel()
        loadingMore = false
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val pidNow = providerId
            if (providerChanged || channels.isEmpty()) state.loading("Cargando canales…")
            val provider = withContext(Dispatchers.IO) { AppGraph.repo.getProvider(pidNow) } ?: return@launch
            val cats = withContext(Dispatchers.IO) { AppGraph.repo.getCategoriesWithCounts(pidNow, CategoryKind.LIVE) }
            if (selectedCategory > 0 && cats.none { it.id == selectedCategory }) selectedCategory = IptvRepository.SCOPE_ALL
            val counts = withContext(Dispatchers.IO) { AppGraph.repo.getLiveCounts(pidNow) }
            val chips = ArrayList<ChipItem>(cats.size + 3)
            chips.add(ChipItem(IptvRepository.SCOPE_ALL, "Todos · ${Fmt.formatCount(counts.total)}"))
            chips.add(ChipItem(IptvRepository.SCOPE_FAVORITES, "★ Favoritos · ${Fmt.formatCount(counts.favorites)}"))
            chips.add(ChipItem(IptvRepository.SCOPE_RECENT, "Recientes · ${Fmt.formatCount(counts.recent)}"))
            for (c in cats) chips.add(ChipItem(c.id, "${c.name} · ${Fmt.formatCount(c.count)}"))
            if (providerId != pidNow) return@launch
            categoryAdapter.submit(chips, selectedCategory)

            val firstPage = withContext(Dispatchers.IO) {
                AppGraph.repo.getLiveChannels(pidNow, selectedCategory, limit = PAGE_SIZE, offset = 0)
            }
            val pagePrograms = withContext(Dispatchers.IO) {
                AppGraph.repo.getNowNextForEpgIds(pidNow, epgIdsOf(firstPage), System.currentTimeMillis())
            }
            if (providerId != pidNow) return@launch
            channels = firstPage
            programs = pagePrograms
            hasMore = firstPage.size == PAGE_SIZE
            adapter.submit(firstPage, pagePrograms)
            if (firstPage.isEmpty()) {
                showEmptyForProvider(provider)
            } else {
                state.hide()
                grid.scrollToPosition(0)
                autoFocusFirst()
            }
        }
    }

    private fun loadChannels(showLoading: Boolean) {
        val pid = providerId
        if (pid == 0L) return
        loadJob?.cancel()
        pageJob?.cancel()
        loadingMore = false
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            if (showLoading) state.loading("Cargando canales…")
            val firstPage = withContext(Dispatchers.IO) {
                AppGraph.repo.getLiveChannels(pid, selectedCategory, limit = PAGE_SIZE, offset = 0)
            }
            val pagePrograms = withContext(Dispatchers.IO) {
                AppGraph.repo.getNowNextForEpgIds(pid, epgIdsOf(firstPage), System.currentTimeMillis())
            }
            if (providerId != pid) return@launch
            channels = firstPage
            programs = pagePrograms
            hasMore = firstPage.size == PAGE_SIZE
            adapter.submit(firstPage, pagePrograms)
            if (firstPage.isEmpty()) {
                val provider = withContext(Dispatchers.IO) { AppGraph.repo.getProvider(pid) }
                if (providerId == pid) showEmptyForProvider(provider, categoryScope = true)
            } else {
                state.hide()
                grid.scrollToPosition(0)
            }
        }
    }

    private fun loadNextPage() {
        if (loadingMore || !hasMore) return
        val pid = providerId
        val scope = selectedCategory
        if (pid == 0L) return
        loadingMore = true
        val offset = channels.size
        pageJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val page = withContext(Dispatchers.IO) {
                    AppGraph.repo.getLiveChannels(pid, scope, limit = PAGE_SIZE, offset = offset)
                }
                if (providerId != pid || selectedCategory != scope) return@launch
                if (page.isEmpty()) {
                    hasMore = false
                    return@launch
                }
                val newPrograms = withContext(Dispatchers.IO) {
                    AppGraph.repo.getNowNextForEpgIds(pid, epgIdsOf(page), System.currentTimeMillis())
                }
                if (providerId != pid || selectedCategory != scope) return@launch
                channels = channels + page
                programs = programs + newPrograms
                adapter.append(page, programs)
                hasMore = page.size == PAGE_SIZE
            } finally {
                loadingMore = false
            }
        }
    }

    private fun epgIdsOf(items: List<MediaItem>): List<String> =
        items.mapNotNull { it.epgId.takeIf(String::isNotEmpty) }

    private suspend fun refreshProgramsTick() {
        val pid = providerId
        if (pid == 0L) return
        val ids = epgIdsOf(channels)
        if (ids.isEmpty()) return
        val map = withContext(Dispatchers.IO) {
            AppGraph.repo.getNowNextForEpgIds(pid, ids, System.currentTimeMillis())
        }
        if (providerId == pid) {
            programs = programs + map
            adapter.updatePrograms(programs)
        }
    }

    private fun showEmptyForProvider(provider: Provider?, categoryScope: Boolean = false) {
        val pid = providerId
        val refresh = AppGraph.refreshManager.states.value[pid]
        when {
            categoryScope && selectedCategory == IptvRepository.SCOPE_FAVORITES -> state.message(
                R.drawable.ic_favorite_border, "Aún no tienes favoritos",
                "Mantén pulsado OK sobre un canal o pulsa ☆ en el reproductor para añadirlo aquí."
            )
            categoryScope && selectedCategory == IptvRepository.SCOPE_RECENT -> state.message(
                R.drawable.ic_history, "Todavía no has visto canales",
                "Los canales que reproduzcas aparecerán aquí para volver a ellos al instante."
            )
            refresh?.active == true -> state.loading(refresh.stage.ifBlank { "Actualizando lista…" })
            refresh?.error?.isNotBlank() == true -> state.message(
                R.drawable.ic_tv_off, "No se pudo cargar la lista", refresh.error,
                "Reintentar", { AppGraph.refreshManager.refresh(pid, AppGraph.prefs.autoEpg) }
            )
            categoryScope -> state.message(
                R.drawable.ic_tv, "Sin canales en esta categoría", "Prueba con otra categoría o con «Todos»."
            )
            provider != null && provider.liveCount == 0 -> state.message(
                R.drawable.ic_tv, "Esta lista no tiene canales",
                "Puede que solo incluya películas y series, o que la lista esté vacía.",
                "Actualizar lista", { AppGraph.refreshManager.refresh(pid, AppGraph.prefs.autoEpg) }
            )
            else -> state.message(
                R.drawable.ic_tv, "Sin canales",
                "Actualiza la lista para volver a cargarla.",
                "Actualizar lista", { AppGraph.refreshManager.refresh(pid, AppGraph.prefs.autoEpg) }
            )
        }
    }

    private fun autoFocusFirst() {
        if (autoFocused || !requireContext().isTelevision()) return
        autoFocused = true
        grid.post {
            if (!isAdded) return@post
            if (grid.findViewHolderForAdapterPosition(0) == null) grid.scrollToPosition(0)
            grid.post {
                grid.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
            }
        }
    }

    private fun openChannel(item: MediaItem) {
        val intent = Intent(requireContext(), PlayerActivity::class.java)
            .putExtra(PlayerActivity.EXTRA_PROVIDER_ID, item.providerId)
            .putExtra(PlayerActivity.EXTRA_MEDIA_ID, item.id)
            .putExtra(PlayerActivity.EXTRA_QUEUE_SCOPE, selectedCategory)
        startActivity(intent)
    }

    private fun toggleFavorite(item: MediaItem) {
        viewLifecycleOwner.lifecycleScope.launch {
            val newFav = withContext(Dispatchers.IO) { AppGraph.repo.toggleFavorite(item.id) }
            if (!isAdded) return@launch
            requireContext().toast(if (newFav) "Añadido a favoritos" else "Quitado de favoritos")
            if (selectedCategory == IptvRepository.SCOPE_FAVORITES) {
                reloadAll()
            } else {
                channels = channels.map { if (it.id == item.id) it.copy(favorite = newFav) else it }
                adapter.updateFavorite(item.id, newFav)
            }
        }
    }

    companion object {
        private const val PAGE_SIZE = 120
    }
}
