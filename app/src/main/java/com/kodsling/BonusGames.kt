package com.kodsling

import android.graphics.*
import kotlin.math.*
import kotlin.random.Random

/** Sound events the bonus games ask the host to play. The Float is a 0..1 "variation" value (used for pitch). */
enum class Sfx { POP, CATCH, OOPS, CHEER }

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

private fun easeInOut(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Full-screen bonus mini-games shown after 5 stars:
 *  - Pop the balloons (realistic balloons, rubber shreds, shock-wave, blast pushes neighbours)
 *  - Catch the vehicle (tap the car / bus / truck that is asked for)
 * Every game starts with a friendly intro card that has a big PLAY and a clear SKIP, and has a SKIP button while playing.
 * Everything is drawn in real screen pixels (not the 1449x2576 board space) so it fills any phone or tablet.
 */
class BonusGames(
    private val sound: (Sfx, Float) -> Unit,
    private val speak: (String) -> Unit,
    private val onExit: () -> Unit
) {
    private enum class Phase { INTRO, PLAY, DONE }
    private enum class Game { BALLOON, VEHICLE }
    private enum class VType(val label: String, val half: Float) { CAR("car", 130f), BUS("bus", 210f), TRUCK("truck", 204f) }

    private class Balloon(var bx: Float, var y: Float, val r: Float, val color: Int, val speed: Float, val ph: Float) {
        var x = bx
        var px = 0f // sideways push from a nearby pop
        var py = 0f // extra upward push
        val shader: Shader = RadialGradient(
            -.38f * r, -.55f * r, r * 1.9f,
            intArrayOf(lighten(color, .6f), color, darken(color, .4f)),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
    }

    private class Vehicle(val type: VType, val lane: Int, var x: Float, val dir: Int, val color: Int) {
        var spin = 0f
        val ph = Random.nextFloat() * 6.28f
        var wiggle = 0f
        var caught = false
        var ft = 0f
        var sx = 0f
        var sy = 0f
        var slot = 0
    }

    /** kind: 0 rubber shred, 1 dot, 2 string, 3 star, 4 confetti */
    private class Part(val kind: Int, var x: Float, var y: Float, var vx: Float, var vy: Float, val size: Float, val color: Int, val life: Float) {
        var age = 0f
        val seed = Random.nextFloat()
        val seed2 = Random.nextFloat()
        var rot = seed * 360f
        val vr = (seed2 - .5f) * 900f
    }

    private class Ring(val x: Float, val y: Float, val maxR: Float, val color: Int, val fill: Boolean) {
        var age = 0f
        val dur = if (fill) .16f else .45f
    }

    private class FloatText(val s: String, val x: Float, val y: Float, val color: Int) { var age = 0f }

    var active = false
        private set

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val rect = RectF()

    init {
        paint.typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
    }

    private val rnd = Random(System.nanoTime())
    private var count = rnd.nextInt(2) // alternates the game each time
    private var game = Game.BALLOON
    private var phase = Phase.INTRO
    private var w = 0f
    private var h = 0f
    private var u = 1f // 1 u = 1/1080 of a phone-width; all sizes are in u
    private var time = 0f
    private var phaseT = 0f
    private var confT = 0f
    private var shake = 0f
    private var score = 0
    private var reserved = 0
    private var goal = 10
    private var flip = false

    private val balloons = ArrayList<Balloon>()
    private val vehicles = ArrayList<Vehicle>()
    private val parts = ArrayList<Part>()
    private val rings = ArrayList<Ring>()
    private val floats = ArrayList<FloatText>()
    private val slotColors = IntArray(10)
    private val slotTypes = arrayOfNulls<VType>(10)
    private val slotAt = FloatArray(10)
    private var target = VType.BUS

    private val playBtn = RectF()
    private val introSkip = RectF()
    private val contBtn = RectF()
    private val skipBtn = RectF()

    private val laneY = FloatArray(3)
    private val laneSpeed = FloatArray(3)
    private val spawnT = FloatArray(3)
    private var laneH = 0f
    private var roadTop = 0f
    private var roadBottom = 0f
    private var vs = 1f

    private var skyShader: Shader? = null
    private var sunGlow: Shader? = null

    private val cloudX = FloatArray(6) { rnd.nextFloat() }
    private val cloudS = FloatArray(6) { rnd.nextFloat() }
    private val flowerX = FloatArray(24) { rnd.nextFloat() }
    private val flowerY = FloatArray(24) { rnd.nextFloat() }

    private val pal = intArrayOf(
        0xFFE53935.toInt(), 0xFFFB8C00.toInt(), 0xFFFDD835.toInt(), 0xFF43A047.toInt(),
        0xFF1E88E5.toInt(), 0xFF8E24AA.toInt(), 0xFFEC407A.toInt(), 0xFF00ACC1.toInt()
    )

    // ------------------------------------------------------------------ public API

    fun start(width: Float, height: Float) {
        layout(width, height)
        game = if (count++ % 2 == 0) Game.BALLOON else Game.VEHICLE
        resetGame()
        phase = Phase.INTRO
        phaseT = 0f
        time = 0f
        active = true
        speak("Bonus time!")
    }

    fun update(dt: Float) {
        if (!active) return
        time += dt
        phaseT += dt
        shake = max(0f, shake - dt)
        if (game == Game.BALLOON) updateBalloons(dt) else updateVehicles(dt)
        updateEffects(dt)
        if (phase == Phase.DONE) {
            confT -= dt
            if (confT <= 0f) { confT = .06f; repeat(3) { confetti(false) } }
        }
    }

    fun touch(x: Float, y: Float) {
        if (!active || phaseT < .3f) return
        when (phase) {
            Phase.INTRO -> {
                if (playBtn.contains(x, y)) startPlay()
                else if (introSkip.contains(x, y)) exit()
            }
            Phase.PLAY -> {
                if (skipBtn.contains(x, y)) exit()
                else if (game == Game.BALLOON) tapBalloon(x, y) else tapVehicle(x, y)
            }
            Phase.DONE -> if (contBtn.contains(x, y)) exit()
        }
    }

    fun draw(c: Canvas, width: Float, height: Float) {
        if (!active) return
        if (width != w || height != h) layout(width, height)

        c.save()
        if (shake > 0f) c.translate((rnd.nextFloat() - .5f) * 22f * u * shake * 5f, (rnd.nextFloat() - .5f) * 22f * u * shake * 5f)
        if (game == Game.BALLOON) drawBalloonScene(c) else drawRoadScene(c)
        c.restore()

        drawEffects(c, false)
        if (phase != Phase.INTRO) {
            drawHeader(c)
            if (phase == Phase.PLAY) {
                if (game == Game.BALLOON) banner(c, "Tap to pop the balloons!", null, ((7f - phaseT) / 1.5f).coerceIn(0f, 1f))
                else banner(c, "Catch the ${target.label.uppercase()}!", target, 1f)
                drawSkip(c)
            }
        }
        when (phase) {
            Phase.INTRO -> drawIntro(c)
            Phase.DONE -> drawDone(c)
            else -> {}
        }
        drawEffects(c, true)
    }

    // ------------------------------------------------------------------ setup

    private fun layout(width: Float, height: Float) {
        w = width
        h = height
        u = min(w / 1080f, h / 1920f)
        val cx = w / 2
        val cy = h / 2
        val top = 56f * u
        skipBtn.set(w - 36f * u - 230f * u, top, w - 36f * u, top + 96f * u)
        playBtn.set(cx - 250f * u, cy + 170f * u, cx + 250f * u, cy + 300f * u)
        introSkip.set(cx - 170f * u, cy + 335f * u, cx + 170f * u, cy + 425f * u)
        contBtn.set(cx - 260f * u, cy + 150f * u, cx + 260f * u, cy + 280f * u)
        roadTop = h * .36f
        roadBottom = h * .86f
        laneH = (roadBottom - roadTop) / 3f
        for (i in 0..2) laneY[i] = roadTop + laneH * (i + .5f)
        vs = min(1.2f * u, laneH / 250f)
        skyShader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0xFF3F9CF0.toInt(), 0xFF8FD3FA.toInt(), 0xFFE3F6FF.toInt()),
            floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP
        )
        sunGlow = RadialGradient(0f, 0f, 260f * u, intArrayOf(0x99FFF59D.toInt(), 0x00FFF59D), null, Shader.TileMode.CLAMP)
    }

    private fun resetGame() {
        balloons.clear(); vehicles.clear(); parts.clear(); rings.clear(); floats.clear()
        score = 0; reserved = 0; shake = 0f
        if (game == Game.BALLOON) {
            goal = 10
            repeat(8) { spawnBalloon(true) }
        } else {
            goal = 5
            target = VType.values().random(rnd)
            val off = rnd.nextInt(3)
            val base = floatArrayOf(180f, 240f, 300f)
            for (i in 0..2) { laneSpeed[i] = base[(i + off) % 3] * u; spawnT[i] = 1f + rnd.nextFloat() }
            for (lane in 0..2) {
                val dir = if (lane % 2 == 0) 1 else -1
                var px = rnd.nextFloat() * w * .25f
                while (px < w + 100f * u) {
                    val t = pickType()
                    val hl = t.half * vs
                    px += hl
                    vehicles.add(Vehicle(t, lane, px, dir, pal[rnd.nextInt(pal.size)]))
                    px += hl + (140f + rnd.nextFloat() * 320f) * u
                }
            }
        }
    }

    private fun startPlay() {
        phase = Phase.PLAY
        phaseT = 0f
        score = 0
        reserved = 0
        sound(Sfx.CATCH, .5f)
        speak(if (game == Game.BALLOON) "Pop the balloons!" else "Catch the ${target.label}!")
    }

    private fun finish() {
        phase = Phase.DONE
        phaseT = 0f
        confT = 0f
        sound(Sfx.CHEER, 1f)
        speak("Awesome! You did it!")
        repeat(50) { confetti(true) }
    }

    private fun exit() {
        active = false
        parts.clear(); rings.clear(); floats.clear(); balloons.clear(); vehicles.clear()
        onExit()
    }

    // ------------------------------------------------------------------ balloon game

    private fun spawnBalloon(initial: Boolean) {
        val r = (62f + rnd.nextFloat() * 22f) * u
        val x = r + rnd.nextFloat() * (w - 2 * r)
        val y = if (initial) h * (.3f + rnd.nextFloat() * .8f) else h + r * 2.6f + rnd.nextFloat() * h * .25f
        balloons.add(Balloon(x, y, r, pal[rnd.nextInt(pal.size)], (110f + rnd.nextFloat() * 110f) * u, rnd.nextFloat() * 6.28f))
    }

    private fun updateBalloons(dt: Float) {
        for (b in balloons) {
            b.bx = (b.bx + b.px * dt).coerceIn(b.r, w - b.r)
            b.px *= exp(-3f * dt)
            b.y -= (b.speed + b.py) * dt
            b.py *= exp(-3f * dt)
            b.x = b.bx + sin(time * .9f + b.ph) * 26f * u
            if (b.y < -b.r * 3.4f) {
                b.y = h + b.r * 2.6f
                b.bx = b.r + rnd.nextFloat() * (w - 2 * b.r)
            }
        }
    }

    private fun tapBalloon(x: Float, y: Float) {
        for (i in balloons.indices.reversed()) {
            val b = balloons[i]
            val dx = (x - b.x) / (b.r * 1.05f + 16f * u)
            val dy = (y - (b.y + b.r * .05f)) / (b.r * 1.25f + 16f * u)
            if (dx * dx + dy * dy <= 1f) { pop(b); return }
        }
        rings.add(Ring(x, y, 46f * u, 0x88FFFFFF.toInt(), false))
    }

    private fun pop(b: Balloon) {
        val cx = b.x
        val cy = b.y
        // torn rubber pieces
        repeat(16) {
            val a = rnd.nextFloat() * 6.2832f
            val sp = (260f + rnd.nextFloat() * 640f) * u
            parts.add(Part(0, cx + cos(a) * b.r * .5f, cy + sin(a) * b.r * .6f, cos(a) * sp, sin(a) * sp - 140f * u,
                (22f + rnd.nextFloat() * 26f) * u, b.color, 1.0f + rnd.nextFloat() * .6f))
        }
        // tiny sparkle droplets
        repeat(12) {
            val a = rnd.nextFloat() * 6.2832f
            val sp = (150f + rnd.nextFloat() * 500f) * u
            parts.add(Part(1, cx, cy, cos(a) * sp, sin(a) * sp, (4f + rnd.nextFloat() * 6f) * u, lighten(b.color, .55f), .5f + rnd.nextFloat() * .4f))
        }
        // loose string drops down
        parts.add(Part(2, cx, cy + b.r * 2f, (rnd.nextFloat() - .5f) * 80f * u, 60f * u, b.r * .9f, Color.WHITE, 1.2f))
        // shock-wave and flash
        rings.add(Ring(cx, cy, b.r * 1.5f, Color.WHITE, true))
        rings.add(Ring(cx, cy, b.r * 2.3f, lighten(b.color, .5f), false))
        floats.add(FloatText("POP!", cx, cy - b.r * .4f, b.color))
        // the blast pushes other balloons away
        val reach = b.r * 5.5f
        for (o in balloons) {
            if (o === b) continue
            val dx = o.x - cx
            val dy = o.y - cy
            val d = hypot(dx, dy)
            if (d in 1f..reach) {
                val f = 1f - d / reach
                o.px += dx / d * f * 1100f * u
                o.py += -dy / d * f * 520f * u
            }
        }
        shake = .18f
        balloons.remove(b)
        spawnBalloon(false)
        if (score < slotColors.size) { slotColors[score] = b.color; slotAt[score] = time }
        score++
        sound(Sfx.POP, rnd.nextFloat())
        if (score >= goal) finish()
    }

    // ------------------------------------------------------------------ vehicle game

    private fun pickType(): VType {
        val have = vehicles.any { !it.caught && it.type == target }
        return if (!have || rnd.nextFloat() < .4f) target else VType.values().filter { it != target }.random(rnd)
    }

    private fun ground(lane: Int) = laneY[lane] + 70f * vs

    private fun trySpawn(lane: Int): Boolean {
        val dir = if (lane % 2 == 0) 1 else -1
        val t = pickType()
        val hl = t.half * vs
        val x = if (dir > 0) -hl - 10f * u else w + hl + 10f * u
        for (v in vehicles) if (!v.caught && v.lane == lane && abs(v.x - x) < hl + v.type.half * vs + 70f * u) return false
        vehicles.add(Vehicle(t, lane, x, dir, pal[rnd.nextInt(pal.size)]))
        return true
    }

    private fun updateVehicles(dt: Float) {
        for (lane in 0..2) {
            spawnT[lane] -= dt
            if (spawnT[lane] <= 0f) spawnT[lane] = if (trySpawn(lane)) 1.1f + rnd.nextFloat() * 1.6f else .35f
        }
        val iter = vehicles.iterator()
        while (iter.hasNext()) {
            val v = iter.next()
            if (v.caught) {
                v.ft += dt
                v.spin += 400f * dt
                if (v.ft >= .8f) { landed(v); iter.remove() }
                continue
            }
            val sp = laneSpeed[v.lane]
            v.x += v.dir * sp * dt
            v.spin += v.dir * sp * dt / (28f * vs) * 57.3f
            v.wiggle = max(0f, v.wiggle - dt * 2.4f)
            val lim = v.type.half * vs + 60f * u
            if ((v.dir > 0 && v.x > w + lim) || (v.dir < 0 && v.x < -lim)) iter.remove()
        }
    }

    private fun tapVehicle(x: Float, y: Float) {
        for (lane in 2 downTo 0) for (v in vehicles) {
            if (v.caught || v.lane != lane) continue
            val g = ground(lane)
            val hl = v.type.half * vs + 14f * u
            if (x in (v.x - hl)..(v.x + hl) && y in (g - 210f * vs - 10f * u)..(g + 12f * u)) {
                if (v.type == target) {
                    if (reserved >= goal) return // reserved already counts every vehicle caught, flying or landed
                    v.caught = true
                    v.ft = 0f
                    v.sx = v.x
                    v.sy = g
                    v.slot = reserved++
                    burst(x, y)
                    floats.add(FloatText("Caught!", x, y - 60f * u, 0xFF43A047.toInt()))
                    sound(Sfx.CATCH, 0f)
                    speak(target.label.replaceFirstChar { it.uppercase() } + "!")
                } else {
                    v.wiggle = 1f
                    floats.add(FloatText("Oops!", x, y - 60f * u, 0xFFFB8C00.toInt()))
                    sound(Sfx.OOPS, 0f)
                }
                return
            }
        }
    }

    private fun burst(x: Float, y: Float) {
        rings.add(Ring(x, y, 120f * u, Color.WHITE, true))
        rings.add(Ring(x, y, 160f * u, 0xFFFFD54F.toInt(), false))
        repeat(10) {
            val a = rnd.nextFloat() * 6.2832f
            val sp = (250f + rnd.nextFloat() * 450f) * u
            parts.add(Part(3, x, y, cos(a) * sp, sin(a) * sp - 100f * u, (16f + rnd.nextFloat() * 14f) * u, Color.YELLOW, .8f + rnd.nextFloat() * .4f))
        }
    }

    private fun slotStep() = if (game == Game.BALLOON) 44f * u else 92f * u
    private fun slotCx(i: Int) = 36f * u + 14f * u + slotStep() * (i + .5f)
    private fun slotCy() = 56f * u + 48f * u

    private fun landed(v: Vehicle) {
        if (v.slot < slotTypes.size) { slotTypes[v.slot] = v.type; slotColors[v.slot] = v.color; slotAt[v.slot] = time }
        score++
        val sx = slotCx(v.slot)
        val sy = slotCy()
        rings.add(Ring(sx, sy, 60f * u, 0xFFFFD54F.toInt(), false))
        repeat(6) {
            val a = rnd.nextFloat() * 6.2832f
            parts.add(Part(3, sx, sy, cos(a) * 260f * u, sin(a) * 260f * u, 12f * u, Color.YELLOW, .6f))
        }
        if (score >= goal && phase == Phase.PLAY) finish()
    }

    // ------------------------------------------------------------------ effects

    private fun confetti(burst: Boolean) {
        parts.add(Part(4, rnd.nextFloat() * w, if (burst) -rnd.nextFloat() * h * .3f else -40f * u,
            (rnd.nextFloat() - .5f) * 200f * u, (150f + rnd.nextFloat() * 250f) * u,
            (22f + rnd.nextFloat() * 18f) * u, pal[rnd.nextInt(pal.size)], 3.2f + rnd.nextFloat() * 1.5f))
    }

    private fun updateEffects(dt: Float) {
        for (p in parts) {
            p.age += dt
            val g = when (p.kind) { 3 -> 300f; 4 -> 260f; else -> 1000f }
            p.vy += g * u * dt
            p.vx *= exp(-(if (p.kind == 4) 2.5f else 1.4f) * dt)
            if (p.kind == 4) p.vy *= exp(-1.2f * dt)
            p.x += p.vx * dt + (if (p.kind == 4) sin(p.age * 5f + p.seed * 9f) * 40f * u * dt else 0f)
            p.y += p.vy * dt
            p.rot += p.vr * dt
        }
        parts.removeAll { it.age >= it.life }
        for (r in rings) r.age += dt
        rings.removeAll { it.age >= it.dur }
        for (f in floats) f.age += dt
        floats.removeAll { it.age > .9f }
    }

    private fun drawEffects(c: Canvas, confettiPass: Boolean) {
        if (!confettiPass) {
            for (r in rings) {
                val p = (r.age / r.dur).coerceIn(0f, 1f)
                val e = 1f - (1f - p) * (1f - p) * (1f - p)
                val rad = r.maxR * (.25f + .75f * e)
                if (r.fill) circ(c, r.x, r.y, rad, r.color, (1f - p) * .85f)
                else { stroke(r.color, (3f + 16f * (1f - p)) * u, 1f - p); c.drawCircle(r.x, r.y, rad, paint) }
            }
        }
        for (p in parts) {
            if ((p.kind == 4) != confettiPass) continue
            val a = ((p.life - p.age) / p.life).coerceIn(0f, 1f)
            c.save()
            c.translate(p.x, p.y)
            c.rotate(p.rot)
            when (p.kind) {
                0 -> {
                    c.scale(1f, cos(p.age * 9f + p.seed * 6f))
                    val s = p.size
                    path.reset()
                    path.moveTo(0f, -s)
                    path.lineTo(s * (.6f + .5f * p.seed), s * .55f)
                    path.lineTo(-s * (.6f + .5f * p.seed2), s * .45f)
                    path.close()
                    fill(p.color, sqrt(a)); c.drawPath(path, paint)
                    stroke(darken(p.color, .3f), 2f * u, sqrt(a)); c.drawPath(path, paint)
                }
                1 -> circ(c, 0f, 0f, p.size, p.color, a)
                2 -> {
                    path.reset()
                    path.moveTo(0f, -p.size)
                    path.cubicTo(p.size * .5f, -p.size * .3f, -p.size * .5f, p.size * .3f, 0f, p.size)
                    stroke(0xAA37474F.toInt(), 3f * u, a); c.drawPath(path, paint)
                }
                3 -> { starPath(path, 0f, 0f, p.size); fill(0xFFFFD54F.toInt(), a); c.drawPath(path, paint) }
                else -> {
                    c.scale(1f, cos(p.age * 7f + p.seed * 9f))
                    rect.set(-p.size * .5f, -p.size * .25f, p.size * .5f, p.size * .25f)
                    fill(p.color, min(1f, a * 3f)); c.drawRect(rect, paint)
                }
            }
            c.restore()
        }
        if (!confettiPass) {
            for (f in floats) {
                val p = (f.age / .9f).coerceIn(0f, 1f)
                val s = easeOutBack(p * 3.5f)
                val a = if (p < .6f) 1f else 1f - (p - .6f) / .4f
                if (s > .02f) outlined(c, f.s, f.x, f.y - 110f * u * p, 84f * u * s, Color.WHITE, darken(f.color, .35f), 12f * u * s, a)
            }
        }
    }

    // ------------------------------------------------------------------ drawing helpers

    private fun fill(color: Int, a: Float = 1f) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = (Color.alpha(color) * a).toInt().coerceIn(0, 255)
    }

    private fun stroke(color: Int, width: Float, a: Float = 1f) {
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.color = color
        paint.alpha = (Color.alpha(color) * a).toInt().coerceIn(0, 255)
    }

    private fun circ(c: Canvas, x: Float, y: Float, r: Float, color: Int, a: Float = 1f) {
        fill(color, a); c.drawCircle(x, y, r, paint)
    }

    private fun rr(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, color: Int, a: Float = 1f) {
        rect.set(l, t, r, b); fill(color, a); c.drawRoundRect(rect, rad, rad, paint)
    }

    private fun poly(c: Canvas, color: Int, vararg p: Float) {
        path.reset()
        path.moveTo(p[0], p[1])
        var i = 2
        while (i < p.size) { path.lineTo(p[i], p[i + 1]); i += 2 }
        path.close()
        fill(color); c.drawPath(path, paint)
    }

    private fun txt(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, a: Float = 1f, maxW: Float = 0f) {
        paint.textAlign = Paint.Align.CENTER
        paint.style = Paint.Style.FILL
        paint.textSize = size
        if (maxW > 0f) {
            val m = paint.measureText(s)
            if (m > maxW) paint.textSize = size * maxW / m
        }
        fill(color, a)
        c.drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    private fun outlined(c: Canvas, s: String, x: Float, y: Float, size: Float, fillColor: Int, outColor: Int, sw: Float, a: Float = 1f) {
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size
        val yy = y - (paint.ascent() + paint.descent()) / 2
        stroke(outColor, sw, a)
        c.drawText(s, x, yy, paint)
        fill(fillColor, a)
        c.drawText(s, x, yy, paint)
    }

    private fun starPath(p: Path, cx: Float, cy: Float, r: Float) {
        p.reset()
        for (i in 0 until 10) {
            val a = -PI.toFloat() / 2f + i * PI.toFloat() / 5f
            val rad = if (i % 2 == 0) r else r * .45f
            val px = cx + cos(a) * rad
            val py = cy + sin(a) * rad
            if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
        }
        p.close()
    }

    private fun button(c: Canvas, r: RectF, label: String, color: Int, size: Float, pulse: Boolean, icon: Int = 0) {
        val k = if (pulse) 1f + .035f * sin(time * 6f) else 1f
        val l = r.left
        val t = r.top
        val rt = r.right
        val b = r.bottom
        val rad = (b - t) / 2f
        val cx = r.centerX()
        val cy = r.centerY() - 2f * u
        c.save()
        c.scale(k, k, cx, r.centerY())
        rr(c, l, t + 10f * u, rt, b + 10f * u, rad, darken(color, .35f))
        rr(c, l, t, rt, b, rad, color)
        rr(c, l + 10f * u, t + 8f * u, rt - 10f * u, t + (b - t) * .48f, rad * .8f, Color.WHITE, .22f)
        paint.textSize = size
        val tw = paint.measureText(label)
        outlined(c, label, cx, cy, size, Color.WHITE, darken(color, .35f), size * .14f)
        if (icon == 1) { val x = cx - tw / 2 - size * .75f; poly(c, Color.WHITE, x - size * .35f, cy - size * .5f, x + size * .5f, cy, x - size * .35f, cy + size * .5f) }
        if (icon == 2) chevrons(c, cx + tw / 2 + size * .7f, cy, size * .5f, Color.WHITE)
        c.restore()
    }

    private fun chevrons(c: Canvas, x: Float, y: Float, s: Float, color: Int) {
        for (k in 0..1) {
            val ox = x + (k - .5f) * s * 1.1f
            poly(c, color, ox - s * .45f, y - s * .62f, ox + s * .5f, y, ox - s * .45f, y + s * .62f)
        }
    }

    // ------------------------------------------------------------------ scenery

    private fun cloud(c: Canvas, x: Float, y: Float, s: Float) {
        circ(c, x, y, s, 0xCCFFFFFF.toInt())
        circ(c, x - s, y + s * .25f, s * .72f, 0xCCFFFFFF.toInt())
        circ(c, x + s, y + s * .2f, s * .78f, 0xCCFFFFFF.toInt())
        circ(c, x + s * .3f, y - s * .55f, s * .82f, 0xCCFFFFFF.toInt())
        rr(c, x - s * 1.6f, y + s * .1f, x + s * 1.7f, y + s * .95f, s * .45f, 0xCCFFFFFF.toInt())
        rr(c, x - s * 1.5f, y + s * .62f, x + s * 1.6f, y + s * .95f, s * .4f, 0x22448AFF.toInt())
    }

    private fun drawSky(c: Canvas, skyFrac: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = skyShader
        paint.alpha = 255
        c.drawRect(-30f, -30f, w + 30f, h + 30f, paint)
        paint.shader = null

        val sx = w * .83f
        val sy = h * (if (game == Game.BALLOON) .3f else .2f)
        c.save()
        c.translate(sx, sy)
        paint.shader = sunGlow
        paint.style = Paint.Style.FILL
        c.drawCircle(0f, 0f, 260f * u, paint)
        paint.shader = null
        c.rotate(time * 8f)
        for (k in 0 until 12) {
            c.save()
            c.rotate(k * 30f)
            poly(c, 0x33FFF59D.toInt(), -20f * u, -95f * u, 0f, -190f * u, 20f * u, -95f * u)
            c.restore()
        }
        circ(c, 0f, 0f, 74f * u, 0xFFFFD835.toInt())
        circ(c, -8f * u, -10f * u, 54f * u, 0xFFFFF176.toInt())
        c.restore()

        for (i in 0 until 6) {
            val span = w + 500f * u
            val x = ((cloudX[i] * span + time * (14f + i * 7f) * u) % span) - 250f * u
            val y = h * skyFrac * (.08f + i * .15f)
            cloud(c, x, y, (46f + cloudS[i] * 40f) * u)
        }
    }

    private fun hills(c: Canvas, baseY: Float, amp: Float, freq: Float, ph: Float, color: Int) {
        path.reset()
        path.moveTo(-30f, h + 30f)
        var x = -30f
        path.lineTo(x, baseY + sin(x * freq + ph) * amp)
        while (x <= w + 30f) {
            x += 20f
            path.lineTo(x, baseY + sin(x * freq + ph) * amp)
        }
        path.lineTo(w + 30f, h + 30f)
        path.close()
        fill(color)
        c.drawPath(path, paint)
    }

    private fun drawBalloonScene(c: Canvas) {
        drawSky(c, .85f)
        hills(c, h * .9f, 30f * u, .004f, 0f, 0xFF81C784.toInt())
        hills(c, h * .95f, 24f * u, .006f, 2f, 0xFF66BB6A.toInt())
        for (b in balloons) {
            val tilt = sin(time * 1.3f + b.ph) * 5f
            drawBalloon(c, b.x, b.y, b.r, b.color, b.shader, tilt, true, sin(time * 2.6f + b.ph))
        }
    }

    private fun drawBalloon(c: Canvas, x: Float, y: Float, r: Float, color: Int, shader: Shader, tilt: Float, string: Boolean, sway: Float) {
        c.save()
        c.translate(x, y)
        c.rotate(tilt)
        if (string) {
            path.reset()
            path.moveTo(0f, r * 1.4f)
            path.cubicTo(sway * r * .4f, r * 1.9f, -sway * r * .4f, r * 2.5f, sway * r * .25f, r * 3.1f)
            stroke(0xAA37474F.toInt(), 3f * u)
            c.drawPath(path, paint)
        }
        // body: a real balloon is wider at the top and tapers to the knot
        path.reset()
        path.moveTo(0f, r * 1.22f)
        path.cubicTo(-.28f * r, 1.08f * r, -1f * r, .6f * r, -1f * r, -.15f * r)
        path.cubicTo(-1f * r, -.85f * r, -.55f * r, -1.2f * r, 0f, -1.2f * r)
        path.cubicTo(.55f * r, -1.2f * r, 1f * r, -.85f * r, 1f * r, -.15f * r)
        path.cubicTo(1f * r, .6f * r, .28f * r, 1.08f * r, 0f, 1.22f * r)
        path.close()
        paint.style = Paint.Style.FILL
        paint.alpha = 255
        paint.shader = shader
        c.drawPath(path, paint)
        paint.shader = null
        stroke(lighten(color, .35f), 2.5f * u, .55f)
        c.drawPath(path, paint)
        // glossy window reflection
        c.save()
        c.rotate(-28f, -.5f * r, -.6f * r)
        rect.set(-.72f * r, -.98f * r, -.3f * r, -.28f * r)
        fill(Color.WHITE, .62f)
        c.drawOval(rect, paint)
        c.restore()
        circ(c, -.12f * r, -1.0f * r, .06f * r, Color.WHITE, .55f)
        // soft bounce light on the lower right
        rect.set(.12f * r, .42f * r, .62f * r, .7f * r)
        fill(Color.WHITE, .16f)
        c.drawOval(rect, paint)
        // knot
        poly(c, darken(color, .2f), 0f, 1.2f * r, -.13f * r, 1.43f * r, .13f * r, 1.43f * r)
        c.restore()
    }

    private fun miniBalloon(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        if (r <= 0f) return
        circ(c, x, y, r, color)
        circ(c, x + r * .1f, y + r * .15f, r * .8f, darken(color, .15f), .5f)
        circ(c, x - r * .35f, y - r * .4f, r * .28f, Color.WHITE, .7f)
        poly(c, darken(color, .2f), x, y + r * .95f, x - r * .2f, y + r * 1.25f, x + r * .2f, y + r * 1.25f)
    }

    private fun tree(c: Canvas, x: Float, base: Float, s: Float) {
        rr(c, x - 12f * s, base - 90f * s, x + 12f * s, base, 4f * s, 0xFF8D6E63.toInt())
        circ(c, x, base - 135f * s, 62f * s, 0xFF2E7D32.toInt())
        circ(c, x - 38f * s, base - 100f * s, 46f * s, 0xFF388E3C.toInt())
        circ(c, x + 38f * s, base - 100f * s, 46f * s, 0xFF388E3C.toInt())
        circ(c, x - 18f * s, base - 155f * s, 26f * s, 0xFF66BB6A.toInt(), .8f)
    }

    private fun flower(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        for (k in 0 until 5) {
            val a = k * 1.2566f
            circ(c, x + cos(a) * r * .75f, y + sin(a) * r * .75f, r * .55f, color)
        }
        circ(c, x, y, r * .45f, 0xFFFFEB3B.toInt())
    }

    private fun drawRoadScene(c: Canvas) {
        drawSky(c, .3f)
        hills(c, roadTop - 70f * u, 46f * u, .0042f, 1f, 0xFF9CCC65.toInt())
        hills(c, roadTop - 24f * u, 30f * u, .0065f, 3f, 0xFF66BB6A.toInt())
        for (i in 0 until 6) tree(c, w * (.07f + i * .17f), roadTop - 14f * u, (.85f + .3f * ((i * 37) % 10) / 10f) * u)

        fill(0xFFB0BEC5.toInt()); c.drawRect(-30f, roadTop - 18f * u, w + 30f, roadTop, paint)
        fill(0xFF4B5563.toInt()); c.drawRect(-30f, roadTop, w + 30f, roadBottom, paint)
        fill(0x0DFFFFFF.toInt()); c.drawRect(-30f, roadTop + laneH, w + 30f, roadTop + 2f * laneH, paint)

        val dash = 80f * u
        val gap = 60f * u
        val off = (time * 140f * u) % (dash + gap)
        for (i in 1..2) {
            val y = roadTop + laneH * i
            var x = -dash - gap + off
            while (x < w) {
                rr(c, x, y - 5f * u, x + dash, y + 5f * u, 5f * u, Color.WHITE, .85f)
                x += dash + gap
            }
        }
        fill(0xFFB0BEC5.toInt()); c.drawRect(-30f, roadBottom, w + 30f, roadBottom + 18f * u, paint)
        fill(0xFF66BB6A.toInt()); c.drawRect(-30f, roadBottom + 18f * u, w + 30f, h + 30f, paint)
        val gTop = roadBottom + 18f * u
        for (i in 0 until 24) flower(c, w * flowerX[i], gTop + 30f * u + (h - gTop - 60f * u) * flowerY[i], (9f + (i % 3) * 3f) * u, pal[i % pal.size])

        for (lane in 0..2) for (v in vehicles) {
            if (v.caught || v.lane != lane) continue
            val g = ground(lane) + abs(sin(time * 9f + v.ph)) * 3f * u
            // speed streaks behind the vehicle
            for (k in 0..2) {
                val ly = g - (40f + k * 38f) * vs
                val x0 = v.x - v.dir * (v.type.half * vs + (20f + 24f * k) * u)
                val len = (60f * (.6f + .4f * sin(time * 10f + k + v.ph))) * u
                stroke(Color.WHITE, 5f * u, .45f)
                c.drawLine(x0, ly, x0 - v.dir * len, ly, paint)
            }
            val tilt = sin(time * 40f) * 6f * v.wiggle
            drawVehicle(c, v.type, v.x, g, vs, v.color, v.dir, v.spin, tilt)
        }

        // vehicles that were caught fly up to the collection bar
        for (v in vehicles) {
            if (!v.caught) continue
            val p = easeInOut(v.ft / .8f)
            val tx = slotCx(v.slot)
            val ty = slotCy()
            val sx = v.sx
            val sy = v.sy - 90f * vs
            val px = sx + (tx - sx) * p
            val py = sy + (ty - sy) * p - sin(p * PI.toFloat()) * 160f * u
            val mini = 68f * u / (v.type.half * 2f)
            val sc = vs + (mini - vs) * p
            circ(c, px, py, v.type.half * sc * 1.1f + 12f * u, 0xFFFFF59D.toInt(), .55f * (1f - p))
            drawVehicle(c, v.type, px, py + 90f * sc, sc, v.color, v.dir, v.spin, 0f)
        }
    }

    // ------------------------------------------------------------------ vehicles (all drawn facing right, ground at y = 0)

    private fun wheel(c: Canvas, x: Float, y: Float, r: Float, spin: Float) {
        circ(c, x, y, r, 0xFF1F2933.toInt())
        circ(c, x, y, r * .58f, 0xFFB0BEC5.toInt())
        c.save()
        c.rotate(spin, x, y)
        stroke(0xFF78909C.toInt(), r * .1f)
        for (k in 0..3) {
            val a = k * PI.toFloat() / 4f
            c.drawLine(x - cos(a) * r * .5f, y - sin(a) * r * .5f, x + cos(a) * r * .5f, y + sin(a) * r * .5f, paint)
        }
        c.restore()
        circ(c, x, y, r * .18f, 0xFF546E7A.toInt())
    }

    private fun vlabel(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int) {
        c.save()
        if (flip) c.scale(-1f, 1f, x, y)
        txt(c, s, x, y, size, color)
        c.restore()
    }

    private fun drawVehicle(c: Canvas, type: VType, x: Float, ground: Float, s: Float, color: Int, dir: Int, spin: Float, tilt: Float) {
        c.save()
        c.translate(x, ground)
        c.rotate(tilt)
        c.scale(if (dir < 0) -s else s, s)
        flip = dir < 0
        rect.set(-type.half - 8f, -7f, type.half + 8f, 13f)
        fill(0x33000000.toInt())
        c.drawOval(rect, paint)
        when (type) {
            VType.CAR -> car(c, color, spin)
            VType.BUS -> bus(c, color, spin)
            VType.TRUCK -> truck(c, color, spin)
        }
        c.restore()
    }

    private fun car(c: Canvas, color: Int, spin: Float) {
        val glass = 0xFFBBDEFB.toInt()
        poly(c, color, -86f, -76f, -54f, -128f, 48f, -128f, 90f, -76f)
        poly(c, glass, -72f, -80f, -48f, -116f, -6f, -116f, -6f, -80f)
        poly(c, glass, 6f, -80f, 6f, -116f, 44f, -116f, 72f, -80f)
        poly(c, lighten(glass, .6f), -66f, -82f, -50f, -108f, -40f, -108f, -56f, -82f)
        rr(c, -130f, -80f, 130f, -22f, 24f, color)
        rr(c, -126f, -44f, 126f, -22f, 12f, darken(color, .25f))
        rr(c, -118f, -72f, 112f, -64f, 4f, lighten(color, .45f), .8f)
        stroke(darken(color, .35f), 3f); c.drawLine(-4f, -76f, -4f, -44f, paint)
        rr(c, 10f, -64f, 30f, -58f, 3f, darken(color, .4f))
        rr(c, -34f, -64f, -14f, -58f, 3f, darken(color, .4f))
        circ(c, -78f, -28f, 33f, 0xFF1F2933.toInt())
        circ(c, 82f, -28f, 33f, 0xFF1F2933.toInt())
        wheel(c, -78f, -28f, 28f, spin)
        wheel(c, 82f, -28f, 28f, spin)
        rect.set(112f, -68f, 130f, -50f); fill(0xFFFFF176.toInt()); c.drawOval(rect, paint)
        rr(c, -131f, -68f, -123f, -52f, 3f, 0xFFEF5350.toInt())
        rr(c, 124f, -46f, 136f, -30f, 5f, 0xFFCFD8DC.toInt())
    }

    private fun bus(c: Canvas, color: Int, spin: Float) {
        val glass = 0xFFBBDEFB.toInt()
        rr(c, -210f, -172f, 210f, -24f, 30f, color)
        rr(c, -204f, -176f, 204f, -160f, 10f, darken(color, .2f))
        for (i in 0..4) rr(c, -178f + i * 62f, -146f, -178f + i * 62f + 50f, -96f, 10f, glass)
        rr(c, 140f, -150f, 196f, -84f, 12f, glass)
        rr(c, -210f, -84f, 210f, -70f, 0f, lighten(color, .5f), .85f)
        vlabel(c, "BUS", -60f, -47f, 34f, Color.WHITE)
        circ(c, -130f, -30f, 38f, 0xFF1F2933.toInt())
        circ(c, 112f, -30f, 38f, 0xFF1F2933.toInt())
        wheel(c, -130f, -32f, 32f, spin)
        wheel(c, 112f, -32f, 32f, spin)
        rect.set(194f, -66f, 210f, -50f); fill(0xFFFFF176.toInt()); c.drawOval(rect, paint)
        rr(c, 200f, -44f, 214f, -28f, 6f, 0xFFCFD8DC.toInt())
    }

    private fun truck(c: Canvas, color: Int, spin: Float) {
        val glass = 0xFFBBDEFB.toInt()
        rr(c, 60f, -200f, 72f, -130f, 5f, 0xFF90A4AE.toInt())
        rr(c, -200f, -196f, 62f, -40f, 14f, color)
        rr(c, -190f, -186f, 52f, -170f, 6f, lighten(color, .35f), .8f)
        outlined(c, "TRUCK", -70f, -112f, 56f, Color.WHITE, darken(color, .45f), 8f)
        rr(c, -200f, -46f, 206f, -30f, 6f, 0xFF37474F.toInt())
        poly(c, darken(color, .12f), 70f, -40f, 70f, -146f, 146f, -146f, 198f, -92f, 204f, -40f)
        poly(c, glass, 86f, -132f, 142f, -132f, 180f, -94f, 86f, -94f)
        rr(c, 70f, -52f, 204f, -36f, 6f, darken(color, .35f))
        circ(c, -140f, -32f, 38f, 0xFF1F2933.toInt())
        circ(c, -60f, -32f, 38f, 0xFF1F2933.toInt())
        circ(c, 140f, -32f, 38f, 0xFF1F2933.toInt())
        wheel(c, -140f, -32f, 32f, spin)
        wheel(c, -60f, -32f, 32f, spin)
        wheel(c, 140f, -32f, 32f, spin)
        rect.set(190f, -76f, 206f, -58f); fill(0xFFFFF176.toInt()); c.drawOval(rect, paint)
    }

    // ------------------------------------------------------------------ header, banner, skip

    private fun drawHeader(c: Canvas) {
        val top = 56f * u
        val step = slotStep()
        val l = 36f * u
        val r = l + 28f * u + goal * step
        rr(c, l + 4f * u, top + 8f * u, r + 4f * u, top + 104f * u, 48f * u, Color.BLACK, .18f)
        rr(c, l, top, r, top + 96f * u, 48f * u, Color.WHITE, .94f)
        for (i in 0 until goal) {
            val cx = l + 14f * u + step * (i + .5f)
            val cy = top + 48f * u
            if (i < score) {
                val s = easeOutBack((time - slotAt[i]) * 4f).coerceAtLeast(0f)
                if (game == Game.BALLOON) miniBalloon(c, cx, cy - 3f * u, 15f * u * s, slotColors[i])
                else {
                    val t = slotTypes[i]
                    if (t != null) {
                        val sc = 68f * u * s / (t.half * 2f)
                        drawVehicle(c, t, cx, cy + 90f * sc, sc, slotColors[i], 1, 0f, 0f)
                    }
                }
            } else if (game == Game.BALLOON) {
                circ(c, cx, cy, 13f * u, 0xFFE3EAF2.toInt())
            } else {
                circ(c, cx, cy, 34f * u, 0xFFEEF3F8.toInt())
                stroke(0xFFCFD8DC.toInt(), 3f * u)
                c.drawCircle(cx, cy, 34f * u, paint)
            }
        }
    }

    private fun banner(c: Canvas, s: String, icon: VType?, alpha: Float) {
        if (alpha <= 0f) return
        val size = 54f * u
        paint.textSize = size
        val tw = paint.measureText(s)
        val iw = if (icon != null) 150f * u else 0f
        val bw = min(w - 60f * u, tw + iw + 90f * u)
        val bh = 112f * u
        val cx = w / 2
        val cy = 56f * u + 96f * u + 110f * u
        val pulse = 1f + .025f * sin(time * 4f)
        c.save()
        c.scale(pulse, pulse, cx, cy)
        val l = cx - bw / 2
        rr(c, l + 4f * u, cy - bh / 2 + 10f * u, l + bw + 4f * u, cy + bh / 2 + 10f * u, bh / 2, Color.BLACK, .16f * alpha)
        rr(c, l, cy - bh / 2, l + bw, cy + bh / 2, bh / 2, Color.WHITE, .96f * alpha)
        rect.set(l, cy - bh / 2, l + bw, cy + bh / 2)
        stroke(0xFFFFB300.toInt(), 6f * u, alpha)
        c.drawRoundRect(rect, bh / 2, bh / 2, paint)
        if (icon != null) {
            val sc = 110f * u / (icon.half * 2f)
            drawVehicle(c, icon, l + 82f * u, cy + 90f * sc, sc, 0xFFE53935.toInt(), 1, time * 120f, 0f)
        }
        txt(c, s, l + iw + (bw - iw) / 2, cy, size, 0xFF37474F.toInt(), alpha, bw - iw - 50f * u)
        c.restore()
    }

    private fun drawSkip(c: Canvas) {
        val r = skipBtn
        rr(c, r.left + 3f * u, r.top + 8f * u, r.right + 3f * u, r.bottom + 8f * u, 48f * u, Color.BLACK, .18f)
        rr(c, r.left, r.top, r.right, r.bottom, 48f * u, Color.WHITE, .94f)
        txt(c, "Skip", r.centerX() - 22f * u, r.centerY(), 44f * u, 0xFF455A64.toInt())
        chevrons(c, r.right - 56f * u, r.centerY(), 20f * u, 0xFF455A64.toInt())
    }

    // ------------------------------------------------------------------ cards

    private fun beginCard(c: Canvas, top: Float, bottom: Float, title: String, color: Int) {
        val a = easeInOut(phaseT / .25f)
        fill(0xFF0B1B33.toInt(), .45f * a)
        c.drawRect(-30f, -30f, w + 30f, h + 30f, paint)
        val s = easeOutBack(phaseT / .45f).coerceAtLeast(.01f)
        val cx = w / 2
        val cy = h / 2
        c.save()
        c.scale(s, s, cx, cy)
        val l = cx - 440f * u
        val r = cx + 440f * u
        rr(c, l + 6f * u, top + 16f * u, r + 6f * u, bottom + 16f * u, 60f * u, Color.BLACK, .22f)
        rr(c, l, top, r, bottom, 60f * u, Color.WHITE)
        rect.set(l, top, r, bottom)
        stroke(lighten(color, .5f), 8f * u)
        c.drawRoundRect(rect, 60f * u, 60f * u, paint)
        rr(c, cx - 330f * u, top - 52f * u, cx + 330f * u, top + 68f * u, 40f * u, darken(color, .3f))
        rr(c, cx - 330f * u, top - 60f * u, cx + 330f * u, top + 60f * u, 40f * u, color)
        rr(c, cx - 318f * u, top - 52f * u, cx + 318f * u, top - 4f * u, 34f * u, Color.WHITE, .22f)
        outlined(c, title, cx, top, 66f * u, Color.WHITE, darken(color, .35f), 10f * u)
    }

    private fun endCard(c: Canvas) = c.restore()

    private fun drawIntro(c: Canvas) {
        val cx = w / 2
        val cy = h / 2
        val balloon = game == Game.BALLOON
        val col = if (balloon) 0xFFE91E63.toInt() else 0xFF1E88E5.toInt()
        beginCard(c, cy - 470f * u, cy + 480f * u, "BONUS TIME!", col)
        val ay = cy - 250f * u
        circ(c, cx, ay, 200f * u, lighten(col, .88f))
        stroke(lighten(col, .6f), 6f * u)
        c.drawCircle(cx, ay, 200f * u, paint)
        if (balloon) {
            val bob = sin(time * 2f) * 8f * u
            val specs = arrayOf(
                floatArrayOf(-110f, -10f, 78f, 0f, -9f),
                floatArrayOf(105f, -5f, 74f, 4f, 9f),
                floatArrayOf(0f, -60f, 92f, 2f, 0f)
            )
            val ax = cx
            val ay2 = ay + 175f * u
            for (sp in specs) {
                val bx = cx + sp[0] * u
                val by = ay + sp[1] * u + bob * (if (sp[3] > 3f) -1f else 1f)
                val r = sp[2] * u
                path.reset()
                path.moveTo(bx, by + r * 1.42f)
                path.quadTo(bx + (ax - bx) * .2f, by + r * 2.1f, ax, ay2)
                stroke(0xAA37474F.toInt(), 3f * u)
                c.drawPath(path, paint)
            }
            for (sp in specs) {
                val bx = cx + sp[0] * u
                val by = ay + sp[1] * u + bob * (if (sp[3] > 3f) -1f else 1f)
                val r = sp[2] * u
                val col2 = pal[(sp[3].toInt() * 2 + 1) % pal.size]
                val sh = RadialGradient(-.38f * r, -.55f * r, r * 1.9f,
                    intArrayOf(lighten(col2, .6f), col2, darken(col2, .4f)), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
                drawBalloon(c, bx, by, r, col2, sh, sp[4], false, 0f)
            }
        } else {
            val sc = 330f * u / (target.half * 2f)
            rr(c, cx - 170f * u, ay + 80f * u, cx + 170f * u, ay + 104f * u, 12f * u, 0xFF607D8B.toInt())
            drawVehicle(c, target, cx, ay + 80f * u + sin(time * 9f) * 2f * u, sc, pal[(target.ordinal * 3 + 1) % pal.size], 1, time * 200f, 0f)
        }
        txt(c, if (balloon) "Pop the balloons!" else "Catch the ${target.label}!", cx, cy - 10f * u, 70f * u, 0xFF37474F.toInt(), 1f, 780f * u)
        txt(c, if (balloon) "Tap every balloon to make it go POP!" else "Tap the ${target.label.uppercase()} when it drives by!", cx, cy + 75f * u, 42f * u, 0xFF78909C.toInt(), 1f, 780f * u)
        button(c, playBtn, "PLAY", 0xFF43A047.toInt(), 70f * u, true, 1)
        button(c, introSkip, "Skip", 0xFF90A4AE.toInt(), 44f * u, false, 2)
        endCard(c)
    }

    private fun drawDone(c: Canvas) {
        val cx = w / 2
        val cy = h / 2
        beginCard(c, cy - 380f * u, cy + 360f * u, "AWESOME!", 0xFFFFA000.toInt())
        for (i in 0..2) {
            val p = easeOutBack((phaseT - .25f - .2f * i) * 2.5f).coerceAtLeast(0f)
            val r = (if (i == 1) 92f else 72f) * u * p
            val sx = cx + (i - 1) * 190f * u
            val sy = cy - 170f * u - (if (i == 1) 30f * u else 0f)
            c.save()
            c.translate(sx, sy)
            c.rotate((i - 1) * 12f)
            starPath(path, 6f * u, 10f * u, r)
            fill(Color.BLACK, .15f); c.drawPath(path, paint)
            starPath(path, 0f, 0f, r)
            fill(0xFFFFC107.toInt()); c.drawPath(path, paint)
            stroke(0xFFFF8F00.toInt(), 8f * u); c.drawPath(path, paint)
            starPath(path, -r * .1f, -r * .12f, r * .55f)
            fill(0xFFFFF59D.toInt(), .7f); c.drawPath(path, paint)
            c.restore()
        }
        txt(c, if (game == Game.BALLOON) "You popped all the balloons!" else "You caught all the ${target.label}s!", cx, cy + 40f * u, 44f * u, 0xFF455A64.toInt(), 1f, 790f * u)
        button(c, contBtn, "Continue", 0xFF43A047.toInt(), 62f * u, true)
        endCard(c)
    }
}