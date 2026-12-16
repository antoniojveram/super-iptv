package com.superiptv.app

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import com.superiptv.app.core.MediaKind
import com.superiptv.app.ui.MainActivity
import com.superiptv.app.ui.MediaDetailActivity
import com.superiptv.app.ui.ProviderEditActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * JVM UI smoke tests with Robolectric: inflates real activities, executes the real layouts and
 * renders them off-screen to PNGs in docs/screenshots/ (no emulator needed).
 * Artwork is loaded from the local demo backend when it is running (scripts/mock_iptv_server.py);
 * otherwise RemoteImageView falls back to generated initials.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = SuperIptvApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RobolectricUiSmokeTest {

    private val outputDir = File("../docs/screenshots").apply { mkdirs() }

    private fun idle(main: Looper, advanceMs: Long = 0L) {
        if (advanceMs > 0) shadowOf(main).idleFor(Duration.ofMillis(advanceMs))
        repeat(8) {
            shadowOf(main).idle()
            Thread.sleep(12)
        }
    }

    private fun settle(main: Looper, rounds: Int = 50) {
        repeat(rounds) {
            shadowOf(main).idle()
            Thread.sleep(20)
        }
    }

    private fun capture(activity: android.app.Activity, name: String) {
        val root = activity.window.decorView
        if (root.width == 0) {
            val w = 1233
            val h = 2673
            root.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            )
            root.layout(0, 0, w, h)
        }
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        root.draw(canvas)
        File(outputDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun rendersAllMainScreens() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertNotNull(app)
        val main = Looper.getMainLooper()

        // 1. Onboarding + provider editor (start from a clean database)
        DemoDataSeeder.clearAll()
        val emptyMain = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle(main, 15)
        assertNotNull(emptyMain.findViewById<View>(R.id.onboardingM3u))
        capture(emptyMain, "01_onboarding_phone")

        val edit = Robolectric.buildActivity(ProviderEditActivity::class.java).setup().get()
        settle(main, 8)
        assertNotNull(edit.findViewById<View>(R.id.editServer))
        capture(edit, "02_provider_edit_m3u")

        // 2. Seed demo data and render the shell screens
        DemoDataSeeder.seed()
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle(main, 65)
        assertNotNull(activity.findViewById<View>(R.id.channelGrid))
        capture(activity, "03_live_phone")

        activity.openScreen(MainActivity.Screen.GUIDE)
        settle(main, 45)
        capture(activity, "04_guide_phone")

        activity.openScreen(MainActivity.Screen.CATALOG)
        settle(main, 65)
        capture(activity, "05_catalog_movies_phone")
        activity.findViewById<View>(R.id.tabSeries).performClick()
        settle(main, 55)
        capture(activity, "06_catalog_series_phone")

        activity.openScreen(MainActivity.Screen.SEARCH)
        settle(main, 15)
        val input = activity.findViewById<EditText>(R.id.searchInput)
        input.setText("la")
        idle(main, 500L)
        settle(main, 30)
        capture(activity, "07_search_phone")

        activity.openScreen(MainActivity.Screen.SETTINGS)
        settle(main, 40)
        capture(activity, "08_settings_phone")

        // 3. Detail screens
        val repo = AppGraph.repo
        val movieId = runBlocking { repo.getCatalogItems(AppGraph.activeProviderId.value, MediaKind.MOVIE, null).first().id }
        val detailIntent = Intent(app, MediaDetailActivity::class.java).putExtra(MediaDetailActivity.EXTRA_MEDIA_ID, movieId)
        val detail = Robolectric.buildActivity(MediaDetailActivity::class.java, detailIntent).setup().get()
        settle(main, 45)
        capture(detail, "09_movie_detail_phone")

        val seriesId = runBlocking { repo.getCatalogItems(AppGraph.activeProviderId.value, MediaKind.SERIES, null).first().id }
        val seriesIntent = Intent(app, MediaDetailActivity::class.java).putExtra(MediaDetailActivity.EXTRA_MEDIA_ID, seriesId)
        val seriesDetail = Robolectric.buildActivity(MediaDetailActivity::class.java, seriesIntent).setup().get()
        settle(main, 70)
        capture(seriesDetail, "10_series_detail_phone")
    }
}
