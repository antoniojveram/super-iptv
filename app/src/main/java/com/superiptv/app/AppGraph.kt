package com.superiptv.app

import android.content.Context
import com.superiptv.app.core.Provider
import com.superiptv.app.data.AppDatabase
import com.superiptv.app.data.IptvRepository
import com.superiptv.app.data.Prefs
import com.superiptv.app.data.RefreshManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tiny manual dependency graph. Avoids DI frameworks and reflection so the cold start stays flat.
 */
object AppGraph {
    private val initialized = AtomicBoolean(false)

    lateinit var appContext: Context
        private set
    lateinit var prefs: Prefs
        private set
    lateinit var db: AppDatabase
        private set
    lateinit var repo: IptvRepository
        private set
    lateinit var refreshManager: RefreshManager
        private set

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _providers = MutableStateFlow<List<Provider>>(emptyList())
    val providers: StateFlow<List<Provider>> = _providers.asStateFlow()

    private val _activeProviderId = MutableStateFlow(0L)
    val activeProviderId: StateFlow<Long> = _activeProviderId.asStateFlow()

    /** Incremented whenever playlist content, categories or providers change. */
    private val _libraryVersion = MutableStateFlow(0L)
    val libraryVersion: StateFlow<Long> = _libraryVersion.asStateFlow()

    fun init(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        appContext = context.applicationContext
        prefs = Prefs(appContext)
        db = AppDatabase(appContext)
        repo = IptvRepository(db)
        _activeProviderId.value = prefs.activeProviderId
        refreshManager = RefreshManager(
            context = appContext,
            repo = repo,
            prefs = prefs,
            scope = appScope,
            client = RefreshManager.defaultClient(),
            onDataChanged = { notifyLibraryChanged() },
        )
        reloadProviders()
        maybeAutoRefresh()
    }

    fun setActiveProvider(id: Long) {
        if (_activeProviderId.value == id) return
        _activeProviderId.value = id
        prefs.activeProviderId = id
    }

    /** Call after any change that affects providers/media/EPG visible in the UI. */
    fun notifyLibraryChanged() {
        _libraryVersion.update { it + 1 }
        reloadProviders()
    }

    fun reloadProviders() {
        if (!initialized.get()) return
        appScope.launch {
            val list = try {
                repo.getProviders()
            } catch (_: Throwable) {
                emptyList()
            }
            _providers.value = list
            if (list.isEmpty()) {
                if (_activeProviderId.value != 0L) {
                    _activeProviderId.value = 0L
                    prefs.activeProviderId = 0L
                }
            } else {
                val current = _activeProviderId.value
                if (list.none { it.id == current }) {
                    val first = list.first()
                    _activeProviderId.value = first.id
                    prefs.activeProviderId = first.id
                }
            }
        }
    }

    fun currentProvider(): Provider? = _providers.value.firstOrNull { it.id == _activeProviderId.value }

    private fun maybeAutoRefresh() {
        if (!prefs.autoRefreshOnOpen) return
        appScope.launch {
            val day = 24 * 3600_000L
            val now = System.currentTimeMillis()
            val list = try {
                repo.getProviders()
            } catch (_: Throwable) {
                return@launch
            }
            for (p in list) {
                val stale = (p.lastRefresh > 0 && now - p.lastRefresh > day) ||
                    (p.lastRefresh == 0L && p.liveCount == 0 && p.movieCount == 0 && p.seriesCount == 0 && now - p.createdAt < 3600_000L)
                if (stale) refreshManager.refresh(p.id, prefs.autoEpg)
            }
        }
    }
}
