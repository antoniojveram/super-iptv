package com.superiptv.app

import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.superiptv.app.ui.MainActivity
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * TV layout smoke test: 960x540dp landscape, Leanback feature enabled, navigation rail instead of
 * the phone bottom bar. Renders docs/screenshots/11..14.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi", application = SuperIptvApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RobolectricTvSmokeTest {

    private val outputDir = File("../docs/screenshots").apply { mkdirs() }

    private fun settle(main: Looper, rounds: Int = 55) {
        repeat(rounds) {
            shadowOf(main).idle()
            Thread.sleep(20)
        }
    }

    private fun capture(activity: android.app.Activity, name: String) {
        val root = activity.window.decorView
        if (root.width == 0) {
            root.measure(
                View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY)
            )
            root.layout(0, 0, 960, 540)
        }
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        root.draw(canvas)
        File(outputDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun rendersTvShellWithNavigationRail() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        @Suppress("DEPRECATION")
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_TELEVISION, true)
        val main = Looper.getMainLooper()

        // Onboarding on a TV-sized landscape screen (clean database)
        DemoDataSeeder.clearAll()
        val emptyMain = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle(main, 15)
        capture(emptyMain, "15_onboarding_tv")

        DemoDataSeeder.seed()
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle(main, 130)
        assertNotNull(activity.findViewById<View>(R.id.channelGrid))
        assertNotNull(activity.findViewById<View>(R.id.navRail))
        capture(activity, "11_live_tv")

        activity.openScreen(MainActivity.Screen.GUIDE)
        settle(main, 45)
        capture(activity, "12_guide_tv")

        activity.openScreen(MainActivity.Screen.CATALOG)
        settle(main, 110)
        capture(activity, "13_catalog_tv")

        activity.openScreen(MainActivity.Screen.SETTINGS)
        settle(main, 40)
        capture(activity, "14_settings_tv")
    }
}
