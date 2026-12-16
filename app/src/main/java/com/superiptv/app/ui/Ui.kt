package com.superiptv.app.ui

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.view.View
import android.view.Window
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.superiptv.app.core.MediaItem
import com.superiptv.app.core.MediaKind
import androidx.core.view.WindowInsetsControllerCompat

val Int.dp: Int get() = (this * Resources.getSystem().displayMetrics.density + 0.5f).toInt()
val Float.dp: Float get() = this * Resources.getSystem().displayMetrics.density

fun View.show() {
    if (visibility != View.VISIBLE) visibility = View.VISIBLE
}

fun View.hide() {
    if (visibility != View.GONE) visibility = View.GONE
}

fun View.showIf(condition: Boolean) {
    visibility = if (condition) View.VISIBLE else View.GONE
}

fun Context.toast(message: String): Toast = Toast.makeText(this, message, Toast.LENGTH_SHORT).also { it.show() }

fun Context.isTelevision(): Boolean =
    packageManager.hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        packageManager.hasSystemFeature("android.hardware.type.television")

fun Context.isTelevisionOrTablet(): Boolean = isTelevision() || resources.configuration.smallestScreenWidthDp >= 600

fun MediaItem.metaLine(): String {
    val parts = ArrayList<String>(4)
    if (year.isNotBlank()) parts.add(year)
    if (genre.isNotBlank()) parts.add(genre.split(',').take(2).joinToString(", ") { it.trim() })
    if (kind == MediaKind.EPISODE && season > 0) parts.add("T${season}E$episode")
    if (durationSec > 0) {
        val d = com.superiptv.app.core.Fmt.formatDuration(durationSec)
        if (d.isNotBlank()) parts.add(d)
    }
    return parts.joinToString(" · ")
}

/** Pads [root] by system bars + cutout so edge-to-edge (targetSdk 35+) stays readable. */
fun applySystemBarPadding(root: View, extraBottom: Int = 0) {
    ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom) + extraBottom)
        insets
    }
    ViewCompat.requestApplyInsets(root)
}

fun hideSystemBars(window: Window) {
    val controller = WindowInsetsControllerCompat(window, window.decorView)
    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    controller.hide(WindowInsetsCompat.Type.systemBars())
}
