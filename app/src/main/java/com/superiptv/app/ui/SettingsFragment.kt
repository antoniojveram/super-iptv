package com.superiptv.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.superiptv.app.AppGraph
import com.superiptv.app.BuildConfig
import com.superiptv.app.R
import com.superiptv.app.core.Fmt
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.core.RefreshState
import com.superiptv.app.data.ImageLoader
import com.superiptv.app.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Provider management + playback preferences, all persisted in SharedPreferences/SQLite. */
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private lateinit var providersContainer: LinearLayout
    private lateinit var cacheInfo: TextView
    private val cards = LinkedHashMap<Long, ProviderCard>()
    private var cacheJob: Job? = null

    private class ProviderCard(val root: View) {
        val icon: ImageView = root.findViewById(R.id.providerTypeIcon)
        val name: TextView = root.findViewById(R.id.providerName)
        val badge: TextView = root.findViewById(R.id.providerBadge)
        val details: TextView = root.findViewById(R.id.providerDetails)
        val error: TextView = root.findViewById(R.id.providerError)
        val primary: TextView = root.findViewById(R.id.providerPrimaryBtn)
        val refresh: TextView = root.findViewById(R.id.providerRefreshBtn)
        val edit: ImageButton = root.findViewById(R.id.providerEditBtn)
        val delete: ImageButton = root.findViewById(R.id.providerDeleteBtn)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        providersContainer = view.findViewById(R.id.providersContainer)
        cacheInfo = view.findViewById(R.id.cacheInfo)
        view.findViewById<TextView>(R.id.aboutVersion).text = "Super IPTV ${BuildConfig.VERSION_NAME}"
        val prefs = AppGraph.prefs

        view.findViewById<View>(R.id.addM3uBtn).setOnClickListener { openEditor(ProviderType.M3U_URL, 0L) }
        view.findViewById<View>(R.id.addXtreamBtn).setOnClickListener { openEditor(ProviderType.XTREAM, 0L) }
        view.findViewById<View>(R.id.addFileBtn).setOnClickListener { openEditor(ProviderType.M3U_FILE, 0L) }

        bindBufferChips(view, prefs)
        bindSwitch(view.findViewById(R.id.switchAutoEpg), prefs.autoEpg) { prefs.autoEpg = it }
        bindSwitch(view.findViewById(R.id.switchAutoRefresh), prefs.autoRefreshOnOpen) { prefs.autoRefreshOnOpen = it }
        bindSwitch(view.findViewById(R.id.switchResumeLast), prefs.resumeLastChannel) { prefs.resumeLastChannel = it }
        bindSwitch(view.findViewById(R.id.switchPip), prefs.pipEnabled) { prefs.pipEnabled = it }
        bindSwitch(view.findViewById(R.id.switchShowNumbers), prefs.showChannelNumbers) { prefs.showChannelNumbers = it }

        val uaInput = view.findViewById<EditText>(R.id.userAgentInput)
        uaInput.setText(prefs.userAgent)
        view.findViewById<View>(R.id.saveUserAgentBtn).setOnClickListener {
            prefs.userAgent = uaInput.text?.toString().orEmpty()
            uaInput.setText(prefs.userAgent)
            uaInput.clearFocus()
            requireContext().toast("User-Agent guardado")
        }
        view.findViewById<View>(R.id.clearCacheBtn).setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                ImageLoader.clearCache()
                updateCacheInfo()
                if (isAdded) requireContext().toast("Caché de imágenes borrada")
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    AppGraph.providers.collect { list ->
                        renderProviders(list, AppGraph.refreshManager.states.value)
                    }
                }
                launch {
                    AppGraph.refreshManager.states.collect { states ->
                        updateProviderStates(states)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateCacheInfo()
    }

    private fun bindBufferChips(view: View, prefs: Prefs) {
        val saver = view.findViewById<TextView>(R.id.bufferSaver)
        val balanced = view.findViewById<TextView>(R.id.bufferBalanced)
        val large = view.findViewById<TextView>(R.id.bufferLarge)
        fun refreshChips() {
            saver.isSelected = prefs.bufferProfile == Prefs.SAVER
            balanced.isSelected = prefs.bufferProfile == Prefs.BALANCED
            large.isSelected = prefs.bufferProfile == Prefs.LARGE
        }
        saver.setOnClickListener { prefs.bufferProfile = Prefs.SAVER; refreshChips() }
        balanced.setOnClickListener { prefs.bufferProfile = Prefs.BALANCED; refreshChips() }
        large.setOnClickListener { prefs.bufferProfile = Prefs.LARGE; refreshChips() }
        refreshChips()
    }

    private fun bindSwitch(sw: Switch, initial: Boolean, onChange: (Boolean) -> Unit) {
        sw.setOnCheckedChangeListener(null)
        sw.isChecked = initial
        sw.setOnCheckedChangeListener { _, checked -> onChange(checked) }
    }

    private fun updateCacheInfo() {
        cacheJob?.cancel()
        cacheJob = viewLifecycleOwner.lifecycleScope.launch {
            val disk = withContext(Dispatchers.IO) { ImageLoader.diskCacheBytes() }
            val mem = ImageLoader.memoryCacheBytes()
            if (!isAdded) return@launch
            cacheInfo.text = String.format(
                Locale.forLanguageTag("es"), "Caché de imágenes: %.1f MB en disco · %.1f MB en memoria", disk / 1_048_576f, mem / 1_048_576f
            )
        }
    }

    private fun openEditor(type: ProviderType, providerId: Long) {
        startActivity(
            Intent(requireContext(), ProviderEditActivity::class.java)
                .putExtra(ProviderEditActivity.EXTRA_MODE, type.name)
                .putExtra(ProviderEditActivity.EXTRA_PROVIDER_ID, providerId)
        )
    }

    private fun renderProviders(list: List<Provider>, states: Map<Long, RefreshState>) {
        if (!isAdded) return
        providersContainer.removeAllViews()
        cards.clear()
        if (list.isEmpty()) {
            val empty = TextView(requireContext()).apply {
                text = "Todavía no tienes listas. Añade una URL M3U, una cuenta Xtream Codes o un archivo .m3u."
                setTextColor(0xFFA7B4C6.toInt())
                textSize = 13f
                setPadding(4, 10, 4, 10)
            }
            providersContainer.addView(empty)
            return
        }
        val inflater = LayoutInflater.from(requireContext())
        val activeId = AppGraph.activeProviderId.value
        for (p in list) {
            val cardView = inflater.inflate(R.layout.item_provider, providersContainer, false)
            val card = ProviderCard(cardView)
            cards[p.id] = card
            card.name.text = p.name
            card.icon.setImageResource(
                when (p.type) {
                    ProviderType.XTREAM -> R.drawable.ic_tv
                    ProviderType.M3U_URL -> R.drawable.ic_link
                    ProviderType.M3U_FILE -> R.drawable.ic_file
                }
            )
            card.primary.text = if (p.id == activeId) "Ver canales" else "Usar lista"
            card.primary.setOnClickListener {
                AppGraph.setActiveProvider(p.id)
                (activity as? MainActivity)?.openLiveTab()
            }
            card.refresh.setOnClickListener {
                AppGraph.refreshManager.refresh(p.id, AppGraph.prefs.autoEpg)
            }
            card.edit.setOnClickListener { openEditor(p.type, p.id) }
            card.delete.setOnClickListener { confirmDelete(p) }
            providersContainer.addView(cardView)
        }
        updateProviderStates(states)
    }

    private fun updateProviderStates(states: Map<Long, RefreshState>) {
        val providers = AppGraph.providers.value
        val activeId = AppGraph.activeProviderId.value
        for (p in providers) {
            val card = cards[p.id] ?: continue
            val state = states[p.id]
            card.primary.text = if (p.id == activeId) "Ver canales" else "Usar lista"
            // Badge
            when {
                state?.active == true -> setBadge(card, "ACTUALIZANDO", R.drawable.bg_badge, 0xFF2DD4BF.toInt())
                state?.error?.isNotBlank() == true || p.status == "error" -> setBadge(card, "ERROR", R.drawable.bg_badge_live, 0xFFFCA5A5.toInt())
                p.lastRefresh > 0 -> {
                    val expiringSoon = p.expiresAt in 1..(System.currentTimeMillis() + 7 * 24 * 3600_000L)
                    if (expiringSoon) setBadge(card, "CADUCA PRONTO", R.drawable.bg_badge_gold, 0xFFFBBF24.toInt())
                    else setBadge(card, "ACTIVA", R.drawable.bg_badge, 0xFF2DD4BF.toInt())
                }
                else -> setBadge(card, "SIN DATOS", R.drawable.bg_badge_neutral, 0xFFA7B4C6.toInt())
            }
            // Details
            val typeLabel = when (p.type) {
                ProviderType.XTREAM -> "Xtream Codes"
                ProviderType.M3U_URL -> "Lista M3U (URL)"
                ProviderType.M3U_FILE -> "Archivo M3U"
            }
            val sb = StringBuilder(typeLabel)
            if (p.liveCount > 0) sb.append(" · ${Fmt.formatCount(p.liveCount)} canales")
            if (p.movieCount > 0) sb.append(" · ${Fmt.formatCount(p.movieCount)} películas")
            if (p.seriesCount > 0) sb.append(" · ${Fmt.formatCount(p.seriesCount)} series")
            if (p.type == ProviderType.XTREAM) {
                sb.append("\n")
                sb.append(
                    when {
                        p.expiresAt > 0 -> "Caduca: ${Fmt.dateShort(p.expiresAt)}"
                        p.lastRefresh > 0 -> "Cuenta sin caducidad"
                        else -> "Conectando con el servidor…"
                    }
                )
                if (p.maxConnections > 0) sb.append(" · ${p.maxConnections} ${if (p.maxConnections == 1) "conexión" else "conexiones"}")
            }
            val statusLine = when {
                state?.active == true -> state.stage.ifBlank { "Actualizando…" }
                state?.error?.isNotBlank() == true -> "Error al actualizar"
                p.statusMessage.isNotBlank() -> p.statusMessage
                p.lastRefresh > 0 -> relativeTime(p.lastRefresh)
                p.lastRefresh == 0L && p.createdAt > 0 -> "Pendiente de actualizar"
                else -> ""
            }
            if (statusLine.isNotBlank()) {
                sb.append("\n").append(statusLine)
            }
            card.details.text = sb.toString()
            val errorText = state?.error?.takeIf { it.isNotBlank() }
                ?: p.statusMessage.takeIf { p.status == "error" && it.isNotBlank() }
            if (errorText != null && state?.active != true) {
                card.error.text = errorText
                card.error.show()
            } else {
                card.error.hide()
            }
            card.refresh.isEnabled = state?.active != true
            card.refresh.alpha = if (state?.active == true) 0.55f else 1f
            card.refresh.text = if (state?.active == true) "Actualizando…" else "Actualizar"
        }
    }

    private fun setBadge(card: ProviderCard, text: String, bgRes: Int, color: Int) {
        card.badge.text = text
        card.badge.setBackgroundResource(bgRes)
        card.badge.setTextColor(color)
    }

    private fun relativeTime(ts: Long): String {
        val diff = (System.currentTimeMillis() - ts).coerceAtLeast(0)
        val mins = diff / 60000
        return when {
            mins < 1 -> "Actualizada hace un momento"
            mins < 60 -> "Actualizada hace $mins min"
            mins < 60 * 24 -> "Actualizada hace ${mins / 60} h"
            else -> "Actualizada hace ${mins / (60 * 24)} días"
        }
    }

    private fun confirmDelete(p: Provider) {
        AlertDialog.Builder(requireContext())
            .setTitle("Eliminar lista")
            .setMessage("¿Eliminar «${p.name}»?\n\nSe borrarán sus canales, favoritos, historial y guía EPG de este dispositivo.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Eliminar") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        if (p.isFile) runCatching { File(p.url).delete() }
                        AppGraph.repo.deleteProvider(p.id)
                    }
                    AppGraph.notifyLibraryChanged()
                    if (isAdded) requireContext().toast("Lista eliminada")
                }
            }
            .show()
    }
}
