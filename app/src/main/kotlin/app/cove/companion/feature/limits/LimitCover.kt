package app.cove.companion.feature.limits

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.cove.companion.design.Cove
import app.cove.companion.design.CoveTheme
import app.cove.companion.design.CoveType
import app.cove.companion.design.components.ButtonKind
import app.cove.companion.design.components.CoveText
import app.cove.companion.design.components.PillButton
import app.cove.companion.design.illustrations.Illustration
import app.cove.companion.design.illustrations.Scene

/** What the cover says: the [app] whose [minutes] are used up, and the title of the [next] action card, if any. */
data class CoverText(val app: String, val minutes: Int, val next: String?)

/** The full-screen window over an app whose time is up. Call from the main thread only. */
class LimitCover(private val context: Context) {
    private var view: FrameLayout? = null
    private var owner: Owner? = null
    val showing: Boolean get() = view != null

    /** Shows the cover; [onClose] also runs for the Back key. Neither callback hides the cover by itself. */
    fun show(text: CoverText, theme: String, textScale: Float, onOpenCove: () -> Unit, onClose: () -> Unit) {
        if (showing) return
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val window = context.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val lifecycle = Owner()
        val root = object : FrameLayout(window) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
                if (event.action == KeyEvent.ACTION_UP) onClose()
                return true
            }
        }
        root.setViewTreeLifecycleOwner(lifecycle)
        root.setViewTreeSavedStateRegistryOwner(lifecycle)
        root.addView(ComposeView(window).apply {
            setContent {
                val dark = if (theme == "system") isSystemInDarkTheme() else theme == "dark"
                CoveTheme(dark, textScale = textScale, reduceMotion = true) { CoverContent(text, onOpenCove, onClose) }
            }
        })
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.OPAQUE,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0 // also cover the status and navigation bars
            title = "Cove app limit"
        }
        context.getSystemService(WindowManager::class.java).addView(root, params)
        lifecycle.start()
        view = root
        owner = lifecycle
    }

    fun hide() {
        val shown = view ?: return
        view = null
        owner?.stop()
        owner = null
        context.getSystemService(WindowManager::class.java).removeView(shown)
    }

    /** Compose needs these owners, which an activity normally provides. */
    private class Owner : LifecycleOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this).also { it.performRestore(null) }
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
        fun start() { registry.currentState = Lifecycle.State.RESUMED }
        fun stop() { registry.currentState = Lifecycle.State.DESTROYED }
    }
}

@Composable
private fun CoverContent(text: CoverText, onOpenCove: () -> Unit, onClose: () -> Unit) {
    val c = Cove.colors
    Column(Modifier.fillMaxSize().background(c.canvas).padding(start = 24.dp, end = 24.dp, top = 72.dp, bottom = 56.dp)) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        ) {
            Illustration(Scene.Schedule, Modifier.size(200.dp))
            CoveText("${text.app} is done for today.", style = CoveType.Title)
            CoveText("You used your ${text.minutes} minutes. It opens again tomorrow.", style = CoveType.Body, color = c.muted)
            text.next?.let { CoveText("Your next card is “$it”.", style = CoveType.Heading, maxLines = 3) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Open Cove", onOpenCove, Modifier.fillMaxWidth(), height = 56.dp)
            PillButton("Close", onClose, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, height = 56.dp)
        }
    }
}
