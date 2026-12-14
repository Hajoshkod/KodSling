package com.kodsling

import android.graphics.*
import kotlin.math.*

enum class SettingsPage { MENU, SOUND, WORDS, HOLES }

/**
 * Kid-friendly Settings and Sound popups, drawn in real screen pixels on top of the game.
 * Big rounded buttons, emoji icons, bright colours, pop-in animation. No stock Android dialogs.
 * Everything applies instantly. Tap the red X, "Done", or outside the card to close.
 */
class SettingsUi(
    private val voice: () -> Int,
    private val setVoice: (Int) -> Unit,
    private val sfx: () -> Boolean,
    private val setSfx: (Boolean) -> Unit,
    private val mode: () -> Int,
    private val setMode: (Int) -> Unit,
    private val holes: () -> Int,
    private val setHoles: (Int) -> Unit,
    private val user: () -> String,
    private val replay: () -> Unit,
    private val stopSpeech: () -> Unit,
    private val preview: () -> Unit,
    private val onChanged: () -> Unit
) {
    private class Hit(val r: RectF, val act: () -> Unit)

    var active = false
        private set

    private var page = SettingsPage.MENU
    private var phaseT = 0f
    private var time = 0f
    private var k = 1f // unit for the current card (already scaled to fit the screen)
    private val hits = ArrayList<Hit>()
    private val cardRect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val path = Path()

    private val pal = intArrayOf(
        0xFFE53935.toInt(), 0xFF2E7DD1.toInt(), 0xFF43A047.toInt(), 0xFFFB8C00.toInt(), 0xFF8E44C9.toInt()
    )

    init {
        paint.typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
    }

    fun open(p: SettingsPage) {
        page = p
        phaseT = 0f
        active = true
    }

    private fun close() { active = false }

    fun update(dt: Float) {
        if (!active) return
        phaseT += dt
        time += dt
    }

    fun touch(x: Float, y: Float) {
        if (!active || phaseT < .25f) return
        for (i in hits.indices.reversed()) {
            if (hits[i].r.contains(x, y)) { hits[i].act(); return }
        }
        if (!cardRect.contains(x, y)) close()
    }

    // ------------------------------------------------------------------ helpers

    private fun lighten(c: Int, f: Float) = Color.rgb(
        (Color.red(c) + (255 - Color.red(c)) * f).toInt().coerceIn(0, 255),
        (Color.green(c) + (255 - Color.green(c)) * f).toInt().coerceIn(0, 255),
        (Color.blue(c) + (255 - Color.blue(c)) * f).toInt().coerceIn(0, 255)
    )

    private fun darken(c: Int, f: Float) = Color.rgb(
        (Color.red(c) * (1 - f)).toInt().coerceIn(0, 255),
        (Color.green(c) * (1 - f)).toInt().coerceIn(0, 255),
        (Color.blue(c) * (1 - f)).toInt().coerceIn(0, 255)
    )

    private fun easeOutBack(x: Float): Float {
        val t = x.coerceIn(0f, 1f) - 1f
        return 1f + 2.70158f * t * t * t + 1.70158f * t * t
    }

    private fun fill(color: Int, a: Float = 1f) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = (Color.alpha(color) * a).toInt().coerceIn(0, 255)
    }

    private fun stroke(color: Int, width: Float) {
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.color = color
    }

    private fun circ(c: Canvas, x: Float, y: Float, r: Float, color: Int, a: Float = 1f) {
        fill(color, a); c.drawCircle(x, y, r, paint)
    }

    private fun rr(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, color: Int, a: Float = 1f) {
        rect.set(l, t, r, b); fill(color, a); c.drawRoundRect(rect, rad, rad, paint)
    }

    private fun rrStroke(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, color: Int, w: Float) {
        rect.set(l, t, r, b); stroke(color, w); c.drawRoundRect(rect, rad, rad, paint)
    }

    private fun txt(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.CENTER, maxW: Float = 0f) {
        paint.textAlign = align
        paint.textSize = size
        if (maxW > 0f) {
            val m = paint.measureText(s)
            if (m > maxW) paint.textSize = size * maxW / m
        }
        fill(color)
        c.drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    private fun outlined(c: Canvas, s: String, x: Float, y: Float, size: Float, fillColor: Int, outColor: Int, sw: Float) {
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size
        val yy = y - (paint.ascent() + paint.descent()) / 2
        stroke(outColor, sw)
        c.drawText(s, x, yy, paint)
        fill(fillColor)
        c.drawText(s, x, yy, paint)
    }

    private fun hit(l: Float, t: Float, r: Float, b: Float, act: () -> Unit) {
        hits.add(Hit(RectF(l, t, r, b), act))
    }

    private fun button(c: Canvas, l: Float, t: Float, r: Float, b: Float, label: String, color: Int, size: Float, act: () -> Unit) {
        val rad = (b - t) / 2
        rr(c, l, t + 9f * k, r, b + 9f * k, rad, darken(color, .35f))
        rr(c, l, t, r, b, rad, color)
        rr(c, l + 10f * k, t + 8f * k, r - 10f * k, t + (b - t) * .48f, rad * .8f, Color.WHITE, .22f)
        outlined(c, label, (l + r) / 2, (t + b) / 2 - 2f * k, size, Color.WHITE, darken(color, .35f), size * .14f)
        hit(l, t, r, b, act)
    }

    private fun coin(c: Canvas, x: Float, y: Float, r: Float, color: Int, ch: String) {
        circ(c, x + 2f * k, y + 6f * k, r, Color.BLACK, .25f)
        circ(c, x, y, r, darken(color, .3f))
        circ(c, x, y - r * .05f, r * .9f, color)
        circ(c, x, y - r * .03f, r * .62f, darken(color, .25f))
        circ(c, x, y - r * .05f, r * .58f, color)
        txt(c, ch, x, y - r * .03f, r * 1.0f, Color.WHITE)
    }

    private fun hole(c: Canvas, x: Float, y: Float, r: Float) {
        circ(c, x, y, r, 0xFF37474F.toInt())
        circ(c, x, y + r * .08f, r * .82f, 0xFF1B262C.toInt())
        circ(c, x - r * .25f, y - r * .3f, r * .18f, Color.WHITE, .25f)
    }

    private fun radio(c: Canvas, x: Float, y: Float, color: Int, on: Boolean) {
        circ(c, x, y, 24f * k, Color.WHITE)
        stroke(if (on) color else 0xFFB0BEC5.toInt(), 5f * k)
        c.drawCircle(x, y, 24f * k, paint)
        if (on) circ(c, x, y, 13f * k, color)
    }

    /** Option row with a radio dot. */
    private fun optionRow(c: Canvas, l: Float, t: Float, r: Float, b: Float, label: String, on: Boolean, color: Int, act: () -> Unit) {
        val rad = 34f * k
        if (on) {
            rr(c, l, t, r, b, rad, lighten(color, .86f))
            rrStroke(c, l, t, r, b, rad, color, 6f * k)
        } else {
            rr(c, l, t, r, b, rad, 0xFFF5F7FA.toInt())
            rrStroke(c, l, t, r, b, rad, 0xFFE0E6ED.toInt(), 3f * k)
        }
        radio(c, l + 56f * k, (t + b) / 2, color, on)
        txt(c, label, l + 102f * k, (t + b) / 2, 40f * k, 0xFF37474F.toInt(), Paint.Align.LEFT, r - l - 130f * k)
        hit(l, t, r, b, act)
    }

    // ------------------------------------------------------------------ main draw

    fun draw(c: Canvas, w: Float, h: Float) {
        if (!active) return
        hits.clear()

        val u0 = min(w / 1080f, h / 1920f)
        val hu = when (page) {
            SettingsPage.MENU -> 920f
            SettingsPage.SOUND -> 1060f
            SettingsPage.WORDS -> 810f
            SettingsPage.HOLES -> 680f
        }
        val fit = min(1f, min((h - 40f) / ((hu + 130f) * u0), (w - 30f) / (940f * u0)))
        k = u0 * fit

        val cx = w / 2
        val cy = h / 2
        val top = cy - hu * k / 2
        val l = cx - 460f * k
        val r = cx + 460f * k
        val bottom = top + hu * k
        cardRect.set(l, top - 60f * k, r, bottom)

        val col = when (page) {
            SettingsPage.MENU -> 0xFF7E57C2.toInt()
            SettingsPage.SOUND -> 0xFF29B6F6.toInt()
            SettingsPage.WORDS -> 0xFFFF7043.toInt()
            SettingsPage.HOLES -> 0xFF26A69A.toInt()
        }
        val title = when (page) {
            SettingsPage.MENU -> "Settings"
            SettingsPage.SOUND -> "Sound"
            SettingsPage.WORDS -> "Word length"
            SettingsPage.HOLES -> "Holes"
        }

        val a = (phaseT / .25f).coerceIn(0f, 1f)
        fill(0xFF0B1B33.toInt(), .55f * a)
        c.drawRect(0f, 0f, w, h, paint)

        c.save()
        val s = easeOutBack(phaseT / .4f).coerceAtLeast(.01f)
        c.scale(s, s, cx, cy)

        // card
        rr(c, l + 6f * k, top + 16f * k, r + 6f * k, bottom + 16f * k, 60f * k, Color.BLACK, .22f)
        rr(c, l, top, r, bottom, 60f * k, Color.WHITE)
        rrStroke(c, l, top, r, bottom, 60f * k, lighten(col, .5f), 8f * k)

        // ribbon title
        rr(c, cx - 300f * k, top - 52f * k, cx + 300f * k, top + 68f * k, 40f * k, darken(col, .3f))
        rr(c, cx - 300f * k, top - 60f * k, cx + 300f * k, top + 60f * k, 40f * k, col)
        rr(c, cx - 288f * k, top - 52f * k, cx + 288f * k, top - 4f * k, 34f * k, Color.WHITE, .22f)
        outlined(c, title, cx, top, 62f * k, Color.WHITE, darken(col, .35f), 10f * k)

        when (page) {
            SettingsPage.MENU -> drawMenu(c, l, top, r)
            SettingsPage.SOUND -> drawSound(c, l, top, r)
            SettingsPage.WORDS -> drawWords(c, l, top, r)
            SettingsPage.HOLES -> drawHoles(c, l, top, r)
        }

        // close (red X) and back (blue arrow) buttons on the card corners
        val bx = r - 6f * k
        val by = top - 6f * k
        circ(c, bx + 3f * k, by + 8f * k, 46f * k, Color.BLACK, .2f)
        circ(c, bx, by, 46f * k, 0xFFEF5350.toInt())
        circ(c, bx, by - 8f * k, 34f * k, Color.WHITE, .18f)
        stroke(Color.WHITE, 10f * k)
        c.drawLine(bx - 15f * k, by - 15f * k, bx + 15f * k, by + 15f * k, paint)
        c.drawLine(bx + 15f * k, by - 15f * k, bx - 15f * k, by + 15f * k, paint)
        hit(bx - 56f * k, by - 56f * k, bx + 56f * k, by + 56f * k) { close() }

        if (page != SettingsPage.MENU) {
            val ax = l + 6f * k
            circ(c, ax + 3f * k, by + 8f * k, 46f * k, Color.BLACK, .2f)
            circ(c, ax, by, 46f * k, 0xFF42A5F5.toInt())
            circ(c, ax, by - 8f * k, 34f * k, Color.WHITE, .18f)
            stroke(Color.WHITE, 10f * k)
            path.reset()
            path.moveTo(ax + 8f * k, by - 20f * k)
            path.lineTo(ax - 10f * k, by)
            path.lineTo(ax + 8f * k, by + 20f * k)
            c.drawPath(path, paint)
            hit(ax - 56f * k, by - 56f * k, ax + 56f * k, by + 56f * k) { page = SettingsPage.MENU }
        }
        c.restore()
    }

    // ------------------------------------------------------------------ pages

    private fun menuRow(c: Canvas, l: Float, r: Float, t: Float, emoji: String, title: String, sub: String, color: Int, act: () -> Unit) {
        val h = 150f * k
        val b = t + h
        val m = 44f * k
        rr(c, l + m, t, r - m, b, 40f * k, lighten(color, .88f))
        rrStroke(c, l + m, t, r - m, b, 40f * k, lighten(color, .45f), 4f * k)
        val ix = l + m + 22f * k + 52f * k
        circ(c, ix, (t + b) / 2 + 4f * k, 52f * k, darken(color, .3f))
        circ(c, ix, (t + b) / 2, 52f * k, color)
        txt(c, emoji, ix, (t + b) / 2, 54f * k, Color.WHITE)
        txt(c, title, ix + 82f * k, t + h * .36f, 46f * k, 0xFF37474F.toInt(), Paint.Align.LEFT, r - m - ix - 190f * k)
        txt(c, sub, ix + 82f * k, t + h * .70f, 34f * k, 0xFF78909C.toInt(), Paint.Align.LEFT, r - m - ix - 190f * k)
        val chx = r - m - 46f * k
        stroke(darken(color, .1f), 9f * k)
        path.reset()
        path.moveTo(chx - 10f * k, (t + b) / 2 - 24f * k)
        path.lineTo(chx + 14f * k, (t + b) / 2)
        path.lineTo(chx - 10f * k, (t + b) / 2 + 24f * k)
        c.drawPath(path, paint)
        hit(l + m, t, r - m, b, act)
    }

    private fun drawMenu(c: Canvas, l: Float, top: Float, r: Float) {
        txt(c, "👤 ${user()}", (l + r) / 2, top + 112f * k, 38f * k, 0xFF78909C.toInt(), Paint.Align.CENTER, 700f * k)
        val voiceText = when (voice()) { 0 -> "Says the word"; 1 -> "Says the letters"; else -> "Voice off" }
        val soundSub = if (voice() == 2 && !sfx()) "Muted" else if (sfx()) voiceText else "$voiceText • no effects"
        menuRow(c, l, r, top + 160f * k, "🔊", "Sound", soundSub, 0xFF29B6F6.toInt()) { page = SettingsPage.SOUND }
        menuRow(c, l, r, top + 332f * k, "🔤", "Word length", when (mode()) { 0 -> "3 letter words"; 1 -> "5 letter words"; else -> "Mixed words" }, 0xFFFF7043.toInt()) { page = SettingsPage.WORDS }
        menuRow(c, l, r, top + 504f * k, "🕳️", "Holes", if (holes() == 2) "Two holes" else "One hole", 0xFF26A69A.toInt()) { page = SettingsPage.HOLES }
        button(c, (l + r) / 2 - 220f * k, top + 684f * k, (l + r) / 2 + 220f * k, top + 804f * k, "Done", 0xFF43A047.toInt(), 58f * k) { close() }
        txt(c, "Developed by Hajoshkod © 2026", (l + r) / 2, top + 865f * k, 26f * k, 0xFF90A4AE.toInt(), Paint.Align.CENTER)
    }

    private fun drawSound(c: Canvas, l: Float, top: Float, r: Float) {
        val m = 44f * k
        val a = l + m
        val b = r - m
        val blue = 0xFF29B6F6.toInt()

        txt(c, "🗣 Voice helper", a, top + 118f * k, 42f * k, 0xFF546E7A.toInt(), Paint.Align.LEFT, b - a)
        val labels = arrayOf("📖  Say the word", "🔤  Say the missing letters", "🤐  Voice off")
        for (i in 0..2) {
            val t = top + 160f * k + i * 124f * k
            optionRow(c, a, t, b, t + 108f * k, labels[i], voice() == i, blue) {
                setVoice(i)
                if (i == 2) stopSpeech() else replay()
            }
        }

        // sound effects toggle row
        val t = top + 556f * k
        val bt = t + 108f * k
        val on = sfx()
        rr(c, a, t, b, bt, 34f * k, if (on) 0xFFE8F5E9.toInt() else 0xFFF5F7FA.toInt())
        rrStroke(c, a, t, b, bt, 34f * k, if (on) 0xFF66BB6A.toInt() else 0xFFE0E6ED.toInt(), 4f * k)
        txt(c, "🔔  Sound effects", a + 36f * k, (t + bt) / 2, 40f * k, 0xFF37474F.toInt(), Paint.Align.LEFT, b - a - 250f * k)
        val sw = 140f * k
        val sh = 70f * k
        val sl = b - 36f * k - sw
        val st = (t + bt) / 2 - sh / 2
        rr(c, sl, st, sl + sw, st + sh, sh / 2, if (on) 0xFF66BB6A.toInt() else 0xFFB0BEC5.toInt())
        val kx = if (on) sl + sw - sh / 2 else sl + sh / 2
        circ(c, kx + 1f * k, st + sh / 2 + 4f * k, sh / 2 - 6f * k, Color.BLACK, .2f)
        circ(c, kx, st + sh / 2, sh / 2 - 6f * k, Color.WHITE)
        txt(c, if (on) "ON" else "OFF", if (on) sl + 36f * k else sl + sw - 40f * k, st + sh / 2, 26f * k, Color.WHITE)
        hit(a, t, b, bt) {
            setSfx(!sfx())
            if (sfx()) preview()
        }

        // action buttons
        val gap = 24f * k
        val mid = (a + b) / 2
        val bt1 = top + 704f * k
        button(c, a, bt1, mid - gap / 2, bt1 + 112f * k, "🔊 Hear again", 0xFF42A5F5.toInt(), 38f * k) {
            if (voice() == 2) setVoice(0)
            replay()
        }
        button(c, mid + gap / 2, bt1, b, bt1 + 112f * k, "🔇 Mute all", 0xFFEF6C6C.toInt(), 38f * k) {
            setVoice(2)
            setSfx(false)
            stopSpeech()
        }
        button(c, (l + r) / 2 - 220f * k, top + 870f * k, (l + r) / 2 + 220f * k, top + 994f * k, "Done", 0xFF43A047.toInt(), 58f * k) { close() }
    }

    private fun drawWords(c: Canvas, l: Float, top: Float, r: Float) {
        val m = 44f * k
        val a = l + m
        val b = r - m
        val orange = 0xFFFF7043.toInt()
        val titles = arrayOf("3 letter words", "5 letter words", "Mixed words")
        val subs = arrayOf("Easy and quick", "A bigger challenge", "Short and long together")
        for (i in 0..2) {
            val t = top + 110f * k + i * 222f * k
            val bt = t + 200f * k
            val on = mode() == i
            rr(c, a, t, b, bt, 40f * k, if (on) lighten(orange, .86f) else 0xFFF5F7FA.toInt())
            rrStroke(c, a, t, b, bt, 40f * k, if (on) orange else 0xFFE0E6ED.toInt(), if (on) 6f * k else 3f * k)
            radio(c, a + 56f * k, (t + bt) / 2, orange, on)
            txt(c, titles[i], a + 102f * k, t + 68f * k, 44f * k, 0xFF37474F.toInt(), Paint.Align.LEFT, 330f * k)
            txt(c, subs[i], a + 102f * k, t + 134f * k, 32f * k, 0xFF78909C.toInt(), Paint.Align.LEFT, 330f * k)
            // coin sample
            val letters = when (i) { 0 -> "CAT"; 1 -> "APPLE"; else -> "" }
            if (letters.isNotEmpty()) {
                val cr = if (i == 0) 42f * k else 31f * k
                val step = cr * 2.15f
                val endX = b - 40f * k - cr
                for (j in letters.indices) coin(c, endX - (letters.length - 1 - j) * step, (t + bt) / 2, cr, pal[j % pal.size], letters[j].toString())
            } else {
                txt(c, "🐱 🍎", b - 150f * k, (t + bt) / 2, 76f * k, Color.BLACK)
            }
            hit(a, t, b, bt) { setMode(i); close(); onChanged() }
        }
    }

    private fun drawHoles(c: Canvas, l: Float, top: Float, r: Float) {
        val m = 44f * k
        val a = l + m
        val b = r - m
        val teal = 0xFF26A69A.toInt()
        val titles = arrayOf("One hole", "Two holes")
        val subs = arrayOf("Find 1 letter", "Find 2 letters")
        for (i in 0..1) {
            val t = top + 110f * k + i * 262f * k
            val bt = t + 240f * k
            val on = holes() == i + 1
            rr(c, a, t, b, bt, 40f * k, if (on) lighten(teal, .86f) else 0xFFF5F7FA.toInt())
            rrStroke(c, a, t, b, bt, 40f * k, if (on) teal else 0xFFE0E6ED.toInt(), if (on) 6f * k else 3f * k)
            radio(c, a + 56f * k, (t + bt) / 2, teal, on)
            txt(c, titles[i], a + 102f * k, t + 88f * k, 44f * k, 0xFF37474F.toInt(), Paint.Align.LEFT, 300f * k)
            txt(c, subs[i], a + 102f * k, t + 156f * k, 32f * k, 0xFF78909C.toInt(), Paint.Align.LEFT, 300f * k)
            // preview: coins with empty holes
            val cr = 40f * k
            val step = cr * 2.25f
            val cyy = (t + bt) / 2
            val endX = b - 40f * k - cr
            val x0 = endX - 2 * step
            if (i == 0) {
                coin(c, x0, cyy, cr, pal[0], "C")
                hole(c, x0 + step, cyy, cr)
                coin(c, x0 + 2 * step, cyy, cr, pal[1], "T")
            } else {
                hole(c, x0, cyy, cr)
                hole(c, x0 + step, cyy, cr)
                coin(c, x0 + 2 * step, cyy, cr, pal[1], "T")
            }
            hit(a, t, b, bt) { setHoles(i + 1); close(); onChanged() }
        }
    }
}
