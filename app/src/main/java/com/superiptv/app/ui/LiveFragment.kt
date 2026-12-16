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
import com.superiptv.app.data.RefreshManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Live TV grid: categories, favorites, recent channels, EPG now/next and refresh states. */
class LiveFragment : Fragment(R.layout.fragment_live) {

    private lateinit var grid: RecyclerView
    private lateinit var categoryList: RecyclerView
    private lateinit var adapter: ChannelAdapter
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var state: StateView

    private var providerId = 0L
    private var selectedCategory = IptvRepository.SCOPE_ALL
    private var loadJob: Job? = null
    private var channels: List<MediaItem> = emptyList()
    private var programs: Map<String, EpgNowNext> = emptyMap()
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
        if (pid != providerId) {
            providerId = pid
            selectedCategory = IptvRepository.SCOPE_ALL
            autoFocused = false
            channels = emptyList()
            programs = emptyMap()
        }
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            state.loading("Cargando canales…")
            val pidNow = providerId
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

            val loadedChannels = withContext(Dispatchers.IO) { AppGraph.repo.getLiveChannels(pidNow, selectedCategory) }
            val loadedPrograms = withContext(Dispatchers.IO) { AppGraph.repo.getNowNextMap(pidNow, System.currentTimeMillis()) }
            if (providerId != pidNow) return@launch
            channels = loadedChannels
            programs = loadedPrograms
            adapter.submit(loadedChannels, loadedPrograms)
            if (loadedChannels.isEmpty()) {
                showEmptyForProvider(provider)
            } else {
                state.hide()
                autoFocusFirst()
            }
        }
    }

    private fun loadChannels(showLoading: Boolean) {
        val pid = providerId
        if (pid == 0L) return
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            if (showLoading) state.loading("Cargando canales…")
            val loadedChannels = withContext(Dispatchers.IO) { AppGraph.repo.getLiveChannels(pid, selectedCategory) }
            val loadedPrograms = withContext(Dispatchers.IO) { AppGraph.repo.getNowNextMap(pid, System.currentTimeMillis()) }
            if (providerId != pid) return@launch
            channels = loadedChannels
            programs = loadedPrograms
            adapter.submit(loadedChannels, loadedPrograms)
            if (loadedChannels.isEmpty()) {
                val provider = withContext(Dispatchers.IO) { AppGraph.repo.getProvider(pid) }
                showEmptyForProvider(provider, categoryScope = true)
            } else {
                state.hide()
                grid.scrollToPosition(0)
            }
        }
    }

    private suspend fun refreshProgramsTick() {
        val pid = providerId
        if (pid == 0L) return
        val map = withContext(Dispatchers.IO) { AppGraph.repo.getNowNextMap(pid, System.currentTimeMillis()) }
        if (providerId == pid) {
            programs = map
            adapter.updatePrograms(map)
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
                adapter.updateFavorite(item.id, newFav)
            }
        }
    }
}
