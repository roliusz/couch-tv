package app.couchtv.launcher.home

import android.annotation.SuppressLint
import android.graphics.*
import android.view.View

/**
 * The live glass of what opens over the home (the sidebar, a home card's panel, Home settings): the
 * whole home beneath (the scene, the snow, the cards, the dock, the corners) at a quarter of the
 * screen, blurred by the graphics chip, as LiveGlass does for the dock and the cards. The home's
 * pieces are not drawn a second time: each one's own drawing, as the screen has it, is used again.
 *
 * It sits just beneath what it serves, and draws a picture again in any frame in which anything on
 * the home changes while that one is open (ShadowFrame.onBelow); closed, it costs nothing.
 */
@SuppressLint("ViewConstructor")
class LiveBehind(private val home: HomeActivity) : View(home) {
    private val w = Ui.width / 4; private val h = Ui.height / 4
    private val mark = Paint().apply { color = 0x01000000 }

    inner class Picture(name: String, blur: Float, sat: Float, bright: Float, private val over: () -> View?) {
        private val node = RenderNode(name).apply { setPosition(0, 0, w, h); setUseCompositingLayer(true, null) }
        val open get() = over()?.visibility == VISIBLE
        val ready get() = wanted && node.hasDisplayList()
        private var missedAt = 0L
        private val effect = GlassEffect(node, blur, sat, bright)
        fun record() {
            val c = node.beginRecording(w, h)
            try {
                home.liveGlass.paint(c)   // the scene and the snow
                for (v in above()) if (v.visibility == VISIBLE && v.alpha > 0f) home.root.drawAgain(c, v)
            } finally { node.endRecording() }
            effect.renew()
        }
        /** The picture, lined up with the screen, on a canvas whose origin is the screen's. */
        fun drawOn(c: Canvas) { c.scale(Ui.width.toFloat() / w, Ui.height.toFloat() / h); c.drawRenderNode(node) }
        /** It was not there when asked for: again in a moment. */
        fun missed() {
            val now = android.os.SystemClock.uptimeMillis()
            if (!wanted || !open || now - missedAt < 100) return
            missedAt = now
            android.util.Log.i("LiveGlass", "behind not ready")
            postDelayed({ invalidate(); over()?.invalidate() }, 32)
        }
    }
    // blurred, saturated and dimmed as the still pictures were (Glass.finish, HomeActivity.grab)
    val side = Picture("glass-side", 3.4f, 1.5f, 1f) { home.side }
    val panel = Picture("glass-panel", 5.1f, 1.2f, 0.9f) { home.panel }
    val settings = Picture("glass-settings", 8.6f, 1.4f, 1f) { home.settingsView }
    private val all = listOf(side, panel, settings)
    val wanted get() = home.liveGlass.wanted

    init { isFocusable = false }
    private fun above() = listOf<View>(home.shelf, home.dock, home.tab, home.vpn, home.np, home.battery, home.npWide, home.glow)
    /** Something on the home changed. */
    fun below(child: View) { if (child !== this && wanted && all.any { it.open }) invalidate() }

    override fun onDraw(c: Canvas) {
        if (!wanted || !c.isHardwareAccelerated) return
        var any = false
        for (p in all) if (p.open) { p.record(); any = true }
        if (any) c.drawRect(0f, 0f, 1f, 1f, mark)   // (as LiveGlass: counts as drawn)
    }
}
