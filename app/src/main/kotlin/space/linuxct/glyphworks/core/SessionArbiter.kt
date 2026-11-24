package space.linuxct.glyphworks.core

interface SessionControl {
    val sessionShouldRun: Boolean

    fun revive()
}

class SessionArbiter(
    private val glyphLink: GlyphLink,
    private val scheduler: RenderScheduler,
    private val screenManager: ScreenManager,
    private val prefs: Prefs,
    private val onSessionChanged: (running: Boolean) -> Unit = {},
) : SessionControl {
    enum class Owner { NONE, TOY, DIRECT, PREVIEW }

    @Volatile
    var owner = Owner.NONE
        private set

    private var toyBound = false
    private var previewActive = false
    private var lease: GlyphLink.Lease? = null

    @Synchronized
    fun setToyBound(bound: Boolean) {
        // Nothing unbinds our toy when it shows its own lights (battery, Flip to Glyph…): it has
        // priority, so we step aside instead of drawing straight over it.
        if (toyBound && !bound) glyphLink.yieldToSystem(YIELD_MS)
        if (bound) glyphLink.endYield()
        toyBound = bound
        recompute()
    }

    @Synchronized
    fun setPreviewActive(active: Boolean) {
        previewActive = active
        recompute()
    }

    @Synchronized
    fun onMasterToggleChanged() {
        recompute()
    }

    @Synchronized
    override fun revive() {
        recompute()
    }

    override val sessionShouldRun: Boolean
        get() = owner != Owner.NONE

    private fun masterOn() = prefs.getBoolean(PrefKeys.MASTER_TOGGLE, PrefKeys.MASTER_TOGGLE_DEF)

    private fun recompute() {
        val newOwner = when {
            toyBound -> Owner.TOY
            masterOn() && glyphLink.isSupported -> Owner.DIRECT
            previewActive -> Owner.PREVIEW
            else -> Owner.NONE
        }
        val wasRunning = owner != Owner.NONE
        val shouldRun = newOwner != Owner.NONE
        if (newOwner != owner) {
            DebugLog.i(
                C,
                "owner $owner -> $newOwner (toyBound=$toyBound master=${masterOn()} " +
                    "preview=$previewActive supported=${glyphLink.isSupported})",
            )
        }
        val changed = newOwner != owner
        owner = newOwner
        // Still running but under a new owner (Nothing rebound the toy): put our frame back now.
        if (shouldRun && wasRunning && changed) scheduler.run { screenManager.repaint() }
        if (shouldRun && !wasRunning) {
            if (lease == null) lease = glyphLink.acquire("session")
            scheduler.run { screenManager.startSession() }
            onSessionChanged(true)
        } else if (!shouldRun && wasRunning) {
            scheduler.run { screenManager.stopSession() }
            lease?.release()
            lease = null
            onSessionChanged(false)
        }
    }

    private companion object {
        const val C = "Arbiter"
        /** Nothing's own animations last up to about 3.8 s (battery 3.2 s, Flip to Glyph 1.5 s). */
        const val YIELD_MS = 4_500L
    }
}
