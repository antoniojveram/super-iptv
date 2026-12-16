package com.superiptv.app

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.core.RefreshState
import com.superiptv.app.data.AppDatabase
import com.superiptv.app.data.IptvRepository
import com.superiptv.app.data.Prefs
import com.superiptv.app.data.RefreshManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Opt-in stress tests against the real MEGAOTT panel (or any huge provider) used during the
 * "make Super IPTV load massive playlists" work. They are skipped on CI because they require
 * credentials supplied via environment variables:
 *
 *   SUPERIPTV_LIVE_XTREAM_URL, SUPERIPTV_LIVE_USER, SUPERIPTV_LIVE_PASS
 *   SUPERIPTV_LIVE_M3U_URL  (or SUPERIPTV_LIVE_M3U_FILE pointing to a downloaded .m3u)
 *
 * Run with:
 *   ./gradlew testDebugUnitTest --tests com.superiptv.app.LiveMegaPanelTest
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LiveMegaPanelTest {

    private data class Harness(
        val context: Context,
        val db: AppDatabase,
        val repo: IptvRepository,
        val scope: CoroutineScope,
        val manager: RefreshManager,
        val dbName: String,
        val notifications: AtomicInteger,
        val firstDataAt: AtomicLong,
        val startedAt: Long,
    )

    private fun newHarness(): Harness {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_mega_${System.nanoTime()}.db"
        val db = AppDatabase(context, dbName)
        val repo = IptvRepository(db)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val notifications = AtomicInteger(0)
        val firstDataAt = AtomicLong(0)
        val startedAt = System.currentTimeMillis()
        val manager = RefreshManager(
            context = context,
            repo = repo,
            prefs = Prefs(context),
            scope = scope,
            client = RefreshManager.defaultClient(),
            onDataChanged = {
                if (notifications.incrementAndGet() == 1) firstDataAt.set(System.currentTimeMillis())
            },
        )
        return Harness(context, db, repo, scope, manager, dbName, notifications, firstDataAt, startedAt)
    }

    private fun close(h: Harness) {
        h.scope.cancel()
        h.db.close()
        h.context.deleteDatabase(h.dbName)
    }

    private fun awaitFinished(h: Harness, providerId: Long, timeoutMs: Long): RefreshState = runBlocking {
        withTimeout(timeoutMs) {
            h.manager.states.map { it[providerId] }.filterNotNull()
                .first { !it.active && (it.stage == "Listo" || it.error.isNotBlank()) }
        }
    }

    private fun verifyPagedReads(h: Harness, providerId: Long, expectSeries: Boolean = true) {
        val tLive = System.nanoTime()
        val livePage = runBlocking { h.repo.getLiveChannels(providerId, IptvRepository.SCOPE_ALL, limit = 120, offset = 0) }
        val livePageMs = (System.nanoTime() - tLive) / 1_000_000
        assertEquals(120, livePage.size)

        val tMovies = System.nanoTime()
        val moviePage = runBlocking { h.repo.getCatalogItems(providerId, MediaKind.MOVIE, null, limit = 100, offset = 0) }
        val moviePageMs = (System.nanoTime() - tMovies) / 1_000_000
        assertEquals(100, moviePage.size)

        if (expectSeries) {
            val seriesPage = runBlocking { h.repo.getCatalogItems(providerId, MediaKind.SERIES, null, limit = 100, offset = 0) }
            assertEquals(100, seriesPage.size)
        }

        val epgIds = livePage.mapNotNull { it.epgId.takeIf(String::isNotEmpty) }
        val tEpg = System.nanoTime()
        runBlocking { h.repo.getNowNextForEpgIds(providerId, epgIds, System.currentTimeMillis()) }
        val epgPageMs = (System.nanoTime() - tEpg) / 1_000_000

        val tCats = System.nanoTime()
        val vodCats = runBlocking { h.repo.getCategoriesWithCounts(providerId, CategoryKind.VOD) }
        val catsMs = (System.nanoTime() - tCats) / 1_000_000
        val liveCats = runBlocking { h.repo.getCategoriesWithCounts(providerId, CategoryKind.LIVE) }
        println("MEGA_BENCH pages live_page_ms=$livePageMs movie_page_ms=$moviePageMs epg_page_ms=$epgPageMs vod_categories_ms=$catsMs vod_categories=${vodCats.size} live_categories=${liveCats.size}")
        assertTrue("Live page query too slow: ${livePageMs}ms", livePageMs < 3000)
        assertTrue("Movie page query too slow: ${moviePageMs}ms", moviePageMs < 3000)
        assertTrue("VOD categories query too slow: ${catsMs}ms", catsMs < 3000)
    }

    @Test
    fun xtreamMegaPanelImportsProgressively() {
        val url = System.getenv("SUPERIPTV_LIVE_XTREAM_URL")
        val user = System.getenv("SUPERIPTV_LIVE_USER")
        val pass = System.getenv("SUPERIPTV_LIVE_PASS")
        assumeTrue("Set SUPERIPTV_LIVE_XTREAM_URL/USER/PASS to run", !url.isNullOrBlank() && !user.isNullOrBlank() && !pass.isNullOrBlank())

        val h = newHarness()
        try {
            val providerId = runBlocking {
                h.repo.insertProvider(Provider(name = "Mega Xtream", type = ProviderType.XTREAM, url = url!!, username = user!!, password = pass!!))
            }
            val t0 = System.currentTimeMillis()
            h.manager.refresh(providerId, includeEpg = true)
            val state = awaitFinished(h, providerId, 300_000L)
            val elapsed = System.currentTimeMillis() - t0
            val provider = runBlocking { h.repo.getProvider(providerId)!! }
            val dbBytes = File(h.db.readableDatabase.path!!).length()
            val firstDataMs = h.firstDataAt.get().let { if (it == 0L) -1 else it - t0 }
            println(
                "MEGA_XTREAM elapsed_ms=$elapsed first_data_ms=$firstDataMs notifications=${h.notifications.get()} " +
                    "live=${provider.liveCount} movies=${provider.movieCount} series=${provider.seriesCount} db_bytes=$dbBytes " +
                    "state_note=${state.note} error=${state.error}"
            )
            assertTrue("Refresh error: ${state.error}", state.error.isEmpty())
            assertTrue("Expected >25k live channels, got ${provider.liveCount}", provider.liveCount > 25_000)
            assertTrue("Expected >150k movies, got ${provider.movieCount}", provider.movieCount > 150_000)
            assertTrue("Expected >60k series, got ${provider.seriesCount}", provider.seriesCount > 60_000)
            assertTrue("Notifications should happen progressively", h.notifications.get() >= 2)
            assertTrue("EPG should be skipped automatically for huge catalogues: ${state.note}", state.note.contains("Guía EPG omitida"))
            assertTrue(runBlocking { h.repo.getCategoriesWithCounts(providerId, CategoryKind.LIVE).isNotEmpty() })
            verifyPagedReads(h, providerId)
        } finally {
            close(h)
        }
    }

    @Test
    fun m3uMegaPlaylistImportsProgressively() {
        val m3uUrl = System.getenv("SUPERIPTV_LIVE_M3U_URL")
        val m3uFile = System.getenv("SUPERIPTV_LIVE_M3U_FILE")
        assumeTrue("Set SUPERIPTV_LIVE_M3U_URL or SUPERIPTV_LIVE_M3U_FILE to run", !m3uUrl.isNullOrBlank() || !m3uFile.isNullOrBlank())

        val h = newHarness()
        try {
            val isUrl = !m3uUrl.isNullOrBlank()
            val providerId = runBlocking {
                h.repo.insertProvider(
                    Provider(
                        name = "Mega M3U",
                        type = if (isUrl) ProviderType.M3U_URL else ProviderType.M3U_FILE,
                        url = if (isUrl) m3uUrl!! else m3uFile!!,
                    )
                )
            }
            val t0 = System.currentTimeMillis()
            h.manager.refresh(providerId, includeEpg = true)
            val state = awaitFinished(h, providerId, 420_000L)
            val elapsed = System.currentTimeMillis() - t0
            val provider = runBlocking { h.repo.getProvider(providerId)!! }
            val dbBytes = File(h.db.readableDatabase.path!!).length()
            val firstDataMs = h.firstDataAt.get().let { if (it == 0L) -1 else it - t0 }
            println(
                "MEGA_M3U elapsed_ms=$elapsed first_data_ms=$firstDataMs notifications=${h.notifications.get()} " +
                    "live=${provider.liveCount} movies=${provider.movieCount} series=${provider.seriesCount} db_bytes=$dbBytes " +
                    "status=${provider.statusMessage} error=${state.error}"
            )
            assertTrue("Refresh error: ${state.error}", state.error.isEmpty())
            assertTrue("Expected >25k live channels, got ${provider.liveCount}", provider.liveCount > 25_000)
            assertTrue("Expected >150k movies, got ${provider.movieCount}", provider.movieCount > 150_000)
            assertTrue("Series episodes should be skipped in M3U", provider.statusMessage.contains("episodios de series omitidos"))
            assertTrue("EPG should be skipped automatically for huge catalogues", state.note.contains("Guía EPG omitida"))
            assertTrue("Notifications should happen progressively", h.notifications.get() >= 2)
            verifyPagedReads(h, providerId, expectSeries = false)
        } finally {
            close(h)
        }
    }
}
