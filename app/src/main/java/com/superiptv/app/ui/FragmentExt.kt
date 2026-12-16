package com.superiptv.app.ui

import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.superiptv.app.AppGraph
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Observes the active provider and library version while the fragment view is STARTED.
 * [onReload] is always dispatched on the main thread.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Fragment.observeLibrary(onReload: () -> Unit) {
    viewLifecycleOwner.lifecycleScope.launch {
        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            combine(AppGraph.activeProviderId, AppGraph.libraryVersion) { id, version -> id to version }
                .distinctUntilChanged()
                .collect { onReload() }
        }
    }
}

/** Runs [block] every [periodMs] while the view lifecycle is at least STARTED. */
fun Fragment.runTicker(periodMs: Long, block: suspend () -> Unit) {
    viewLifecycleOwner.lifecycleScope.launch {
        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                kotlinx.coroutines.delay(periodMs)
                block()
            }
        }
    }
}

/** Empty/loading/error presenter backed by the shared view_state.xml layout. */
class StateView(private val root: android.view.View) {
    private val container: android.view.View = root.findViewById(com.superiptv.app.R.id.stateContainer)
    private val progress = root.findViewById<android.view.View>(com.superiptv.app.R.id.stateProgress)
    private val icon = root.findViewById<android.widget.ImageView>(com.superiptv.app.R.id.stateIcon)
    private val title = root.findViewById<android.widget.TextView>(com.superiptv.app.R.id.stateTitle)
    private val subtitle = root.findViewById<android.widget.TextView>(com.superiptv.app.R.id.stateSubtitle)
    private val button = root.findViewById<android.widget.TextView>(com.superiptv.app.R.id.stateButton)

    fun loading(message: String = "Cargando…") {
        container.show()
        progress.show()
        icon.hide()
        title.text = message
        subtitle.hide()
        button.hide()
    }

    fun message(iconRes: Int, titleText: String, subtitleText: String = "", buttonText: String = "", onButton: (() -> Unit)? = null) {
        container.show()
        progress.hide()
        icon.setImageResource(iconRes)
        icon.show()
        title.text = titleText
        if (subtitleText.isNotBlank()) {
            subtitle.text = subtitleText
            subtitle.show()
        } else subtitle.hide()
        if (buttonText.isNotBlank() && onButton != null) {
            button.text = buttonText
            button.show()
            button.setOnClickListener { onButton() }
        } else button.hide()
    }

    fun hide() {
        container.hide()
    }
}
