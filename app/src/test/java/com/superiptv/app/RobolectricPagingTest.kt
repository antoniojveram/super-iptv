package com.superiptv.app

import android.app.Application
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.ParsedCategory
import com.superiptv.app.core.ParsedMedia
import com.superiptv.app.core.ParsedPlaylist
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Robolectric UI test with a large synthetic provider (2,600 live channels + 1,500 movies) that
 * verifies Live/Catalog load only one page at a time, append further pages when scrolled and that
 * the EPG guide caps its rows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi", application = SuperIptvApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RobolectricPagingTest {

    private fun settle(main: Looper, rounds: Int = 40) {
        repeat(rounds) {
            shadowOf(main).idle()
            Thread.sleep(15)
        }
    }

    @Test
    fun liveCatalogAndGuideUseProgressivePages() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertNotNull(app)
        val main = Looper.getMainLooper()
        DemoDataSeeder.clearAll()

        val pid = runBlocking {
            val repo = AppGraph.repo
            val id = repo.insertProvider(Provider(name = "Big Synthetic", type = ProviderType.M3U_URL, url = "http://synthetic.example/list.m3u"))
            val media = ArrayList<ParsedMedia>(4100)
            for (i in 0 until 2600) {
                media.add(
                    ParsedMedia(
                        kind = MediaKind.LIVE, remoteId = "live$i", streamId = "live$i", categoryKind = CategoryKind.LIVE,
                        categoryRemoteId = if (i < 2000) "General" else "Deportes", name = "Canal ${(i + 1).toString().padStart(4, '0')}",
                        sortOrder = i, channelNumber = i + 1,
                    )
                )
            }
            for (i in 0 until 1500) {
                media.add(
                    ParsedMedia(
                        kind = MediaKind.MOVIE, remoteId = "movie$i", streamId = "movie$i", categoryKind = CategoryKind.VOD,
                        categoryRemoteId = "Cine", name = "Película ${(i + 1).toString().padStart(4, '0')}",
                        streamExt = "mp4", sortOrder = i,
                    )
                )
            }
            repo.replacePlaylist(
                id,
                ParsedPlaylist(
                    listOf(
                        ParsedCategory(CategoryKind.LIVE, "General", "General", 0),
                        ParsedCategory(CategoryKind.LIVE, "Deportes", "Deportes", 1),
                        ParsedCategory(CategoryKind.VOD, "Cine", "Cine", 0),
                    ),
                    media,
                )
            )
            repo.finishRefresh(id, System.currentTimeMillis(), "Prueba de paginación")
            AppGraph.setActiveProvider(id)
            AppGraph.notifyLibraryChanged()
            val deadline = System.currentTimeMillis() + 5000
            while (AppGraph.providers.value.none { it.id == id && it.liveCount == 2600 } && System.currentTimeMillis() < deadline) Thread.sleep(20)
            id
        }
        assertTrue(pid > 0)

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle(main, 50)
        val grid = activity.findViewById<RecyclerView>(R.id.channelGrid)
        assertNotNull(grid)
        assertEquals("Live grid must start with one page", 120, grid.adapter?.itemCount)

        // Force layout + scroll to the end to trigger loading the next page.
        val w = View.MeasureSpec.makeMeasureSpec(740, View.MeasureSpec.EXACTLY)
        val h = View.MeasureSpec.makeMeasureSpec(420, View.MeasureSpec.EXACTLY)
        grid.measure(w, h)
        grid.layout(0, 0, 740, 420)
        grid.scrollBy(0, 80_000)
        settle(main, 45)
        val afterScroll = grid.adapter?.itemCount ?: 0
        println("PAGING_UI live_page1=120 live_after_scroll=$afterScroll")
        assertTrue("Scrolling should append more live pages (was $afterScroll)", afterScroll > 120)

        activity.openScreen(MainActivity.Screen.CATALOG)
        settle(main, 45)
        val posters = activity.findViewById<RecyclerView>(R.id.posterGrid)
        assertNotNull(posters)
        assertEquals("Catalog must start with one page", 100, posters.adapter?.itemCount)
        posters.measure(w, h)
        posters.layout(0, 0, 740, 420)
        posters.scrollBy(0, 80_000)
        settle(main, 45)
        val moviesAfter = posters.adapter?.itemCount ?: 0
        println("PAGING_UI movie_page1=100 movie_after_scroll=$moviesAfter")
        assertTrue("Scrolling should append more movie pages (was $moviesAfter)", moviesAfter > 100)

        activity.openScreen(MainActivity.Screen.GUIDE)
        settle(main, 45)
        val date = activity.findViewById<TextView>(R.id.guideDate).text.toString()
        println("PAGING_UI guide_header=$date")
        assertTrue("Guide must cap channels and say so: $date", date.contains("primeros 300 canales"))
    }
}
