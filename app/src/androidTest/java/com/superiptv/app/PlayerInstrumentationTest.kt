package com.superiptv.app

import android.content.Context
import android.content.Intent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.superiptv.app.core.MediaItem
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.core.RefreshState
import com.superiptv.app.ui.PlayerActivity
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * End-to-end playback smoke test against the local demo backend
 * (`scripts/mock_iptv_server.py` on port 8765, reachable from the emulator as 10.0.2.2).
 * Skipped automatically when the demo backend is not running.
 *
 * Verifies:
 *  - Xtream refresh (live + VOD + series + XMLTV EPG) over real HTTP
 *  - PlayerActivity reaching ExoPlayer STATE_READY for an HLS channel (La 1)
 *  - automatic fallback from .m3u8 (HTTP 404) to .ts for La 2
 */
@RunWith(AndroidJUnit4::class)
class PlayerInstrumentationTest {

    private val base = "http://10.0.2.2:8765"

    private fun backendReachable(): Boolean = try {
        val client = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
        client.newCall(Request.Builder().url("$base/player_api.php?username=demo&password=demo123").build()).execute().use { it.isSuccessful }
    } catch (_: Throwable) {
        false
    }

    private fun waitFor(state: String, scenario: ActivityScenario<PlayerActivity>, timeoutMs: Long): String {
        val deadline = System.currentTimeMillis() + timeoutMs
        var desc = ""
        while (System.currentTimeMillis() < deadline) {
            scenario.onActivity { activity ->
                desc = activity.findViewById<View>(R.id.playerRoot).contentDescription?.toString().orEmpty()
            }
            if (desc.startsWith(state)) return desc
            if (desc.startsWith("Error")) return desc
            Thread.sleep(500)
        }
        return desc
    }

    @Test
    fun liveHlsAndTsFallbackReachReady(): Unit {
        assumeTrue("Demo backend not running on 10.0.2.2:8765", backendReachable())
        val context = ApplicationProvider.getApplicationContext<Context>()
        val providerId = runBlocking {
            AppGraph.repo.insertProvider(
                Provider(name = "Demo E2E", type = ProviderType.XTREAM, url = base, username = "demo", password = "demo123")
            )
        }
        AppGraph.setActiveProvider(providerId)
        AppGraph.refreshManager.refresh(providerId, includeEpg = true)
        val state: RefreshState = runBlocking {
            withTimeout(40_000L) {
                AppGraph.refreshManager.states.map { it[providerId] }.filterNotNull()
                    .first { !it.active && (it.stage == "Listo" || it.error.isNotBlank()) }
            }
        }
        assertTrue("Refresh failed: ${state.error}", state.error.isEmpty())
        AppGraph.notifyLibraryChanged()
        Thread.sleep(500)

        val channels = runBlocking { AppGraph.repo.getLiveChannels(providerId) }
        val la1: MediaItem = channels.first { it.name == "La 1" }
        val la2: MediaItem = channels.first { it.name == "La 2" }

        // 1. HLS channel reaches READY
        val intent1 = Intent(context, PlayerActivity::class.java)
            .putExtra(PlayerActivity.EXTRA_PROVIDER_ID, providerId)
            .putExtra(PlayerActivity.EXTRA_MEDIA_ID, la1.id)
            .putExtra(PlayerActivity.EXTRA_QUEUE_SCOPE, -1L)
        val scenario1 = ActivityScenario.launch<PlayerActivity>(intent1)
        val desc1 = waitFor("Reproduciendo", scenario1, 120_000L)
        println("PLAYER_E2E hls_state=$desc1")
        scenario1.close()
        assertTrue("La 1 did not reach READY: $desc1", desc1.startsWith("Reproduciendo: La 1"))

        // 2. Channel whose .m3u8 returns 404 falls back to .ts and reaches READY
        val intent2 = Intent(context, PlayerActivity::class.java)
            .putExtra(PlayerActivity.EXTRA_PROVIDER_ID, providerId)
            .putExtra(PlayerActivity.EXTRA_MEDIA_ID, la2.id)
            .putExtra(PlayerActivity.EXTRA_QUEUE_SCOPE, -1L)
        val scenario2 = ActivityScenario.launch<PlayerActivity>(intent2)
        val desc2 = waitFor("Reproduciendo", scenario2, 150_000L)
        println("PLAYER_E2E ts_fallback_state=$desc2")
        scenario2.close()
        assertTrue("La 2 fallback did not reach READY: $desc2", desc2.startsWith("Reproduciendo: La 2"))
    }
}
