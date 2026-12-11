package app.couchtv.launcher.home

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.View

/** Rounded to a tenth, without a trailing ".0" (21.5°, 22°). */
fun deg(v: Double) = (Math.round(v * 10) / 10.0).let { if (it == Math.floor(it)) it.toInt().toString() else it.toString() } + "°"

/**
 * The home cards' panels (homecards.css .hpanel): the lights and the living room's scenes, the
 * climate, the week's weather. A list on the left, one big number on the right.
 */
@SuppressLint("ViewConstructor")
class HomePanel(ctx: Context, private val home: HomeActivity) : View(ctx) {
    private var kind: String? = null
    private var i = 0
    private var shown = 0f
    private val fade = Spring(0f, 0.002f) { shown = it; alpha = it; visibility = if (it <= 0.001f) INVISIBLE else VISIBLE; invalidate() }
    private val face = Glass.Face()
    private val h2 = Ui.paint(Ui.interBold, 3f)
    private val row = Ui.paint(Ui.inter, 1.625f)
    private val sub = Ui.paint(Ui.interBold, 1.1875f, 0x8CFFFFFF.toInt())
    private val name = Ui.paint(Ui.interBold, 1.75f, 0xB8FFFFFF.toInt())
    private val big = Ui.paint(Ui.antonio, 11f)
    private val line = Ui.paint(Ui.inter, 1.625f, 0xB8FFFFFF.toInt())
    private val hint = Ui.paint(Ui.inter, 1.375f, 0x99FFFFFF.toInt()).apply { textAlign = Paint.Align.CENTER }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private var climateSend: Runnable? = null
    private var shadeSend: Runnable? = null
    init { visibility = INVISIBLE; fade.snap(0f) }

    private var backdrop: Bitmap? = null
    fun open(k: String) {
        home.zone = "hpanel"
        fun go(b: Bitmap?) { backdrop = b; kind = k; i = 0
            // one thing playing: straight to its controls (play/pause chosen); several: the list first
            controlling = k == "media" && home.players.size == 1; ci = 1
            fade.to(1f, 0.3f); invalidate(); if (k == "media") { home.askPlaying(); post(tick) } else home.askRoom() }
        if (home.behind.wanted) go(null) else home.grab(Ui.r(1.5f), 1.2f, 0.9f) { go(it) }
    }
    /** Back: from one player's controls to the list of them, else closed. */
    fun back() { if (kind == "media" && controlling && home.players.size > 1) { controlling = false; invalidate() } else close() }
    fun close() { kind = null; removeCallbacks(tick); home.zone = "shelf"; fade.to(0f, 0.3f); home.paint() }
    // ---- Now Playing ----
    private var controlling = false
    private var ci = 1   // previous, play/pause, next
    private val art = HashMap<String, Bitmap?>()
    private val artP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tick = object : Runnable { override fun run() {
        if (kind != "media") return
        home.players.forEach { if (it.state == "playing") it.position += 1.0 }
        invalidate(); postDelayed(this, 1000)
    } }
    private fun artFor(p: Ha.Playing): Bitmap? {
        val u = p.picture ?: return null
        if (!art.containsKey(u)) { art[u] = null; home.io.execute { val b = Net.bitmap(context, u, 512); post { art[u] = b; invalidate() } } }
        return art[u]
    }
    private fun mmss(s: Double): String { val t = Math.max(0, Math.round(s).toInt()); return "${t / 60}:" + (if (t % 60 < 10) "0" else "") + (t % 60) }
    fun redraw() { if (kind != null) invalidate() }

    fun move(dx: Int, dy: Int) {
        if (kind == "media") {
            val ps = home.players
            if (controlling) { if (dx != 0) { ci = (ci + dx).coerceIn(0, 2); invalidate() } }
            else if (dy != 0 && ps.isNotEmpty()) { i = (i + dy).coerceIn(0, ps.size - 1); invalidate() }
            return
        }
        val r = home.room ?: return
        if (kind == "room") {
            // the lights, then the room's shade, then the scenes
            if (dy != 0) { i = (i + dy).coerceIn(0, r.lights.size + r.covers.size + r.scenes.size - 1); invalidate(); return }
            r.covers.getOrNull(i - r.lights.size)?.takeIf { i >= r.lights.size }?.let { cv -> moveShade(cv, dx); return }
            val l = r.lights.getOrNull(i) ?: return
            if (dx != 0 && l.available) {
                val b = if (l.on) (l.brightness ?: 100) else 0
                val nb = (Math.round((b + dx * 10) / 10.0) * 10).toInt().coerceIn(0, 100)
                setLight(l, nb > 0, if (nb > 0) nb else null)
            }
        } else if (kind == "shade") {
            if (dy != 0) { i = (i + dy).coerceIn(0, r.covers.size - 1); invalidate(); return }
            r.covers.getOrNull(i)?.let { moveShade(it, dx) }
        } else if (kind == "climate" && dx != 0) {
            climateStep(r, dx)
        }
    }
    private fun moveShade(cv: Ha.Cover, dx: Int) {
            if (dx != 0 && cv.available) {
                // 10% a press; several presses send one change
                val p = (((cv.position ?: if (cv.state == "closed") 0 else 100) + dx * 10) / 10 * 10).coerceIn(0, 100)
                cv.position = p; cv.state = if (p > 0) "open" else "closed"
                invalidate(); home.shelf.invalidateGlass()
                shadeSend?.let { removeCallbacks(it) }
                shadeSend = Runnable { home.ha.cover(cv.id, position = p) { home.askRoom() } }.also { postDelayed(it, 700) }
            }
    }
    private fun climateStep(r: Ha.Room, dx: Int) {
            val cl = r.climate ?: return
            if (cl.mode == "off" || cl.target == null) return
            val st = if (cl.step > 0) cl.step else 0.5
            cl.target = (Math.round((cl.target!! + dx * st) / st) * st).coerceIn(cl.min, cl.max)
            invalidate(); home.shelf.invalidateGlass()
            climateSend?.let { removeCallbacks(it) }
            climateSend = Runnable { home.ha.climate(target = cl.target) { home.askRoom() } }.also { postDelayed(it, 700) }   // several presses send one change
    }
    private fun toggleShade(cv: Ha.Cover) {
        if (!cv.available) return
        val open = (cv.position ?: if (cv.state == "closed") 0 else 100) < 50
        cv.position = if (open) 100 else 0; cv.state = if (open) "opening" else "closing"
        invalidate(); home.shelf.invalidateGlass()
        home.ha.cover(cv.id, open = open) { home.askRoom() }
    }
    private fun setLight(l: Ha.Light, on: Boolean, pct: Int?) {
        l.on = on; if (pct != null) l.brightness = pct
        invalidate(); home.shelf.invalidateGlass()
        home.ha.light(l.id, on, pct) { home.askRoom() }
    }
    fun ok() {
        if (kind == "media") {
            val ps = home.players
            val p = ps.getOrNull(if (ps.size == 1) 0 else i) ?: return
            if (!controlling) { controlling = true; ci = 1; invalidate(); return }
            val what = listOf("prev", "play", "next")[ci]
            home.ha.player(p.entity, what, p.state, p.listed)
            if (what == "play") home.players = ps.map { if (it === p) it.copy(state = if (it.state == "playing") "paused" else "playing") else it }
            invalidate(); home.shelf.invalidateGlass()
            postDelayed({ home.askPlaying() }, 1200)
            return
        }
        val r = home.room ?: return
        if (kind == "room") {
            if (i >= r.lights.size && i < r.lights.size + r.covers.size) { toggleShade(r.covers[i - r.lights.size]); return }
            if (i >= r.lights.size) {
                val sc = r.scenes.getOrNull(i - r.lights.size - r.covers.size) ?: return
                home.ha.run(sc.first) { }; home.toast.show(sc.second); postDelayed({ home.askRoom() }, 2500)
                return
            }
            val l = r.lights[i]; if (l.available) setLight(l, !l.on, null)
        } else if (kind == "shade") {
            r.covers.getOrNull(i)?.let { toggleShade(it) }
        } else if (kind == "climate") {
            val cl = r.climate ?: return
            val on = cl.mode == "off"
            cl.mode = if (on) "heat" else "off"; if (!on) cl.action = "off"
            invalidate(); home.shelf.invalidateGlass()
            home.ha.climate(on = on) { home.askRoom() }
        }
    }

    override fun onDraw(c: Canvas) {
        val k = kind ?: return
        val w = width.toFloat(); val h = height.toFloat()
        face.draw(c, w, h, 0f, 0f, 0f, 0xB30A0A0E.toInt(), backdrop = backdrop, behind = home.behind.panel)
        val x0 = Ui.r(7.5f); val y0 = Ui.r(6f); val mainX = x0 + Ui.r(26f + 5f)
        c.drawText(L.t(when (k) { "room" -> if (home.room?.covers?.isNotEmpty() == true) "hc_lights_shade" else "hc_lights"; "climate" -> "hc_climate"; "media" -> "hc_media"; "shade" -> "hc_shade"; else -> "hc_weather" }), x0, y0 + Ui.r(2.7f), h2)
        val r = home.room
        var hintText = ""
        when (k) {
            "room" -> if (r != null) {
                var y = y0 + Ui.r(5.5f)
                val nl = r.lights.size; val nc = r.covers.size
                val at = i.coerceIn(0, nl + nc + r.scenes.size - 1)
                r.lights.forEachIndexed { n, l -> y = listRow(c, x0, y, l.name, n == at, l.on) }
                r.covers.forEachIndexed { n, cv -> y = listRow(c, x0, y, cv.name, nl + n == at, (cv.position ?: if (cv.state == "closed") 0 else 100) > 0) }
                if (r.scenes.isNotEmpty()) { y += Ui.r(1.5f); c.drawText(L.t("hc_scenes"), x0 + Ui.r(1.25f), y + Ui.r(1.2f), sub); y += Ui.r(2.125f) }
                r.scenes.forEachIndexed { n, s -> y = listRow(c, x0, y, s.second, nl + nc + n == at, true) }
                val l = r.lights.getOrNull(at)
                val cvAt = if (at >= nl) r.covers.getOrNull(at - nl) else null
                if (cvAt != null) {
                    val pos = cvAt.position ?: if (cvAt.state == "closed") 0 else 100
                    ctl(c, mainX, y0, cvAt.name, if (cvAt.position != null) "$pos%" else coverWords(cvAt), pos / 100f, coverWords(cvAt), cvAt.available && pos > 0, 0xFFFFE0A3.toInt())
                    hintText = L.t("hc_shade_hint")
                } else if (l != null) {
                    val b = if (l.on) (l.brightness ?: 100) else 0
                    if (!l.available) ctl(c, mainX, y0, l.name, "–", 0f, L.t("hc_na"), false, 0)
                    else ctl(c, mainX, y0, l.name, if (l.on) "$b%" else L.t("hc_off"), b / 100f, if (l.on) L.t("hc_on") else L.t("hc_off"), l.on, 0xFFFFC074.toInt())
                    hintText = L.t("hc_room_hint")
                } else {
                    ctl(c, mainX, y0, L.t("hc_scenes"), r.scenes[at - nl - nc].second, -1f, L.t("hc_scene_run"), true, 0, small = true)
                    hintText = L.t("hc_scene_hint")
                }
            }
            "shade" -> if (r != null && r.covers.isNotEmpty()) {
                val at = i.coerceIn(0, r.covers.size - 1)
                if (r.covers.size > 1) { var y = y0 + Ui.r(5.5f); r.covers.forEachIndexed { n, cv -> y = listRow(c, x0, y, cv.name, n == at, (cv.position ?: 0) > 0 || cv.state == "open") } }
                val cv = r.covers[at]
                val pos = cv.position ?: if (cv.state == "closed") 0 else 100
                ctl(c, if (r.covers.size > 1) mainX else x0, y0, cv.name, if (cv.position != null) "$pos%" else home.shelf.shadeWords(cv), pos / 100f,
                    home.shelf.shadeWords(cv), cv.available && pos > 0, 0xFFFFE0A3.toInt())
                hintText = L.t("hc_shade_hint")
            }
            "media" -> {
                val ps = home.players
                if (ps.isEmpty()) { c.drawText(L.t("hc_off"), x0 + Ui.r(1.25f), y0 + Ui.r(8f), line) }
                else {
                    val single = ps.size == 1
                    val at = if (single) 0 else i.coerceIn(0, ps.size - 1)
                    if (!single) {   // everything playing, the chosen one lit
                        var y = y0 + Ui.r(5.5f)
                        ps.forEachIndexed { n, p -> y = listRow(c, x0, y, p.speaker, n == at && !controlling, p.state == "playing") }
                    }
                    drawPlayer(c, ps[at], if (single) x0 else mainX, y0 + Ui.r(5.5f), w)
                    hintText = L.t(if (controlling) "hc_media_hint" else "hc_media_list_hint")
                }
            }
            "climate" -> r?.climate?.let { cl ->
                val on = cl.mode != "off"; val heat = cl.action == "heating" || cl.mode == "heat"
                val fr = cl.target?.let { ((it - cl.min) / maxOf(1.0, cl.max - cl.min)).toFloat() } ?: 0f
                ctl(c, mainX, y0, r.label.ifEmpty { cl.name }, cl.target?.let { deg(it) } ?: "–", fr,
                    (cl.current?.let { L.t("hc_now", "t" to deg(it)) + " · " } ?: "") + home.shelf.climateWords(cl), on, if (heat) 0xFFFFC074.toInt() else 0xFF7CC4FF.toInt())
                hintText = L.t("hc_climate_hint")
            }
            else -> home.weather?.let { wx ->
                var y = y0 + Ui.r(0.75f)
                val cols = floatArrayOf(7f, 2.5f, 0f, 5f, 5f, 4.5f); val wMain = minOf(Ui.r(60f), w - mainX - x0)
                wx.days.forEachIndexed { n, d ->
                    val base = y + Ui.r(2.1f)
                    line.color = Color.WHITE; c.drawText(home.shelf.dayName(d.date, n), mainX, base, line)
                    Icons.weather(d.code, true).draw(c, mainX + Ui.r(8f), base - Ui.r(1.75f), Ui.r(2.125f), Color.WHITE, 1.6f)
                    line.color = 0xB8FFFFFF.toInt(); c.drawText(Ui.fit(line, Weather.words(d.code), wMain - Ui.r(31f)), mainX + Ui.r(11.5f), base, line)
                    line.textAlign = Paint.Align.RIGHT
                    line.color = 0xFF7CC4FF.toInt(); d.rain?.let { c.drawText("$it%", mainX + wMain - Ui.r(10.5f), base, line) }
                    line.color = Color.WHITE; c.drawText(home.tempText(d.hi), mainX + wMain - Ui.r(5f), base, line)
                    line.color = 0x8CFFFFFF.toInt(); c.drawText(home.tempText(d.lo), mainX + wMain, base, line)
                    line.textAlign = Paint.Align.LEFT
                    y += Ui.r(3.9f)
                    if (n < wx.days.size - 1) { fill.color = 0x1FFFFFFF; c.drawRect(mainX, y - Ui.r(0.0625f), mainX + wMain, y, fill) }
                }
                hintText = L.t("hc_back_hint")
                if (cols.isEmpty()) return
            }
        }
        c.drawText(hintText, w / 2, h - Ui.r(3f), hint)
    }
    /** One player: its artwork, where, the song and artist, how far in, and its three controls. */
    private val pWhere = Ui.paint(Ui.interBold, 1.375f, 0x99FFFFFF.toInt())
    private val pTitle = Ui.paint(Ui.interBold, 3f)
    private val pArtist = Ui.paint(Ui.inter, 2f, 0xB8FFFFFF.toInt())
    private val pTime = Ui.paint(Ui.inter, 1.25f, 0x99FFFFFF.toInt())
    private fun drawPlayer(c: Canvas, p: Ha.Playing, x: Float, y: Float, w: Float) {
        val a = Ui.r(22f)
        val n = c.save(); c.clipPath(Path().apply { addRoundRect(x, y, x + a, y + a, Ui.r(1.5f), Ui.r(1.5f), Path.Direction.CW) })
        val b = artFor(p)
        if (b != null) c.drawBitmap(b, null, RectF(x, y, x + a, y + a), artP)
        else { fill.color = 0x24FFFFFF; c.drawRect(x, y, x + a, y + a, fill); Icons.npNote.draw(c, x + a / 2 - Ui.r(3f), y + a / 2 - Ui.r(3f), Ui.r(6f), 0xB3FFFFFF.toInt(), 1.5f) }
        c.restoreToCount(n)
        val tx = x + a + Ui.r(3f); val tw = minOf(w - tx - Ui.r(7.5f), Ui.r(60f))
        var ty = y + Ui.r(2.5f)
        c.drawText(Ui.fit(pWhere, L.t("playing_on", "name" to p.speaker), tw), tx, ty, pWhere); ty += Ui.r(4f)
        c.drawText(Ui.fit(pTitle, p.title.ifEmpty { p.speaker }, tw), tx, ty, pTitle); ty += Ui.r(3.25f)
        if (p.artist.isNotEmpty()) c.drawText(Ui.fit(pArtist, p.artist, tw), tx, ty, pArtist)
        ty += Ui.r(3.75f)
        // how far in
        val pos = p.position.coerceAtMost(if (p.duration > 0) p.duration else Double.MAX_VALUE)
        if (p.duration > 0) {
            fill.color = 0x38FFFFFF; c.drawRoundRect(tx, ty, tx + tw, ty + Ui.r(0.5f), Ui.r(0.25f), Ui.r(0.25f), fill)
            fill.color = 0xD9FFFFFF.toInt(); c.drawRoundRect(tx, ty, tx + tw * (pos / p.duration).toFloat().coerceIn(0f, 1f), ty + Ui.r(0.5f), Ui.r(0.25f), Ui.r(0.25f), fill)
            c.drawText(mmss(pos), tx, ty + Ui.r(2.25f), pTime)
            pTime.textAlign = Paint.Align.RIGHT; c.drawText("−" + mmss(p.duration - pos), tx + tw, ty + Ui.r(2.25f), pTime); pTime.textAlign = Paint.Align.LEFT
        }
        // the controls: focused, a white circle with a dark symbol (only once this player is chosen)
        val cy = ty + Ui.r(7f)
        val icons = listOf(Icons.npPrev, if (p.state == "playing") Icons.npPause else Icons.npPlay, Icons.npNext)
        for (k in 0..2) {
            val cx = tx + tw / 2 + (k - 1) * Ui.r(8f)
            val f = controlling && k == ci
            if (f) { fill.color = Color.WHITE; c.drawCircle(cx, cy, Ui.r(2.75f), fill) }
            val ink = if (f) 0xFF111111.toInt() else if (controlling) Color.WHITE else 0x80FFFFFF.toInt()
            if (k == 1) icons[k].draw(c, cx - Ui.r(1.625f), cy - Ui.r(1.625f), Ui.r(3.25f), ink) else icons[k].draw(c, cx - Ui.r(1.75f), cy - Ui.r(1.75f), Ui.r(3.5f), ink)
        }
    }
    private fun listRow(c: Canvas, x: Float, y: Float, text: String, focus: Boolean, lit: Boolean): Float {
        val hh = Ui.r(3.875f)
        if (focus) { fill.color = 0xEBFFFFFF.toInt(); c.drawRoundRect(x, y, x + Ui.r(26f), y + hh, Ui.r(1f), Ui.r(1f), fill) }
        row.color = if (focus) 0xFF111111.toInt() else if (lit) Color.WHITE else 0xB8FFFFFF.toInt()
        row.typeface = if (focus) Ui.interBold else Ui.inter
        c.drawText(Ui.fit(row, text, Ui.r(23.5f)), x + Ui.r(1.25f), y + hh / 2 + row.textSize * 0.36f, row)
        return y + hh + Ui.r(0.375f)
    }
    private fun ctl(c: Canvas, x: Float, y: Float, n: String, value: String, frac: Float, s: String, on: Boolean, colour: Int, small: Boolean = false) {
        val wBar = Ui.r(44f)
        c.drawText(n, x, y + Ui.r(2.2f), name)
        big.textSize = Ui.r(if (small) 6f else 11f); big.color = if (on) Color.WHITE else 0x8CFFFFFF.toInt()
        val bTop = y + Ui.r(2.75f) + Ui.r(0.5f)
        val fm = big.fontMetrics
        c.drawText(value, x, bTop - fm.ascent * 0.92f, big)
        var yy = bTop + big.textSize * 1.0f
        if (frac >= 0f) {
            yy += Ui.r(2f)
            fill.color = 0x29FFFFFF; c.drawRoundRect(x, yy, x + wBar, yy + Ui.r(0.25f), Ui.r(0.125f), Ui.r(0.125f), fill)
            fill.color = if (on && colour != 0) colour else 0x8CFFFFFF.toInt()
            c.drawRoundRect(x, yy, x + wBar * frac.coerceIn(0f, 1f), yy + Ui.r(0.25f), Ui.r(0.125f), Ui.r(0.125f), fill)
            yy += Ui.r(0.25f + 1.5f)
        } else yy += Ui.r(1.5f)
        c.drawText(s, x, yy + Ui.r(1.7f), line)
    }
}

/**
 * Now Playing (nowplaying.css): music from Home Assistant, top right, laid out like the iOS lock
 * screen player. Only previous, play/pause and next take focus.
 */
@SuppressLint("ViewConstructor")
class NowPlayingCard(ctx: Context, private val home: HomeActivity) : View(ctx) {
    // retired: the Now Playing card in the Living Room row (and its panel) took its place
    val on get() = false
    private var npi = 1
    private var from = "grid"
    private val face = Glass.Face()
    private val where = Ui.paint(Ui.inter, 1.125f, 0x8CFFFFFF.toInt())
    private val title = Ui.paint(Ui.interBold, 1.75f)
    private val artist = Ui.paint(Ui.inter, 1.625f, 0x8CFFFFFF.toInt())
    private val time = Ui.paint(Ui.inter, 1.25f, 0x8CFFFFFF.toInt())
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val artP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var art: Bitmap? = null
    private var artFor: String? = null
    private var shown = 0f
    private val appear = Spring(0f, 0.002f) {
        shown = it
        // resting: the card stays off the top (the wide bar shows the song); a new song changes only what is on it
        if (!home.idle) { alpha = it; translationY = -Ui.r(0.75f) * (1 - it); val s = 0.97f + 0.03f * it; scaleX = s; scaleY = s }
        visibility = if (it <= 0.001f) INVISIBLE else VISIBLE; (parent as? View)?.invalidate() }
    private val focusS = FloatArray(3)
    private val springs = Array(3) { k -> Spring(0f) { focusS[k] = it; invalidate() } }
    private var level = 0f
    private val ticker = object : Runnable { override fun run() { home.playing?.let { if (it.state == "playing") { it.position += 1.0; invalidate() } }; postDelayed(this, 1000) } }
    init { visibility = INVISIBLE; appear.snap(0f); pivotX = Ui.r(30f); pivotY = 0f; post(ticker) }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(Ui.ri(30f), Ui.ri(15.5f))

    fun update() {
        val p = home.playing
        appear.to(0f, 0.42f)
        val pic = p?.picture
        if (pic != artFor) { artFor = pic; art = null; if (pic != null) home.io.execute { val b = Net.bitmap(context, pic, 256); post { if (artFor == pic) { art = b; invalidate() } } } }
        invalidate()
    }
    fun paint() { for (k in 0..2) springs[k].to(if (home.zone == "np" && k == npi) 1f else 0f, if (home.zone == "np" && k == npi) Motion.FOCUS else Motion.UNFOCUS) }
    fun enter(z: String) { from = z; home.tabFrom = z; home.zone = "np"; npi = 1; home.paint() }
    fun leave() { home.zone = if (from == "tab") "tab" else if (from == "np") "grid" else from; home.paint() }
    fun move(dx: Int, dy: Int) {
        if (dy > 0) { leave(); return }
        if (dx < 0 && npi == 0) { home.zone = "tab"; home.paint(); return }
        if (dx != 0) { npi = (npi + dx).coerceIn(0, 2); paint() }
    }
    fun act(what: String = listOf("prev", "play", "next")[npi]) {
        val p = home.playing ?: return
        home.ha.player(p.entity, what)
        if (what == "play") { home.playing = p.copy(state = if (p.state == "playing") "paused" else "playing") }
        invalidate()
        postDelayed({ home.askPlaying() }, 1200)
    }

    override fun onDraw(c: Canvas) {
        val p = home.playing ?: return
        val w = width.toFloat(); val h = height.toFloat()
        val light = home.onLight(this)
        val ink = if (light) 0xFF1D1D1F.toInt() else Color.WHITE
        val ink2 = if (light) 0x80000000.toInt() else 0x8CFFFFFF.toInt()
        title.color = ink; artist.color = ink2; where.color = ink2; time.color = ink2
        val loc = Glass.settled(this)
        face.draw(c, w, h, Ui.r(2.25f), loc[0].toFloat(), loc[1].toFloat(), if (light) Glass.WASH_LIGHT else Glass.WASH)
        val pad = Ui.r(1.25f); val a = Ui.r(5.5f)
        // artwork
        val n = c.save(); c.clipPath(Path().apply { addRoundRect(pad, pad, pad + a, pad + a, Ui.r(1f), Ui.r(1f), Path.Direction.CW) })
        val ar = art
        if (ar != null) c.drawBitmap(ar, null, RectF(pad, pad, pad + a, pad + a), artP)
        else { fill.color = 0x24FFFFFF; c.drawRect(pad, pad, pad + a, pad + a, fill); Icons.npNote.draw(c, pad + a / 2 - Ui.r(1.125f), pad + a / 2 - Ui.r(1.125f), Ui.r(2.25f), 0xD9FFFFFF.toInt(), 1.6f) }
        c.restoreToCount(n)
        // the words
        // the words stop short of the level meter, and sit centred on the artwork as one block
        val tx = pad + a + Ui.r(1.125f); val tw = w - tx - pad - Ui.r(0.25f + 5 * 0.375f + 1f)
        val hasWhere = p.speaker.isNotEmpty()
        val block = (if (hasWhere) Ui.r(1.35f) else 0f) + Ui.r(2.1f) + Ui.r(1.95f)
        var y = pad + a / 2 - block / 2
        if (hasWhere) { c.drawText(Ui.fit(where, L.t("playing_on", "name" to p.speaker), tw), tx, y + Ui.r(1.05f), where); y += Ui.r(1.35f) }
        c.drawText(Ui.fit(title, p.title, tw), tx, y + Ui.r(1.65f), title); y += Ui.r(2.1f)
        c.drawText(Ui.fit(artist, p.artist, tw), tx, y + Ui.r(1.5f), artist)
        // the level meter (nowplaying.css): each bar on its own slow beat
        Level.draw(c, w - pad - Ui.r(0.25f) + Ui.r(0.1875f) - Ui.r(0.375f), pad + a / 2, p.state == "playing", if (light) 0x80000000.toInt() else 0x99FFFFFF.toInt(), fill)
        if (Level.moves(p.state == "playing")) postInvalidateDelayed(40)
        // time
        val ty = pad + a + Ui.r(1.375f)
        val pos = p.position.coerceAtMost(if (p.duration > 0) p.duration else Double.MAX_VALUE)
        c.drawText(mmss(pos), pad, ty + Ui.r(1.1f), time)
        time.textAlign = Paint.Align.RIGHT
        if (p.duration > 0) c.drawText("−" + mmss(p.duration - pos), w - pad, ty + Ui.r(1.1f), time)
        time.textAlign = Paint.Align.LEFT
        val bx0 = pad + Ui.r(4.25f); val bx1 = w - pad - Ui.r(4.25f); val by = ty + Ui.r(0.5f)
        fill.color = if (light) 0x26000000 else 0x38FFFFFF; c.drawRoundRect(bx0, by, bx1, by + Ui.r(0.5f), Ui.r(0.5f), Ui.r(0.5f), fill)
        fill.color = if (light) 0xB3000000.toInt() else 0xC7FFFFFF.toInt(); val frac = if (p.duration > 0) (pos / p.duration).toFloat().coerceIn(0f, 1f) else 0f
        c.drawRoundRect(bx0, by, bx0 + (bx1 - bx0) * frac, by + Ui.r(0.5f), Ui.r(0.5f), Ui.r(0.5f), fill)
        // the controls
        val cy = ty + Ui.r(1.5f + 0.5f + 2.25f)
        val icons = listOf(Icons.npPrev, if (p.state == "playing") Icons.npPause else Icons.npPlay, Icons.npNext)
        for (k in 0..2) {
            val cx = w / 2 + (k - 1) * Ui.r(4.5f + 2.5f)
            val f = focusS[k]
            // focused: a white circle with a dark symbol; over a light sky, a dark circle with a white one
            if (f > 0.01f) { fill.color = Ui.alpha(if (light) 0xFF1D1D1F.toInt() else Color.WHITE, f); val r = Ui.r(2.25f) * (1 + 0.08f * f); c.drawCircle(cx, cy, r, fill) }
            val ink = Ui.mix(if (light) 0xFF1D1D1F.toInt() else Color.WHITE, if (light) Color.WHITE else 0xFF111111.toInt(), f)
            if (k == 1) icons[k].draw(c, cx - Ui.r(1.375f), cy - Ui.r(1.375f), Ui.r(2.75f), ink) else icons[k].draw(c, cx - Ui.r(1.5f), cy - Ui.r(1.5f), Ui.r(3f), ink)
        }
        Icons.npRoute.draw(c, w - pad - Ui.r(0.5f) - Ui.r(2.125f), cy - Ui.r(1.0625f), Ui.r(2.125f), if (light) 0x99000000.toInt() else 0x99FFFFFF.toInt(), 1.8f)
    }
    private fun mmss(s: Double): String { val t = Math.max(0, Math.round(s).toInt()); return "${t / 60}:" + (if (t % 60 < 10) "0" else "") + (t % 60) }
}
