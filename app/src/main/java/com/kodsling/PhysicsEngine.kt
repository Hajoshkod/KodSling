package com.kodsling

import kotlin.math.*
import kotlin.random.Random

private const val GRAVITY = 600f
private const val DRAG_AIR = 0.4f
const val STEP = 1f / 360f // fixed physics step: the aim guide and the real flight use the same one
private const val ASSIST_DEG = 12f // how many degrees of clumsy aim are forgiven
private const val ASSIST_POWER = .12f // how much power error is forgiven

class Hole(val x: Float, val index: Int, val ch: Char, var filled: Boolean = false)

/** A planned shot: the launch velocity actually used, its path, and the hole it ends in (if any). */
class Shot(
    val vx: Float,
    val vy: Float,
    val path: List<Pair<Float, Float>>,
    val holeX: Float?,
    val holeCh: Char?,
    val assisted: Boolean
)

class PhysicsEngine(
    private val coinRadius: Float = 85f,
    private val holeY: Float = 433f
) {
    var holes: List<Hole> = emptyList()

    /** Launch speed per pixel of pull. Raise for a stronger sling. */
    val launchPower = 15f
    val maxStretch = 230f
    val maxPull = 230f

    // Same rectangles as the two wooden shelves in the board picture: left, top, right, bottom
    private val shelves = arrayOf(floatArrayOf(165f, 1258f, 500f, 1332f), floatArrayOf(948f, 1258f, 1282f, 1332f))

    fun rubberBandY(x: Float): Float {
        val t = ((x - 195f) / 1058f).coerceIn(0f, 1f)
        return 1968f + 608f * t * (1f - t)
    }

    fun coinRestYOnBand(x: Float): Float = rubberBandY(x) - coinRadius

    private fun bounce(c: Coin, px: Float, py: Float, min: Float, e: Float, onHit: (Float) -> Unit): Boolean {
        val dx = c.x - px
        val dy = c.y - py
        val d = hypot(dx, dy)
        if (d >= min || d == 0f) return false
        val nx = dx / d
        val ny = dy / d
        c.x = px + nx * min
        c.y = py + ny * min
        val vn = c.vx * nx + c.vy * ny
        if (vn < 0) {
            val k = if (vn < -80f) 1f + e else 1f
            c.vx -= k * vn * nx
            c.vy -= k * vn * ny
            if (vn < -200f) onHit(min(1f, -vn / 1500f))
        }
        return true
    }

    /** Gravity, air drag, walls, shelves, top coins and the band. Shared with the aim preview. */
    private fun move(c: Coin, dt: Float, top: List<Pair<Float, Char>>, topR: Float, onHit: (Float) -> Unit) {
        c.vy += GRAVITY * dt
        val drag = 1f - DRAG_AIR * dt
        c.vx *= drag
        c.vy *= drag
        c.x += c.vx * dt
        c.y += c.vy * dt

        if (c.x < 190 + coinRadius) { c.x = 190 + coinRadius; c.vx = abs(c.vx) * .75f }
        if (c.x > 1262 - coinRadius) { c.x = 1262 - coinRadius; c.vx = -abs(c.vx) * .75f }
        if (c.y < 278 + coinRadius) { c.y = 278 + coinRadius; c.vy = abs(c.vy) * .65f }

        for ((i, s) in shelves.withIndex()) {
            val px = c.x.coerceIn(s[0], s[2])
            val py = c.y.coerceIn(s[1], s[3])
            // A coin lying on a shelf rolls off toward the middle, so it never gets stuck
            if (bounce(c, px, py, coinRadius, .55f, onHit) && c.y < s[1]) c.vx += (if (i == 0) 700f else -700f) * dt
        }
        for ((tx, _) in top) bounce(c, tx, holeY, coinRadius + topR, .8f, onHit)

        // The band only catches coins that are falling, never one being launched upward
        val floor = coinRestYOnBand(c.x)
        if (c.y > floor && c.vy >= 0f) {
            c.y = floor
            c.vy = if (c.vy > 250f) -c.vy * .3f else 0f
            c.vx *= exp(-12f * dt)
        }
    }

    private val slotX = floatArrayOf(374f, 546f, 724f, 902f, 1074f)

    private fun nearestHole(c: Coin): Hole? {
        var best: Hole? = null
        var bd = Float.MAX_VALUE
        for (h in holes) {
            if (h.filled) continue
            val d = hypot(h.x - c.x, holeY - c.y)
            if (d < bd) { bd = d; best = h }
        }
        return best
    }

    private fun holeDistance(c: Coin): Float = nearestHole(c)?.let { hypot(it.x - c.x, holeY - c.y) } ?: 9999f

    private fun pullToHole(c: Coin, dt: Float) {
        val h = nearestHole(c) ?: return
        val d = hypot(h.x - c.x, holeY - c.y)
        if (c.t <= 0f && d < 220f && d > 1f) {
            c.vx += (h.x - c.x) / d * 2200f * dt
            c.vy += (holeY - c.y) / d * 2200f * dt
        }
    }

    /** Sends a coin to the nearest empty place on the rubber band. */
    private fun sendToBand(c: Coin, coins: List<Coin>) {
        val free = slotX.filter { s -> coins.none { it !== c && (it.state == 1 || it.state == 2 || it.state == 5) && abs(it.sx - s) < 60f } }
        val x = free.minByOrNull { abs(it - c.x) } ?: c.sx
        c.sx = x
        c.sy = coinRestYOnBand(x)
        c.vx = 0f
        c.vy = 0f
        c.state = 1
    }

    /** Same maths as a real shot (same fixed 1/360 s step). Returns the path and the hole it ends in, or null. */
    private fun trace(x: Float, y: Float, vx: Float, vy: Float, top: List<Pair<Float, Char>>, topR: Float): Pair<List<Pair<Float, Float>>, Hole?> {
        val ghost = Coin('A', 0, x, y)
        ghost.vx = vx
        ghost.vy = vy
        val points = mutableListOf<Pair<Float, Float>>()
        var lx = x
        var ly = y
        for (i in 1..1800) {
            move(ghost, STEP, top, topR) {}
            pullToHole(ghost, STEP)
            val h = nearestHole(ghost)
            if (h != null && hypot(h.x - ghost.x, holeY - ghost.y) < 95f) {
                points.add(h.x to holeY)
                return points to h
            }
            if (hypot(ghost.x - lx, ghost.y - ly) >= 60f) {
                lx = ghost.x
                ly = ghost.y
                points.add(lx to ly)
            }
            if (ghost.vy > 0f && ghost.y > 1500f && i > 90) break
        }
        return points to null
    }

    // Small angle / power corrections, nearest to the kid's own shot first
    private val tweaks: List<Pair<Float, Float>> = run {
        val list = mutableListOf<Triple<Float, Float, Float>>()
        var a = -ASSIST_DEG
        while (a <= ASSIST_DEG + .01f) {
            var f = 1f - ASSIST_POWER
            while (f <= 1f + ASSIST_POWER + .001f) {
                val cost = (a / ASSIST_DEG) * (a / ASSIST_DEG) + ((f - 1f) / ASSIST_POWER) * ((f - 1f) / ASSIST_POWER)
                list.add(Triple(cost, a, f))
                f += .04f
            }
            a += 1.5f
        }
        list.sortedBy { it.first }.map { it.second to it.third }
    }

    /**
     * Plans a shot. If the coin is a letter the board needs, a slightly clumsy pull is nudged
     * (a few degrees / a little power) so it still lands in its own hole. Wrong letters are never helped.
     * The returned path is exactly what the real flight will do.
     */
    fun planShot(x: Float, y: Float, vx: Float, vy: Float, ch: Char, top: List<Pair<Float, Char>>, topR: Float): Shot {
        val first = trace(x, y, vx, vy, top, topR)
        val goal = holes.firstOrNull { !it.filled && it.ch == ch }
        if (goal != null && first.second !== goal) {
            val speed = hypot(vx, vy)
            val ang = atan2(vy, vx)
            for ((da, f) in tweaks) {
                val a = ang + da * (PI.toFloat() / 180f)
                val nvx = cos(a) * speed * f
                val nvy = sin(a) * speed * f
                val r = trace(x, y, nvx, nvy, top, topR)
                if (r.second === goal) return Shot(nvx, nvy, r.first, goal.x, goal.ch, true)
            }
        }
        return Shot(vx, vy, first.first, first.second?.x, first.second?.ch, false)
    }

    fun step(
        dt: Float,
        coins: List<Coin>,
        topCoins: List<Pair<Float, Char>>,
        topR: Float,
        onSinkSuccess: (Coin) -> Unit,
        onSinkWrong: (Coin) -> Unit,
        onHitSound: (Float) -> Unit,
        onFallSound: () -> Unit
    ) {
        for (c in coins) {
            if (c.state == 0) {
                move(c, dt, topCoins, topR, onHitSound)
                c.age += dt
                if (c.t > 0f) c.t -= dt // just came out of the hole: ignore the hole briefly
                pullToHole(c, dt)
                if (c.t <= 0f && holeDistance(c) < 95f) {
                    c.hole = holes.indexOf(nearestHole(c))
                    c.state = 3
                    c.t = 0f
                    onFallSound()
                } else if ((c.y > 1500f && c.age > .25f && hypot(c.vx, c.vy) < 260f) || c.age > 5f) {
                    sendToBand(c, coins)
                }
            } else if (c.state == 1) {
                val k = min(1f, dt * 8f)
                c.x += (c.sx - c.x) * k
                c.y += (c.sy - c.y) * k
                if (hypot(c.sx - c.x, c.sy - c.y) < 3f) {
                    c.x = c.sx
                    c.y = c.sy
                    c.state = 2
                }
            } else if (c.state == 3) {
                val h = holes[c.hole]
                c.t += dt
                c.x += (h.x - c.x) * min(1f, dt * 12)
                c.y += (holeY - c.y) * min(1f, dt * 12)
                if (c.t > .6f) {
                    if (c.ch == h.ch && !h.filled) {
                        h.filled = true
                        c.x = h.x
                        c.y = holeY
                        c.state = 4
                        onSinkSuccess(c)
                    } else {
                        onSinkWrong(c)
                        c.y = holeY + 110f
                        c.vx = (Random.nextFloat() - .5f) * 500f
                        c.vy = 500f
                        c.t = 1f
                        c.age = 0f
                        c.state = 0
                    }
                }
            }
        }

        // Equal-mass coin collisions
        for (i in coins.indices) for (j in i + 1 until coins.size) {
            val a = coins[i]
            val b = coins[j]
            if ((a.state != 0 && a.state != 2) || (b.state != 0 && b.state != 2)) continue
            if (a.state == 2 && b.state == 2) continue
            // a freshly launched coin flies clear of the coins waiting on the band
            if ((a.state == 0 && a.age < .35f && b.state == 2) || (b.state == 0 && b.age < .35f && a.state == 2)) continue
            val dx = b.x - a.x
            val dy = b.y - a.y
            val d = hypot(dx, dy)
            val minD = 2 * coinRadius
            if (d >= minD || d == 0f) continue
            val nx = dx / d
            val ny = dy / d
            val rel = (b.vx - a.vx) * nx + (b.vy - a.vy) * ny
            if (rel < -60f) {
                if (a.state == 2) { a.state = 0; a.age = 0f }
                if (b.state == 2) { b.state = 0; b.age = 0f }
            } // a real hit wakes a resting coin

            val wa = if (a.state == 0) 1f else 0f
            val wb = if (b.state == 0) 1f else 0f
            val push = (minD - d) / (wa + wb)
            a.x -= nx * push * wa
            a.y -= ny * push * wa
            b.x += nx * push * wb
            b.y += ny * push * wb

            if (rel < 0f) {
                val e = if (rel < -60f) .92f else 0f
                val jn = -(1f + e) * rel / (wa + wb)
                // A little rubbing friction for glancing hits
                val jt = -((b.vx - a.vx) * -ny + (b.vy - a.vy) * nx) * .08f / (wa + wb)
                a.vx -= (jn * nx - jt * ny) * wa
                a.vy -= (jn * ny + jt * nx) * wa
                b.vx += (jn * nx - jt * ny) * wb
                b.vy += (jn * ny + jt * nx) * wb
                if (rel < -150f) onHitSound(min(1f, -rel / 1500f))
            }
        }
    }
}