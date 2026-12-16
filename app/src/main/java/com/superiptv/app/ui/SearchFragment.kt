package com.superiptv.app.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.superiptv.app.AppGraph
import com.superiptv.app.R
import com.superiptv.app.core.Fmt
import com.superiptv.app.core.MediaItem
import com.superiptv.app.core.MediaKind
import com.superiptv.app.data.IptvRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Instant search across live channels, movies and series of the active provider. */
class SearchFragment : Fragment(R.layout.fragment_search) {

    private lateinit var input: EditText
    private lateinit var list: RecyclerView
    private lateinit var summary: TextView
    private lateinit var adapter: SearchAdapter
    private lateinit var state: StateView
    private lateinit var filterAll: TextView
    private lateinit var filterLive: TextView
    private lateinit var filterMovies: TextView
    private lateinit var filterSeries: TextView

    private var filter = "all"
    private var searchJob: Job? = null
    private val ctx get() = requireContext()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        input = view.findViewById(R.id.searchInput)
        list = view.findViewById(R.id.searchList)
        summary = view.findViewById(R.id.searchSummary)
        filterAll = view.findViewById(R.id.searchFilterAll)
        filterLive = view.findViewById(R.id.searchFilterLive)
        filterMovies = view.findViewById(R.id.searchFilterMovies)
        filterSeries = view.findViewById(R.id.searchFilterSeries)
        state = StateView(view)

        adapter = SearchAdapter { openResult(it) }
        list.layoutManager = LinearLayoutManager(ctx)
        list.adapter = adapter
        list.itemAnimator = null

        filterAll.setOnClickListener { setFilter("all") }
        filterLive.setOnClickListener { setFilter("live") }
        filterMovies.setOnClickListener { setFilter("movie") }
        filterSeries.setOnClickListener { setFilter("series") }
        updateFilterChips()

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                scheduleSearch(debounce = true)
            }
        })
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                scheduleSearch(debounce = false)
                true
            } else false
        }

        observeLibrary { scheduleSearch(debounce = false) }
        showHint()
        if (ctx.isTelevision()) {
            input.post { if (isAdded) input.requestFocus() }
        }
    }

    private fun updateFilterChips() {
        filterAll.isSelected = filter == "all"
        filterLive.isSelected = filter == "live"
        filterMovies.isSelected = filter == "movie"
        filterSeries.isSelected = filter == "series"
    }

    private fun setFilter(newFilter: String) {
        if (filter == newFilter) return
        filter = newFilter
        updateFilterChips()
        scheduleSearch(debounce = false)
    }

    private fun kinds(): List<MediaKind> = when (filter) {
        "live" -> listOf(MediaKind.LIVE)
        "movie" -> listOf(MediaKind.MOVIE)
        "series" -> listOf(MediaKind.SERIES)
        else -> listOf(MediaKind.LIVE, MediaKind.MOVIE, MediaKind.SERIES)
    }

    private fun scheduleSearch(debounce: Boolean) {
        searchJob?.cancel()
        if (!isAdded) return
        val query = input.text?.toString()?.trim().orEmpty()
        if (query.isEmpty()) {
            adapter.submit(emptyList())
            summary.text = ""
            showHint()
            return
        }
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            if (debounce) delay(230)
            val pid = AppGraph.activeProviderId.value
            if (pid == 0L) return@launch
            val results = withContext(Dispatchers.IO) { AppGraph.repo.search(pid, query, kinds()) }
            if (!isAdded) return@launch
            val currentQuery = input.text?.toString()?.trim().orEmpty()
            if (currentQuery != query) return@launch
            if (results.isEmpty()) {
                adapter.submit(emptyList())
                summary.text = "0 resultados"
                state.message(
                    R.drawable.ic_search, "Sin resultados",
                    "No se encontró «$query» con este filtro. Prueba con otro término o cambia el filtro."
                )
            } else {
                adapter.submit(results)
                summary.text = "${Fmt.plural(results.size, "resultado", "resultados")} para «$query»"
                state.hide()
            }
        }
    }

    private fun showHint() {
        if (!isAdded) return
        val filterLabel = when (filter) {
            "live" -> "canales de televisión"
            "movie" -> "películas"
            "series" -> "series"
            else -> "canales, películas y series"
        }
        state.message(
            R.drawable.ic_search, "Busca en tu lista",
            "Escribe arriba para encontrar $filterLabel de tu proveedor."
        )
    }

    private fun openResult(item: MediaItem) {
        when (item.kind) {
            MediaKind.LIVE -> startActivity(
                Intent(ctx, PlayerActivity::class.java)
                    .putExtra(PlayerActivity.EXTRA_PROVIDER_ID, item.providerId)
                    .putExtra(PlayerActivity.EXTRA_MEDIA_ID, item.id)
                    .putExtra(PlayerActivity.EXTRA_QUEUE_SCOPE, IptvRepository.SCOPE_ALL)
            )
            else -> startActivity(
                Intent(ctx, MediaDetailActivity::class.java)
                    .putExtra(MediaDetailActivity.EXTRA_MEDIA_ID, item.id)
                    .putExtra(MediaDetailActivity.EXTRA_PROVIDER_ID, item.providerId)
            )
        }
    }
}
