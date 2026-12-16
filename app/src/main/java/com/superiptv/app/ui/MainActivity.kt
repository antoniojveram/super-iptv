package com.superiptv.app.ui

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.superiptv.app.AppGraph
import com.superiptv.app.R
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.core.RefreshState
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    enum class Screen(val title: String, val shortLabel: String, val iconRes: Int) {
        LIVE("Televisión en directo", "Televisión", R.drawable.ic_tv),
        GUIDE("Guía EPG", "Guía EPG", R.drawable.ic_guide),
        CATALOG("Películas y series", "Catálogo", R.drawable.ic_movie),
        SEARCH("Buscar", "Buscar", R.drawable.ic_search),
        SETTINGS("Ajustes", "Ajustes", R.drawable.ic_settings),
    }

    private lateinit var onboardingRoot: View
    private lateinit var shell: View
    private lateinit var navRail: View
    private lateinit var bottomNav: LinearLayout
    private lateinit var railItems: LinearLayout
    private lateinit var screenTitle: TextView
    private lateinit var providerChip: TextView
    private lateinit var refreshButton: View
    private lateinit var syncIndicator: View
    private lateinit var syncText: TextView
    private lateinit var syncErrorBar: View
    private lateinit var syncErrorText: TextView

    private val navItems = LinkedHashMap<Screen, View>()
    private var useRail = true
    private var providers: List<Provider> = emptyList()
    private var currentScreen = Screen.LIVE
    private var displayedTag: String? = null
    private var onboardingFocused = false

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (providers.isEmpty()) {
                finish()
            } else if (currentScreen != Screen.LIVE) {
                openLiveTab()
            } else {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        useRail = isTelevisionOrTablet()
        currentScreen = savedInstanceState?.getString(KEY_SCREEN)?.let {
            runCatching { Screen.valueOf(it) }.getOrNull()
        } ?: Screen.LIVE

        val root = findViewById<View>(R.id.root)
        applySystemBarPadding(root)
        onboardingRoot = findViewById(R.id.onboardingRoot)
        shell = findViewById(R.id.shell)
        navRail = findViewById(R.id.navRail)
        bottomNav = findViewById(R.id.bottomNav)
        railItems = findViewById(R.id.railItems)
        screenTitle = findViewById(R.id.screenTitle)
        providerChip = findViewById(R.id.providerChip)
        refreshButton = findViewById(R.id.refreshButton)
        syncIndicator = findViewById(R.id.syncIndicator)
        syncText = findViewById(R.id.syncText)
        syncErrorBar = findViewById(R.id.syncErrorBar)
        syncErrorText = findViewById(R.id.syncErrorText)

        if (useRail) {
            navRail.visibility = View.VISIBLE
            val content = findViewById<View>(R.id.onboardingContent)
            content.layoutParams = FrameLayout.LayoutParams(640.dp, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            buildNav(railItems, R.layout.item_nav_rail)
        } else {
            navRail.visibility = View.GONE
            buildNav(bottomNav, R.layout.item_nav_bottom)
        }

        providerChip.setOnClickListener { showProviderPicker() }
        refreshButton.setOnClickListener { refreshActive() }
        findViewById<View>(R.id.syncRetryBtn).setOnClickListener { refreshActive() }

        findViewById<View>(R.id.onboardingM3u).setOnClickListener { openProviderEditor(ProviderType.M3U_URL) }
        findViewById<View>(R.id.onboardingXtream).setOnClickListener { openProviderEditor(ProviderType.XTREAM) }
        findViewById<View>(R.id.onboardingFile).setOnClickListener { openProviderEditor(ProviderType.M3U_FILE) }

        onBackPressedDispatcher.addCallback(this, backCallback)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    AppGraph.providers.collect { onProvidersChanged(it) }
                }
                launch {
                    AppGraph.activeProviderId.collect { updateProviderChip() }
                }
                launch {
                    combine(AppGraph.activeProviderId, AppGraph.refreshManager.states) { id, states -> id to states }
                        .collect { (id, states) -> updateSyncUi(id, states) }
                }
            }
        }
        updateScreenChrome()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SCREEN, currentScreen.name)
    }

    private fun buildNav(container: LinearLayout, itemLayout: Int) {
        navItems.clear()
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val tintList = ContextCompat.getColorStateList(this, R.color.nav_item_tint)
        for (screen in Screen.values()) {
            val item = inflater.inflate(itemLayout, container, false)
            if (!useRail) {
                item.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            }
            val icon = item.findViewById<ImageView>(R.id.navIcon)
            val label = item.findViewById<TextView>(R.id.navLabel)
            icon.setImageResource(screen.iconRes)
            icon.imageTintList = tintList
            label.text = screen.shortLabel
            label.setTextColor(tintList)
            item.contentDescription = screen.title
            item.setOnClickListener { showScreen(screen) }
            container.addView(item)
            navItems[screen] = item
        }
    }

    private fun onProvidersChanged(list: List<Provider>) {
        providers = list
        val hasProviders = list.isNotEmpty()
        onboardingRoot.showIf(!hasProviders)
        shell.showIf(hasProviders)
        bottomNav.showIf(hasProviders && !useRail)

        if (!hasProviders) {
            displayedTag = null
            if (useRail && !onboardingFocused) {
                onboardingFocused = true
                findViewById<View>(R.id.onboardingM3u).post {
                    if (onboardingRoot.visibility == View.VISIBLE) findViewById<View>(R.id.onboardingM3u).requestFocus()
                }
            }
            updateProviderChip()
            return
        }

        updateProviderChip()
        if (AppGraph.prefs.pendingOpenLive) {
            AppGraph.prefs.pendingOpenLive = false
            currentScreen = Screen.LIVE
        }
        val existing = supportFragmentManager.findFragmentById(R.id.contentContainer)
        if (existing != null && existing.tag == currentScreen.name) {
            displayedTag = currentScreen.name
            updateScreenChrome()
        } else {
            showScreen(currentScreen, force = true)
        }
    }

    private fun updateScreenChrome() {
        screenTitle.text = if (useRail) currentScreen.title else currentScreen.shortLabel
        for ((screen, view) in navItems) view.isSelected = screen == currentScreen
    }

    private fun showScreen(screen: Screen, force: Boolean = false) {
        if (!force && screen == currentScreen && displayedTag == screen.name &&
            supportFragmentManager.findFragmentByTag(screen.name) != null
        ) {
            updateScreenChrome()
            return
        }
        currentScreen = screen
        displayedTag = screen.name
        updateScreenChrome()
        val fragment: Fragment = when (screen) {
            Screen.LIVE -> LiveFragment()
            Screen.GUIDE -> GuideFragment()
            Screen.CATALOG -> CatalogFragment()
            Screen.SEARCH -> SearchFragment()
            Screen.SETTINGS -> SettingsFragment()
        }
        supportFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .replace(R.id.contentContainer, fragment, screen.name)
            .commit()
    }

    /** Called by settings / other screens to jump to Live TV. */
    fun openLiveTab() {
        if (providers.isNotEmpty()) showScreen(Screen.LIVE)
    }

    /** Programmatic navigation used by tests and internal shortcuts. */
    fun openScreen(screen: Screen) {
        if (providers.isNotEmpty()) showScreen(screen)
    }

    private fun updateProviderChip() {
        val activeId = AppGraph.activeProviderId.value
        val active = providers.firstOrNull { it.id == activeId } ?: providers.firstOrNull()
        if (active == null) {
            providerChip.text = "Sin listas"
        } else {
            providerChip.text = active.name
        }
    }

    private fun updateSyncUi(activeId: Long, states: Map<Long, RefreshState>) {
        val state = states[activeId]
        if (state?.active == true && providers.isNotEmpty()) {
            syncIndicator.show()
            syncText.text = state.stage.ifBlank { "Actualizando…" }
            syncText.showIf(useRail)
            syncErrorBar.hide()
        } else {
            syncIndicator.hide()
            val error = state?.error.orEmpty()
            if (error.isNotBlank() && providers.isNotEmpty()) {
                syncErrorText.text = error
                syncErrorBar.show()
            } else {
                syncErrorBar.hide()
            }
        }
    }

    private fun refreshActive() {
        val activeId = AppGraph.activeProviderId.value
        if (activeId == 0L) {
            showProviderPicker()
            return
        }
        AppGraph.refreshManager.refresh(activeId, AppGraph.prefs.autoEpg)
    }

    private fun showProviderPicker() {
        val list = providers
        if (list.isEmpty()) {
            startActivity(Intent(this, ProviderEditActivity::class.java))
            return
        }
        val activeId = AppGraph.activeProviderId.value
        val labels = list.map { p ->
            val mark = if (p.id == activeId) "●  " else "     "
            mark + p.name
        } + "Gestionar listas…"
        AlertDialog.Builder(this)
            .setTitle("Tus listas")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == list.size) {
                    showScreen(Screen.SETTINGS)
                } else {
                    AppGraph.setActiveProvider(list[which].id)
                }
            }
            .show()
    }

    private fun openProviderEditor(type: ProviderType) {
        startActivity(
            Intent(this, ProviderEditActivity::class.java)
                .putExtra(ProviderEditActivity.EXTRA_MODE, type.name)
        )
    }

    override fun onResume() {
        super.onResume()
        if (providers.isNotEmpty() && AppGraph.prefs.pendingOpenLive) {
            AppGraph.prefs.pendingOpenLive = false
            openLiveTab()
        }
    }

    companion object {
        private const val KEY_SCREEN = "main_screen"
    }
}
