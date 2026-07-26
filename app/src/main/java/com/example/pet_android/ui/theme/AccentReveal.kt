package com.example.pet_android.ui.theme

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color

/**
 * Snapshot of an in-flight "agent switch" reveal animation.
 *
 * The overlay paints a [color] circle centred at [originPx] (in the
 * overlay's own coordinate space — i.e. root window coords minus the
 * overlay box's top-left), expanding from radius 0 to a value that
 * comfortably covers the screen.
 *
 * `id` is bumped on every new reveal so the overlay's `LaunchedEffect`
 * re-keys and restarts the animation even if the destination agent
 * happens to share its theme color with the previous one.
 */
@Stable
data class AccentReveal(
    val id: Long,
    val color: Color,
    val originPx: Offset
)

/**
 * Mutable controller carried via [LocalAccentReveal]. Tabs report their
 * absolute (root-window) centre via [reportTabCenter]; when the user
 * picks an agent, [trigger] fires a new reveal aimed at the *target*
 * tab's last-known centre.
 *
 * Storing centres in a plain map (not a State) is intentional — we only
 * read it at trigger time, so we don't need recomposition on every
 * layout pass.
 */
@Stable
class AccentRevealController {

    private val tabCenters: MutableMap<String, Offset> = mutableMapOf()

    var current: AccentReveal? by mutableStateOf(null)
        private set

    private var nextId: Long = 0L

    /** Tabs call this from `onGloballyPositioned` to publish their centre. */
    fun reportTabCenter(agentId: String, center: Offset) {
        tabCenters[agentId] = center
    }

    /**
     * Start a new reveal painted with [color], centred at the previously
     * reported centre of [agentId]. If the centre hasn't been reported
     * yet (e.g. first frame on cold start, or the tab is off-screen
     * inside a scrollable tab row), we silently no-op — the accent
     * still updates via [LocalAccentColor], just without the wipe.
     */
    fun trigger(agentId: String, color: Color) {
        val origin = tabCenters[agentId] ?: return
        nextId += 1
        current = AccentReveal(id = nextId, color = color, originPx = origin)
    }

    /** Called by the overlay when the animation finishes, so we don't
     *  keep a stale circle in state. */
    fun consume(id: Long) {
        if (current?.id == id) current = null
    }
}

/**
 * App-wide reveal controller. Default is a no-op-ish controller so
 * previews / non-chat screens that read the local don't crash.
 */
val LocalAccentReveal = compositionLocalOf { AccentRevealController() }
