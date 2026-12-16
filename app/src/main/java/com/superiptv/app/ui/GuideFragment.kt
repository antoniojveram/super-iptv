package com.superiptv.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.superiptv.app.AppGraph
import com.superiptv.app.R
import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.EpgProgram
import com.superiptv.app.core.Fmt
import com.superiptv.app.core.MediaItem
import com.superiptv.app.data.IptvRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Full-screen, remote-friendly EPG timeline with category filter and selected programme details. */
class GuideFragment : Fragment(R.layout.fragment_guide) {

    private lateinit var guideView: EpgGuideView
    private lateinit var categoryList: RecyclerView
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var state: StateView
    private lateinit var programTitle: TextView
    private lateinit var programTime: TextView
    private lateinit var programDesc: TextView
    private lateinit var watchBtn: TextView
    private lateinit var guideDate: TextView

    private var providerId = 0L
    private var selectedCategory = IptvRepository.SCOPE_ALL
    private var loadJob: Job? = null
    private var rows: List<EpgGuideView.GuideRow> = emptyList()
    private var windowStart = 0L
    private var windowEnd = 0L
    private var autoFocused = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        guideView = view.findViewById(R.id.guideView)
        categoryList = view.findViewById(R.id.categoryList)
        programTitle = view.findViewById(R.id.guideProgramTitle)
        programTime = view.findViewById(R.id.guideProgramTime)
        programDesc = view.findViewById(R.id.guideProgramDesc)
        watchBtn = view.findViewById(R.id.guideWatchBtn)
        guideDate = view.findViewById(R.id.guideDate)
        state = StateView(view)

        categoryAdapter = CategoryAdapter { newId ->
            if (newId != selectedCategory) {
                selectedCategory = newId
                categoryAdapter.select(newId)
                loadGuide(showLoading = true)
            }
        }
        categoryList.layoutManager = LinearLayoutManager(requireContext(), RecyclerView.HORIZONTAL, false)
        categoryList.adapter = categoryAdapter
        categoryList.itemAnimator = null

        guideView.onProgramSelected = { row, program -> updatePanel(row, program) }
        guideView.onChannelActivated = { row -> openPlayer(row.channel) }

        watchBtn.setOnClickListener {
            val row = guideView.selectedGuideRow()
            if (row != null) openPlayer(row.channel) else requireContext().toast("No hay canales en la guía")
        }
        view.findViewById<View>(R.id.guideZoomIn).setOnClickListener { guideView.zoomIn() }
        view.findViewById<View>(R.id.guideZoomOut).setOnClickListener { guideView.zoomOut() }
        view.findViewById<View>(R.id.guideNow).setOnClickListener { guideView.goToNow() }

        resetPanel()
        observeLibrary { reloadAll() }
        runTicker(30_000L) {
            if (providerId != 0L) guideView.setCurrentTime(System.currentTimeMillis())
        }
    }

    private fun reloadAll() {
        val pid = AppGraph.activeProviderId.value
        if (pid == 0L) return
        if (pid != providerId) {
            providerId = pid
            selectedCategory = IptvRepository.SCOPE_ALL
            autoFocused = false
            rows = emptyList()
        }
        val now = System.currentTimeMillis()
        val step = 30 * 60_000L
        windowStart = ((now - 3 * 3600_000L) / step) * step
        windowEnd = windowStart + 18 * 3600_000L
        guideDate.text = "Guía EPG · 18 h"

        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            state.loading("Cargando guía…")
            val pidNow = providerId
            val provider = withContext(Dispatchers.IO) { AppGraph.repo.getProvider(pidNow) } ?: return@launch
            val cats = withContext(Dispatchers.IO) { AppGraph.repo.getCategoriesWithCounts(pidNow, CategoryKind.LIVE) }
            if (selectedCategory > 0 && cats.none { it.id == selectedCategory }) selectedCategory = IptvRepository.SCOPE_ALL
            val counts = withContext(Dispatchers.IO) { AppGraph.repo.getLiveCounts(pidNow) }
            val chips = ArrayList<ChipItem>(cats.size + 1)
            chips.add(ChipItem(IptvRepository.SCOPE_ALL, "Todos · ${Fmt.formatCount(counts.total)}"))
            for (c in cats) chips.add(ChipItem(c.id, "${c.name} · ${Fmt.formatCount(c.count)}"))
            if (providerId != pidNow) return@launch
            categoryAdapter.submit(chips, selectedCategory)
            loadRows(pidNow, provider, showLoading = false)
        }
    }

    private fun loadGuide(showLoading: Boolean) {
        val pid = providerId
        if (pid == 0L) return
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            if (showLoading) state.loading("Cargando guía…")
            val provider = withContext(Dispatchers.IO) { AppGraph.repo.getProvider(pid) } ?: return@launch
            loadRows(pid, provider, showLoading = false)
        }
    }

    private suspend fun loadRows(pid: Long, provider: com.superiptv.app.core.Provider, showLoading: Boolean) {
        // The guide is a visual timeline: rendering tens of thousands of channels is neither useful
        // nor viable on low-RAM devices, so it loads at most GUIDE_MAX_CHANNELS rows and only the
        // EPG for those channels. Category chips let the user narrow the list.
        val channels = withContext(Dispatchers.IO) {
            AppGraph.repo.getLiveChannels(pid, selectedCategory, limit = GUIDE_MAX_CHANNELS)
        }
        val programsByEpg = withContext(Dispatchers.IO) {
            AppGraph.repo.getProgramsForEpgIds(
                pid,
                channels.mapNotNull { it.epgId.takeIf(String::isNotEmpty) },
                windowStart,
                windowEnd,
            )
        }
        if (providerId != pid) return
        guideDate.text = if (channels.size >= GUIDE_MAX_CHANNELS) {
            "Guía EPG · 18 h · primeros ${channels.size} canales"
        } else {
            "Guía EPG · 18 h"
        }
        rows = channels.map { ch ->
            val list = if (ch.epgId.isNotEmpty()) programsByEpg[ch.epgId.uppercase()] else null
            EpgGuideView.GuideRow(ch, list ?: emptyList())
        }
        if (rows.isEmpty()) {
            showEmpty(provider)
            return
        }
        val hasAnyPrograms = rows.any { it.programs.isNotEmpty() }
        if (!hasAnyPrograms) {
            showNoEpg(provider)
            return
        }
        resetPanel()
        guideView.setData(rows, windowStart, windowEnd, System.currentTimeMillis())
        updatePanel(guideView.selectedGuideRow(), guideView.selectedProgram())
        state.hide()
        if (!autoFocused && requireContext().isTelevision()) {
            autoFocused = true
            guideView.post { if (isAdded) guideView.requestFocus() }
        }
    }

    private fun showEmpty(provider: com.superiptv.app.core.Provider) {
        val pid = providerId
        val refresh = AppGraph.refreshManager.states.value[pid]
        when {
            selectedCategory > 0 -> state.message(R.drawable.ic_guide, "Sin canales en esta categoría", "Prueba con otra categoría o con «Todos».")
            refresh?.active == true -> state.loading(refresh.stage.ifBlank { "Actualizando lista…" })
            refresh?.error?.isNotBlank() == true -> state.message(
                R.drawable.ic_tv_off, "No se pudo cargar la lista", refresh.error,
                "Reintentar", { AppGraph.refreshManager.refresh(pid, AppGraph.prefs.autoEpg) }
            )
            provider.liveCount == 0 -> state.message(
                R.drawable.ic_tv, "Esta lista no tiene canales",
                "Añade canales en directo para poder ver la guía.",
                "Actualizar lista", { AppGraph.refreshManager.refresh(pid, AppGraph.prefs.autoEpg) }
            )
            else -> state.message(
                R.drawable.ic_guide, "Guía no disponible",
                "Actualiza la lista para cargar los canales.",
                "Actualizar lista", { AppGraph.refreshManager.refresh(pid, AppGraph.prefs.autoEpg) }
            )
        }
    }

    private fun showNoEpg(provider: com.superiptv.app.core.Provider) {
        val pid = providerId
        val refresh = AppGraph.refreshManager.states.value[pid]
        if (refresh?.active == true) {
            state.loading(refresh.stage.ifBlank { "Actualizando…" })
            return
        }
        val hasEpgSource = provider.hasEpgUrl
        val sub = if (hasEpgSource) {
            "No se han encontrado programas para estos canales. Comprueba la URL de la guía EPG en Ajustes o vuelve a actualizar la lista."
        } else {
            "Esta lista no incluye guía EPG. Añade una URL XMLTV en Ajustes → editar lista para ver la programación."
        }
        state.message(
            R.drawable.ic_guide, "Sin guía EPG", sub,
            "Actualizar lista", { AppGraph.refreshManager.refresh(pid, AppGraph.prefs.autoEpg) }
        )
    }

    private fun resetPanel() {
        programTitle.text = "Selecciona un programa"
        programTime.text = ""
        programDesc.text = "Muévete con el mando o toca un programa para ver su información."
    }

    private fun updatePanel(row: EpgGuideView.GuideRow?, program: EpgProgram?) {
        if (row == null) {
            resetPanel()
            return
        }
        programTitle.text = program?.title ?: row.channel.name
        programTime.text = if (program != null) {
            "${Fmt.timeRange(program.start, program.end)} · ${row.channel.name}"
        } else {
            row.channel.name
        }
        programDesc.text = when {
            program == null -> "Sin información de guía para este canal."
            program.desc.isNotBlank() -> program.desc
            else -> "Sin descripción disponible."
        }
        val queueScope = selectedCategory
        watchBtn.setOnClickListener { openPlayer(row.channel, queueScope) }
    }

    private fun openPlayer(channel: MediaItem, queueScope: Long = selectedCategory) {
        startActivity(
            Intent(requireContext(), PlayerActivity::class.java)
                .putExtra(PlayerActivity.EXTRA_PROVIDER_ID, channel.providerId)
                .putExtra(PlayerActivity.EXTRA_MEDIA_ID, channel.id)
                .putExtra(PlayerActivity.EXTRA_QUEUE_SCOPE, queueScope)
        )
    }

    companion object {
        private const val GUIDE_MAX_CHANNELS = 300
    }
}
