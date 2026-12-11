package app.couchtv.launcher.home

import android.annotation.SuppressLint
import android.graphics.*
import android.os.Build
import android.view.View

/**
 * The live glass: what is behind the dock and the cards (the scene with its clock, a show's artwork,
 * the date, the falling snow) drawn at a quarter of the screen and blurred by the graphics chip, so
 * what moves behind the glass moves in it. Every glass piece draws this one picture.
 *
 * It sits in the home between the snow and the cards, shows nothing itself, and draws its picture
 * again in any frame in which something beneath has changed (nothing moving: no work). Android
 * throws an app's prepared drawings away whenever its screen is left; being part of this view's own
 * drawing, the picture is made again with it on the way back (made once and kept, it came back
 * empty: clear glass). While there is none, the pieces use the frosted pictures made once per scene, as before (Glass.Face). The rain
 * itself is not seen in it: its own page cannot be drawn twice.
 */
@SuppressLint("ViewConstructor")
class LiveGlass(private val home: HomeActivity) : View(home) {
    private val w = Ui.width / 4; private val h = Ui.height / 4
    // what changes seldom (the scene, the date, a show's artwork), and over it the snow, blurred
    private val base = RenderNode("glass-scene").apply { setPosition(0, 0, w, h) }
    private val picture = RenderNode("glass-live").apply { setPosition(0, 0, w, h); setUseCompositingLayer(true, null) }
    private var stale = true
    private val mark = Paint().apply { color = 0x01000000 }
    /** Home settings, "Live glass". */
    var wanted = false
        set(v) { if (v != field) { field = v; changed(); Glass.changed() } }
    val ready get() = wanted && picture.hasDisplayList()
    private var missedAt = 0L
    /** A piece had to draw itself with the frosted picture: this one again, and the pieces with it,
     *  in a moment, so that none keeps the other glass (looking like an older home) for long. */
    fun missed() {
        val now = android.os.SystemClock.uptimeMillis()
        if (!wanted || now - missedAt < 100) return
        missedAt = now
        android.util.Log.i("LiveGlass", "not ready: frosted for now (shown=$isShown, size=${width}x$height)")
        postDelayed({ changed(); Glass.changed() }, 32)
    }

    init {
        isFocusable = false
        if (Build.VERSION.SDK_INT >= 31) {
            // as Glass.finish blurs and saturates: about 10 px on screen, 150%
            val sat = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.5f) })
            picture.setRenderEffect(RenderEffect.createChainEffect(RenderEffect.createColorFilterEffect(sat),
                RenderEffect.createBlurEffect(3.4f, 3.4f, Shader.TileMode.CLAMP)))
        }
    }
    /** Something beneath has changed (the scene, the date, a show's artwork). */
    fun changed() { stale = true; invalidate() }
    /** Only the snow has moved. */
    fun snowed() { if (wanted) invalidate() }

    override fun onDraw(c: Canvas) {
        if (!wanted || !c.isHardwareAccelerated) return
        if (stale || !base.hasDisplayList()) {
            stale = false
            val b = base.beginRecording(w, h)
            try {
                b.drawColor(Color.BLACK); b.scale(w.toFloat() / Ui.width, h.toFloat() / Ui.height)
                under(b, home.scene) { home.scene.paintInto(b) }
                under(b, home.topShelf) { home.topShelf.paintInto(b) }
                under(b, home.date) { home.date.paintInto(b) }
            } finally { base.endRecording() }
        }
        val p = picture.beginRecording(w, h)
        try {
            p.drawRenderNode(base)
            if (home.snow.visibility == VISIBLE) { p.scale(w.toFloat() / Ui.width, h.toFloat() / Ui.height); home.snow.paintGlass(p) }
        } finally { picture.endRecording() }
        // all but nothing, so that this view counts as drawn and the whole screen as changed with it:
        // each piece of glass takes on the new picture without being drawn again itself
        c.drawRect(0f, 0f, 1f, 1f, mark)
    }
    private inline fun under(c: Canvas, v: View, draw: () -> Unit) {
        if (v.visibility != VISIBLE || v.alpha <= 0f) return
        val n = c.save()
        c.translate(v.left + v.translationX, v.top + v.translationY)
        c.scale(v.scaleX, v.scaleY, v.pivotX, v.pivotY)
        if (v.alpha < 1f) c.saveLayerAlpha(0f, 0f, v.width.toFloat(), v.height.toFloat(), (255 * v.alpha).toInt())
        draw(); c.restoreToCount(n)
    }
    /** The picture, lined up with the screen, on a canvas whose origin is the screen's. */
    fun drawOn(c: Canvas) { c.scale(Ui.width.toFloat() / w, Ui.height.toFloat() / h); c.drawRenderNode(picture) }
}
