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
import com.superiptv.app.core.Fmt
import com.superiptv.app.core.MediaItem
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Movies & series catalog with progressive loading. Only the first [PAGE_SIZE] posters are kept
 * in memory; subsequent pages are queried from SQLite as the user scrolls, so a 160k+ movie
 * catalogue remains browsable on low-RAM devices.
 */
class CatalogFragment : Fragment(R.layout.fragment_catalog) {

    private lateinit var posterGrid: RecyclerView
    private lateinit var categoryList: RecyclerView
    private lateinit var posterAdapter: PosterAdapter
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var state: StateView
    private lateinit var tabMovies: View
    private lateinit var tabSeries: View

    private var providerId = 0L
    private var kind: MediaKind = MediaKind.MOVIE
    private var selectedCategory = -1L
    private var loadJob: Job? = null
    private var pageJob: Job? = null
    private var hasMore = false
    private var loadingMore = false
    private var autoFocused = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        posterGrid = view.findViewById(R.id.posterGrid)
        categoryList = view.findViewById(R.id.categoryList)
        tabMovies = view.findViewById(R.id.tabMovies)
        tabSeries = view.findViewById(R.id.tabSeries)
        state = StateView(view)

        posterAdapter = PosterAdapter { openDetail(it) }
        posterGrid.layoutManager = GridLayoutManager(requireContext(), 2)
        posterGrid.adapter = posterAdapter
        posterGrid.itemAnimator = null
        posterGrid.setItemViewCacheSize(20)
        posterGrid.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateSpanCount() }
        posterGrid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0 || !hasMore || loadingMore) return
                val lm = rv.layoutManager as? GridLayoutManager ?: return
                if (posterAdapter.itemCount > 0 && lm.findLastVisibleItemPosition() >= posterAdapter.itemCount - 12) {
                    loadNextPage()
                }
            }
        })

        categoryAdapter = CategoryAdapter { newId ->
            if (newId != selectedCategory) {
                selectedCategory = newId
                categoryAdapter.select(newId)
                loadItems(showLoading = true)
            }
        }
        categoryList.layoutManager = LinearLayoutManager(requireContext(), RecyclerView.HORIZONTAL, false)
        categoryList.adapter = categoryAdapter
        categoryList.itemAnimator = null

        tabMovies.setOnClickListener { switchKind(MediaKind.MOVIE) }
        tabSeries.setOnClickListener { switchKind(MediaKind.SERIES) }
        updateTabs()
        observeLibrary { reloadAll() }
    }

    private fun updateSpanCount() {
        val lm = posterGrid.layoutManager as? GridLayoutManager ?: return
        val widthDp = posterGrid.width / resources.displayMetrics.density
        val span = (widthDp / 138f).toInt().coerceAtLeast(2)
        if (lm.spanCount != span) lm.spanCount = span
    }

    private fun switchKind(newKind: MediaKind) {
        if (newKind == kind) return
        kind = newKind
        selectedCategory = -1L
        updateTabs()
        reloadAll(resetKind = false)
    }

    private fun updateTabs() {
        tabMovies.isSelected = kind == MediaKind.MOVIE
        tabSeries.isSelected = kind == MediaKind.SERIES
    }

    private fun reloadAll(resetKind: Boolean = true) {
        val pid = AppGraph.activeProviderId.value
        if (pid == 0L) return
        var forceReset = resetKind
        val providerChanged = pid != providerId
        if (providerChanged) {
            providerId = pid
            selectedCategory = -1L
            forceReset = true
            autoFocused = false
        }
        loadJob?.cancel()
        pageJob?.cancel()
        loadingMore = false
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            if (providerChanged || posterAdapter.itemCount == 0) state.loading("Cargando catálogo…")
            val pidNow = providerId
            val provider = withContext(Dispatchers.IO) { AppGraph.repo.getProvider(pidNow) } ?: return@launch
            if (forceReset) {
                kind = when {
                    provider.movieCount > 0 -> MediaKind.MOVIE
                    provider.seriesCount > 0 -> MediaKind.SERIES
                    else -> MediaKind.MOVIE
                }
                updateTabs()
            }
            val catKind = CategoryKind.fromMedia(kind)
            val cats = withContext(Dispatchers.IO) { AppGraph.repo.getCategoriesWithCounts(pidNow, catKind) }
            if (selectedCategory > 0 && cats.none { it.id == selectedCategory }) selectedCategory = -1L
            val totalForKind = if (kind == MediaKind.MOVIE) provider.movieCount else provider.seriesCount
            val chips = ArrayList<ChipItem>(cats.size + 1)
            chips.add(ChipItem(-1L, "Todas · ${Fmt.formatCount(totalForKind)}"))
            for (c in cats) chips.add(ChipItem(c.id, "${c.name} · ${Fmt.formatCount(c.count)}"))
            val firstPage = withContext(Dispatchers.IO) {
                AppGraph.repo.getCatalogItems(
                    pidNow, kind, if (selectedCategory > 0) selectedCategory else null,
                    limit = PAGE_SIZE, offset = 0,
                )
            }
            if (providerId != pidNow) return@launch
            categoryAdapter.submit(chips, selectedCategory)
            posterAdapter.submit(firstPage)
            hasMore = firstPage.size == PAGE_SIZE
            if (firstPage.isEmpty()) {
                showEmpty(provider)
            } else {
                state.hide()
                posterGrid.scrollToPosition(0)
                autoFocusFirst()
            }
        }
    }

    private fun loadItems(showLoading: Boolean) {
        val pid = providerId
        if (pid == 0L) return
        val kindNow = kind
        val catNow = selectedCategory
        loadJob?.cancel()
        pageJob?.cancel()
        loadingMore = false
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            if (showLoading) state.loading("Cargando…")
            val firstPage = withContext(Dispatchers.IO) {
                AppGraph.repo.getCatalogItems(
                    pid, kindNow, if (catNow > 0) catNow else null, limit = PAGE_SIZE, offset = 0,
                )
            }
            if (providerId != pid || kind != kindNow || selectedCategory != catNow) return@launch
            posterAdapter.submit(firstPage)
            hasMore = firstPage.size == PAGE_SIZE
            if (firstPage.isEmpty()) {
                state.message(
                    if (kindNow == MediaKind.MOVIE) R.drawable.ic_movie else R.drawable.ic_series,
                    if (kindNow == MediaKind.MOVIE) "Sin películas en esta categoría" else "Sin series en esta categoría",
                    "Prueba con otra categoría o con «Todas»."
                )
            } else {
                state.hide()
                posterGrid.scrollToPosition(0)
            }
        }
    }

    private fun loadNextPage() {
        if (loadingMore || !hasMore) return
        val pid = providerId
        val kindNow = kind
        val catNow = selectedCategory
        if (pid == 0L) return
        loadingMore = true
        val offset = posterAdapter.itemCount
        pageJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val page = withContext(Dispatchers.IO) {
                    AppGraph.repo.getCatalogItems(
                        pid, kindNow, if (catNow > 0) catNow else null, limit = PAGE_SIZE, offset = offset,
                    )
                }
                if (providerId != pid || kind != kindNow || selectedCategory != catNow) return@launch
                if (page.isEmpty()) {
                    hasMore = false
                    return@launch
                }
                posterAdapter.append(page)
                hasMore = page.size == PAGE_SIZE
            } finally {
                loadingMore = false
            }
        }
    }

    private fun showEmpty(provider: Provider) {
        val hasAnyCatalog = provider.movieCount > 0 || provider.seriesCount > 0
        if (!hasAnyCatalog) {
            val refresh = AppGraph.refreshManager.states.value[providerId]
            if (refresh?.active == true) {
                state.loading(refresh.stage.ifBlank { "Actualizando lista…" })
            } else {
                state.message(
                    R.drawable.ic_movie, "Catálogo no disponible",
                    "Esta lista no incluye películas ni series. Los canales en directo están en la pestaña Televisión."
                )
            }
        } else if (kind == MediaKind.MOVIE) {
            state.message(R.drawable.ic_movie, "No hay películas", "Esta lista no tiene películas en este momento.")
        } else {
            state.message(R.drawable.ic_series, "No hay series", "Esta lista no tiene series en este momento.")
        }
    }

    private fun autoFocusFirst() {
        if (autoFocused || !requireContext().isTelevision()) return
        autoFocused = true
        posterGrid.post {
            if (!isAdded) return@post
            if (posterGrid.findViewHolderForAdapterPosition(0) == null) posterGrid.scrollToPosition(0)
            posterGrid.post { posterGrid.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus() }
        }
    }

    private fun openDetail(item: MediaItem) {
        startActivity(
            Intent(requireContext(), MediaDetailActivity::class.java)
                .putExtra(MediaDetailActivity.EXTRA_MEDIA_ID, item.id)
                .putExtra(MediaDetailActivity.EXTRA_PROVIDER_ID, item.providerId)
        )
    }

    companion object {
        private const val PAGE_SIZE = 100
    }
}
