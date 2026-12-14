package com.kodsling

import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.media.AudioAttributes
import android.media.SoundPool
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import kotlin.math.*

private const val FREE = 0
private const val BACK = 1
private const val REST = 2
private const val SINK = 3
private const val DONE = 4
private const val DRAG = 5
private const val COIN_R = 85f
private const val TOP_R = 97f // same size as the painted hole
private const val HX = 725f
private const val HY = 433f
private const val CLEAR = 215f // free space kept around the picked coin
private const val SEP = 172f

class Coin(var ch: Char, val color: Int, var sx: Float, var sy: Float) {
    var x = sx; var y = sy; var vx = 0f; var vy = 0f; var state = REST; var t = 0f; var age = 0f; var hole = -1
    var slot = -1
}

class GameView(context: Context, private val speech: (String, Boolean) -> Unit) : View(context) {
    private val physicsEngine = PhysicsEngine(COIN_R, HY)
    private val userManager = UserManager(context)
    private val congratsOverlay = CongratsOverlay()
    private val board = BitmapFactory.decodeResource(resources, R.drawable.bg_full)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val prefs = context.getSharedPreferences("s", 0)
    private val pool = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()).build()
    private val twang = pool.load(context, R.raw.twang, 1)
    private val hit = pool.load(context, R.raw.hit, 1)
    private val fall = pool.load(context, R.raw.fall, 1)
    private val win = pool.load(context, R.raw.win, 1)

    private val colors = intArrayOf(0xFFE53935.toInt(), 0xFF2E7DD1.toInt(), 0xFF43A047.toInt(), 0xFFFB8C00.toInt(), 0xFF8E44C9.toInt())

    // Starting slot positions sitting directly ON TOP of the red rubber band curve
    private val slots = arrayOf(
        374f to physicsEngine.coinRestYOnBand(374f),
        546f to physicsEngine.coinRestYOnBand(546f),
        724f to physicsEngine.coinRestYOnBand(724f),
        902f to physicsEngine.coinRestYOnBand(902f),
        1074f to physicsEngine.coinRestYOnBand(1074f)
    )

    // Top bar button positions (out of main play board area)
    private val speaker = PointF(160f, 120f)
    private val gear = PointF(1289f, 120f)
    private val userPill = RectF(460f, 65f, 988f, 175f)

    private var word = "CAT"
    private var rowX = floatArrayOf()
    private var coins = listOf<Coin>()
    private var drag: Coin? = null
    private var dragMode = 0 // 0 = just touched, 1 = sliding along the band, 2 = pulling the sling
    private var touchX = 0f
    private var touchY = 0f
    private var slideBase = 0f
    private var aim: Shot? = null
    private var acc = 0f
    private val slotXs = floatArrayOf(374f, 546f, 724f, 902f, 1074f)
    private var won = 0f
    private var wobble = 0f
    private var last = 0L
    private var scale = 1f
    private var ox = 0f
    private var oy = 0f

    private val bear = BitmapFactory.decodeResource(resources, R.drawable.bear)
    private val fox = BitmapFactory.decodeResource(resources, R.drawable.fox)
    private val giggle = pool.load(context, R.raw.giggle, 1)
    private var misses = 0
    private var mood = 0
    private var moodT = 0f
    private var time = 0f
    private var round = 0
    private var lit = -1
    private var spelled = false
    private var intro = 0f
    private var sparkT = 0f
    private val spark = PointF()
    // Full-screen bonus games (pop the balloons / catch the vehicle), shown every 5 stars
    private val bonus = BonusGames(
        sound = { s, k ->
            when (s) {
                Sfx.POP -> { play(hit, 1f, 0.85f + k * 0.7f); performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
                Sfx.CATCH -> play(win, .5f, 1.1f)
                Sfx.OOPS -> play(fall, .6f, 1.3f)
                Sfx.CHEER -> play(win, 1f)
            }
        },
        speak = { say(it, false) },
        onExit = { newRound() }
    )

    // Kid-friendly Settings / Sound popups
    private val settingsUi = SettingsUi(
        voice = { voice() },
        setVoice = { prefs.edit().putInt("voice", it).apply() },
        sfx = { sfx() },
        setSfx = { prefs.edit().putBoolean("sfx", it).apply() },
        mode = { userManager.getMode(userManager.getCurrentUser()) },
        setMode = { userManager.setMode(userManager.getCurrentUser(), it) },
        holes = { holeCount() },
        setHoles = { prefs.edit().putInt("holes_${userManager.getCurrentUser()}", it).apply() },
        user = { userManager.getCurrentUser() },
        replay = { say(helpText(), false) },
        stopSpeech = { speech("", false) },
        preview = { play(hit) },
        onChanged = { newRound() }
    )

    init {
        if (userManager.getUsers().isEmpty()) {
            userManager.addUser("Player 1")
        }
        newRound(false)
    }

    private val needed get() = physicsEngine.holes.filter { !it.filled }.map { it.ch }

    private fun holeCount() = prefs.getInt("holes_${userManager.getCurrentUser()}", 1)

    private fun letterText() = (if (needed.size > 1) "letters " else "letter ") + needed.joinToString(" and ")

    fun greet() {
        intro = 6f
        say(if (round == 1) "Hi! Let's play!" else "Here is a new one!", false)
        say(helpText(), true)
    }

    private fun spell() {
        val r = round
        word.forEachIndexed { i, ch ->
            postDelayed({ if (r == round) { lit = i; say(ch.toString(), false) } }, 1200L + i * 900)
        }
        postDelayed({ if (r == round) { lit = -1; spelled = true; say("${word.lowercase()}! You did it!", false) } },
            1200L + word.length * 900)
    }

    private fun voice() = prefs.getInt("voice", 0)

    private fun say(s: String, queue: Boolean) { if (voice() != 2) speech(s, queue) }

    private fun helpText() = if (voice() == 1) "Can you find the ${letterText()}?"
    else "${word.lowercase()}. Can you spell ${word.lowercase()}?"

    private fun sfx() = prefs.getBoolean("sfx", true)

    private fun play(id: Int, v: Float = 1f, rate: Float = 1f) {
        if (sfx()) pool.play(id, v, v, 1, 0, rate.coerceIn(.5f, 2f))
    }
    fun release() = pool.release()
    fun cancelDrag() { drag?.let { settle(it); it.x = it.sx; it.y = it.sy }; drag = null; dragMode = 0; aim = null }

    private fun slotY(i: Int) = physicsEngine.coinRestYOnBand(slotXs[i])

    private fun nearestSlot(x: Float): Int {
        var b = 0
        for (i in 1..4) if (abs(slotXs[i] - x) < abs(slotXs[b] - x)) b = i
        return b
    }

    /** Puts a coin back on its own place on the band. */
    private fun settle(k: Coin) {
        k.slot = nearestSlot(k.x.takeIf { dragMode == 1 } ?: k.sx).coerceIn(0, 4)
        k.sx = slotXs[k.slot]
        k.sy = slotY(k.slot)
        k.vx = 0f
        k.vy = 0f
        k.state = REST
    }

    private fun bandCoinAt(i: Int, except: Coin?) =
        coins.firstOrNull { it !== except && (it.state == REST || it.state == BACK) && it.slot == i }

    /**
     * Magnet band: the picked coin keeps a clear space around it, the other coins slide away along
     * the band, and a coin slid sideways swaps places with the ones it passes.
     */
    private fun arrangeBand(dt: Float) {
        val sel = drag
        for (k in coins) if (k !== sel && (k.state == REST || k.state == BACK)) k.slot = nearestSlot(k.sx)

        if (sel != null && dragMode == 1) {
            val target = nearestSlot(sel.x)
            while (sel.slot != target) {
                val next = sel.slot + if (target > sel.slot) 1 else -1
                bandCoinAt(next, sel)?.let { it.slot = sel.slot; it.sx = slotXs[it.slot]; it.sy = slotY(it.slot) }
                sel.slot = next
                sel.sx = slotXs[next]
                sel.sy = slotY(next)
            }
        }
        if (sel != null && dragMode != 2) sel.y = bandYAt(sel.x, null, 0f) - COIN_R

        val selX = if (sel == null) 0f else if (dragMode == 2) sel.sx else sel.x
        val rest = coins.filter { it.state == REST && it !== sel }
        val leftN = if (sel == null) 0 else rest.count { it.slot < sel.slot }
        val rightN = if (sel == null) 0 else rest.count { it.slot > sel.slot }
        // spacing squeezes a little if the band is too short for everyone
        val fl = if (leftN == 0) 1f else min(1f, (selX - 275f) / (CLEAR + (leftN - 1) * SEP))
        val fr = if (rightN == 0) 1f else min(1f, (1175f - selX) / (CLEAR + (rightN - 1) * SEP))

        for (k in rest) {
            var tx = k.sx
            if (sel != null) {
                if (k.slot < sel.slot) {
                    val rank = rest.count { it.slot > k.slot && it.slot < sel.slot }
                    tx = min(k.sx, selX - (CLEAR + rank * SEP) * fl)
                } else if (k.slot > sel.slot) {
                    val rank = rest.count { it.slot < k.slot && it.slot > sel.slot }
                    tx = max(k.sx, selX + (CLEAR + rank * SEP) * fr)
                }
            }
            k.x += (tx - k.x) * min(1f, dt * 14f)
            if (abs(tx - k.x) < .5f) k.x = tx
        }
    }

    /** Plans the shot for the pulled coin (with the small-miss help) and remembers it for the guide and the release. */
    private fun planAim(d: Coin) {
        val dx = d.sx - d.x
        val dy = d.sy - d.y
        aim = if (hypot(dx, dy) <= 40f) null else {
            val k = physicsEngine.launchPower
            physicsEngine.planShot(d.x, d.y, dx * k, dy * k, d.ch, solidTopCoins(), topR())
        }
    }

    private fun newRound(speak: Boolean = true) {
        val user = userManager.getCurrentUser()
        val mode = userManager.getMode(user)
        val all = when (mode) { 1 -> Words.five; 2 -> Words.three + Words.five; else -> Words.three }

        // Word deck: no word comes back until every word has been played, even after reopening
        val key = "used_${user}_$mode"
        var used = prefs.getString(key, "")!!.split(",").filter { it.isNotEmpty() }
        var left = all - used.toSet()
        if (left.isEmpty()) { used = emptyList(); left = all.filter { it != word } }
        word = left.random()
        prefs.edit().putString(key, (used + word).joinToString(",")).apply()

        val mid = word.length / 2
        val missing = mutableListOf(mid)
        // second hole beside the middle one, always with a different letter
        if (holeCount() == 2) listOf(mid - 1, mid + 1).filter { word[it] != word[mid] }
            .randomOrNull()?.let { missing.add(it) }

        rowX = if (word.length == 3) floatArrayOf(480f, 724f, 968f)
        else floatArrayOf(306f, 515f, 724f, 933f, 1142f)
        // with two holes on a 3 letter word the pair is either left+middle or middle+right
        physicsEngine.holes = missing.sorted().map { Hole(rowX[it], it, word[it]) }

        // Tray: the answers plus different random letters, avoiding last round's letters
        val answers = missing.map { word[it] }
        val last = coins.map { it.ch }
        val others = ('A'..'Z').filter { it !in answers && it !in last }.shuffled().take(5 - answers.size)
        var letters = (answers + others).shuffled()
        while (letters == last) letters = letters.shuffled()
        val tint = colors.toList().shuffled()
        coins = letters.mapIndexed { i, c -> Coin(c, tint[i], slots[i].first, slots[i].second).also { k -> k.slot = i } }

        drag = null; dragMode = 0; aim = null; won = 0f; misses = 0; mood = 0; moodT = 0f; spelled = false; lit = -1; round++
        if (speak) greet()
    }

    private fun userDialog() {
        val users = userManager.getUsers().toMutableList()
        val currentUser = userManager.getCurrentUser()
        val options = mutableListOf<String>()

        users.forEach { name ->
            options.add(if (name == currentUser) "👤 $name (Active)" else "👤 $name")
        }
        if (users.size < 2) {
            options.add("➕ Add New User")
        }

        AlertDialog.Builder(context)
            .setTitle("User Profiles (Max 2)")
            .setItems(options.toTypedArray()) { _, index ->
                if (index < users.size) {
                    val selected = users[index]
                    showUserOptionsDialog(selected)
                } else {
                    showAddUserDialog()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showAddUserDialog() {
        val input = EditText(context)
        input.hint = "Enter user name (e.g. Alex)"
        AlertDialog.Builder(context)
            .setTitle("Add New User")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotBlank()) {
                    if (userManager.addUser(name)) {
                        newRound()
                    } else {
                        AlertDialog.Builder(context)
                            .setMessage("Maximum 2 users allowed. Please remove a user first.")
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showUserOptionsDialog(userName: String) {
        val currentUser = userManager.getCurrentUser()
        val actions = mutableListOf<String>()
        if (userName != currentUser) {
            actions.add("Switch to $userName")
        }
        actions.add("Delete $userName")

        AlertDialog.Builder(context)
            .setTitle("Manage Profile: $userName")
            .setItems(actions.toTypedArray()) { _, i ->
                val chosen = actions[i]
                if (chosen.startsWith("Switch")) {
                    userManager.setCurrentUser(userName)
                    newRound()
                } else if (chosen.startsWith("Delete")) {
                    userManager.deleteUser(userName)
                    if (userManager.getUsers().isEmpty()) {
                        userManager.addUser("Player 1")
                    }
                    newRound()
                }
            }
            .show()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = (e.x - ox) / scale
        val y = (e.y - oy) / scale

        // Settings / Sound popups use real screen pixels too
        if (settingsUi.active) {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) settingsUi.touch(e.x, e.y)
            return true
        }

        // Bonus games use real screen pixels and support several fingers at once
        if (bonus.active) {
            if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                val i = e.actionIndex
                bonus.touch(e.getX(i), e.getY(i))
            }
            return true
        }

        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (won > 0f) {
                    if (spelled) {
                        val currentUser = userManager.getCurrentUser()
                        if (userManager.getStars(currentUser) >= 5) {
                            userManager.setStars(currentUser, 0)
                            bonus.start(width.toFloat(), height.toFloat())
                        } else newRound()
                    }
                }
                else if (hypot(x - 333, y - 718) < 120) { play(giggle); sparkle(333f, 718f) }
                else if (hypot(x - 1090, y - 750) < 140) { play(win, .4f); sparkle(1090f, 750f) }
                else if (hypot(x - speaker.x, y - speaker.y) < 70) settingsUi.open(SettingsPage.SOUND)
                else if (hypot(x - gear.x, y - gear.y) < 70) settingsUi.open(SettingsPage.MENU)
                else if (userPill.contains(x, y)) userDialog()
                else drag = coins.filter { it.state == REST && hypot(x - it.x, y - it.y) < COIN_R * 1.3f }
                    .minByOrNull { hypot(x - it.x, y - it.y) }
                    ?.also {
                        it.x = it.sx // resting coins ride the band, so snap back to the real slot first
                        it.y = it.sy
                        it.vx = 0f
                        it.vy = 0f
                        it.state = DRAG
                        dragMode = 0
                        touchX = x
                        touchY = y
                        slideBase = it.sx
                        aim = null
                        say(it.ch.toString(), false)
                    }
            }
            MotionEvent.ACTION_MOVE -> drag?.let {
                val rx = x - touchX
                val ry = y - touchY
                if (dragMode == 0) {
                    if (abs(rx) >= 28f && abs(rx) > 1.5f * max(0f, ry)) dragMode = 1
                    else if (ry >= 28f && ry > .8f * abs(rx)) dragMode = 2
                } else if (dragMode == 1 && ry > 90f) {
                    // finger went down: stop sliding and start pulling from where the coin is now
                    it.slot = nearestSlot(it.x)
                    it.sx = it.x
                    it.sy = physicsEngine.coinRestYOnBand(it.x)
                    touchX = x
                    touchY = y
                    dragMode = 2
                }
                if (dragMode == 1) {
                    it.x = (slideBase + x - touchX).coerceIn(slotXs[0], slotXs[4])
                }
                if (dragMode == 2) {
                    var dx = x - touchX
                    var dy = max(0f, y - touchY)
                    val len = hypot(dx, dy)
                    val m = physicsEngine.maxPull
                    if (len > m) { dx *= m / len; dy *= m / len }
                    it.x = (it.sx + dx).coerceIn(190f + COIN_R, 1262f - COIN_R)
                    it.y = (it.sy + dy).coerceIn(278f + COIN_R, physicsEngine.rubberBandY(it.x) + physicsEngine.maxStretch - COIN_R)
                    planAim(it)
                }
            }
            MotionEvent.ACTION_UP -> drag?.let {
                if (dragMode == 2) planAim(it)
                val shot = aim
                if (dragMode == 2 && shot != null) {
                    it.vx = shot.vx
                    it.vy = shot.vy
                    it.state = FREE
                    it.t = 0f
                    it.age = 0f
                    wobble = 1f
                    play(twang)
                    prefs.edit().putBoolean("guided", true).apply()
                } else {
                    settle(it) // a tap or a slide: the coin stays where it was put on the band
                    if (dragMode == 2) { it.x = it.sx; it.y = it.sy }
                }
                drag = null
                dragMode = 0
                aim = null
            }
            MotionEvent.ACTION_CANCEL -> cancelDrag()
        }
        return true
    }

    private fun topCoins(): List<Pair<Float, Char>> =
        word.indices.filter { i -> physicsEngine.holes.none { it.index == i } }.map { rowX[it] to word[it] }
    private fun topR() = TOP_R

    /** Everything solid in the top row: the fixed coins AND any hole that is already filled. */
    private fun solidTopCoins(): List<Pair<Float, Char>> =
        word.indices.filter { i -> physicsEngine.holes.none { it.index == i && !it.filled } }.map { rowX[it] to word[it] }

    private fun step(dt: Float) {
        physicsEngine.step(
            dt = dt,
            coins = coins,
            topCoins = solidTopCoins(),
            topR = topR(),
            onSinkSuccess = { _ ->
                play(win)
                mood = 1
                if (needed.isEmpty()) {
                    won = .01f
                    val user = userManager.getCurrentUser()
                    userManager.setStars(user, userManager.getStars(user) + 1)
                    spell()
                } else {
                    moodT = 1.5f
                    say(if (voice() == 1) "Good! Now find the ${letterText()}." else "Good! One more. ${word.lowercase()}", false)
                }
            },
            onSinkWrong = { coin ->
                misses++
                mood = -1
                moodT = 2.5f
                say(if (coin.ch in needed) "Right letter! Try the other hole." else "Almost! Try again.", false)
            },
            onHitSound = { vol -> play(hit, vol) },
            onFallSound = { play(fall) }
        )
    }

    private fun circle(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        paint.style = Paint.Style.FILL; paint.color = color; c.drawCircle(x, y, r, paint)
    }
    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int) {
        paint.style = Paint.Style.FILL; paint.color = color; paint.textSize = size
        paint.textAlign = Paint.Align.CENTER; paint.typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
        c.drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }
    private fun dark(color: Int) = Color.rgb(Color.red(color) * 7 / 10, Color.green(color) * 7 / 10, Color.blue(color) * 7 / 10)
    private fun coin(c: Canvas, x: Float, y: Float, r: Float, color: Int, ch: Char) {
        circle(c, x + 4, y + 10, r, 0x44000000)
        circle(c, x, y, r, dark(color))
        circle(c, x, y - r * .05f, r * .92f, color)
        circle(c, x, y - r * .05f, r * .72f, dark(color))
        circle(c, x, y - r * .02f, r * .66f, color)
        text(c, ch.toString(), x, y - r * .03f, r * 1.05f, Color.WHITE)
    }

    /** Height of the rubber band at x: the wobbling curve normally, the stretched V while a coin is pulled. */
    private fun bandYAt(x: Float, d: Coin?, wobbleOffset: Float): Float {
        if (d == null) {
            val t = ((x - 195f) / 1058f).coerceIn(0f, 1f)
            return physicsEngine.rubberBandY(x) + 2f * t * (1f - t) * wobbleOffset
        }
        val px = d.x
        val py = d.y + COIN_R
        return if (x <= px) 1968f + (py - 1968f) * ((x - 195f) / max(1f, px - 195f))
        else 1968f + (py - 1968f) * ((1253f - x) / max(1f, 1253f - px))
    }

    private fun sparkle(x: Float, y: Float) { spark.set(x, y); sparkT = 1f }

    private fun buddy(c: Canvas, b: Bitmap, x: Float, isBear: Boolean) {
        val px = x + b.width / 2f
        val y = if (won > .5f) 2050f else if (isBear) 1025f else 1015f
        val foot = y + b.height
        val phase = if (isBear) 0f else 2f
        var angle = if ((time + phase) % 6 < 1.2f) sin(time * 12) * 5 else 0f
        drag?.let { angle = ((it.x - px) / 90).coerceIn(-8f, 8f) }
        if (moodT > 0 && mood < 0) angle = if (isBear) -9f else 9f
        val jump = if (mood > 0) abs(sin(time * 7 + phase)) * 70 else 0f
        c.save()
        c.translate(0f, -jump)
        c.rotate(angle, px, foot)
        c.scale(1f, 1f + .018f * sin(time * 2.5f + phase), px, foot)
        c.drawBitmap(b, x, y, paint)
        if (isBear && (time % 3.7f) < .15f) for (ex in floatArrayOf(101f, 179f)) {
            circle(c, x + ex, y + 108, 13f, 0xFF9C6238.toInt())
            paint.color = 0xFF3B2416.toInt()
            c.drawRect(x + ex - 12, y + 108, x + ex + 12, y + 113, paint)
        }
        if (mood > 0) text(c, "👏", px, y + 200, 80f, Color.WHITE)
        c.restore()
    }

    private fun bubble(c: Canvas, s: String, x: Float, y: Float) {
        paint.textSize = 44f
        val w = paint.measureText(s) / 2 + 45
        paint.style = Paint.Style.FILL; paint.color = Color.WHITE
        c.drawRoundRect(x - w, y - 50, x + w, y + 50, 45f, 45f, paint)
        circle(c, x, y - 55, 16f, Color.WHITE)
        text(c, s, x, y, 44f, 0xFF4E342E.toInt())
    }

    private fun aimGuide(c: Canvas, d: Coin) {
        val dx = d.sx - d.x
        val dy = d.sy - d.y
        val power = min(1f, hypot(dx, dy) / physicsEngine.maxPull)
        val heat = Color.HSVToColor(floatArrayOf(120f * (1 - power), .9f, .95f))

        // power meter
        paint.style = Paint.Style.FILL; paint.color = 0xDD263238.toInt()
        c.drawRoundRect(205f, 1420f, 285f, 1890f, 40f, 40f, paint)
        paint.color = heat
        c.drawRoundRect(217f, 1878f - 446f * power, 273f, 1878f, 28f, 28f, paint)
        text(c, "${(power * 100).toInt()}%", 245f, 1940f, 52f, 0xFF263238.toInt())

        val s = aim ?: return
        val color = when {
            s.holeX == null -> 0xFFFFEA00.toInt()
            s.holeCh == d.ch -> 0xFF00E676.toInt()
            else -> 0xFFFF7043.toInt()
        }
        s.path.forEach { p ->
            circle(c, p.first, p.second, 18f, 0xFF212121.toInt())
            circle(c, p.first, p.second, 12f, color)
        }
        if (s.holeX != null) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 16f; paint.color = color
            c.drawCircle(s.holeX, HY, 112f + 10f * sin(time * 10), paint)
        }
    }

    /** Bigger picture clue with a glowing, spinning rainbow border. */
    private fun wordPicture(c: Canvas) {
        val x = 724f
        val y = 1400f
        val pulse = (sin(time * 4) + 1) / 2
        circle(c, x, y, 145f + 22f * pulse, Color.argb((150 - 100 * pulse).toInt(), 255, 214, 0))
        circle(c, x, y, 132f, Color.WHITE)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 18f
        paint.strokeCap = Paint.Cap.ROUND
        for (i in 0..9) {
            paint.color = colors[i % colors.size]
            c.drawArc(x - 136, y - 136, x + 136, y + 136, time * 90 + i * 36, 22f, false, paint)
        }
        text(c, Words.emoji[word] ?: "", x, y, 160f + 10f * pulse, Color.BLACK)
    }

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0f else min(.033f, (now - last) / 1e9f)
        last = now
        // fixed physics step, so the aim guide and the real flight always agree
        acc += dt
        var n = 0
        while (acc >= STEP && n < 12) { step(STEP); acc -= STEP; n++ }
        if (n == 12) acc = 0f
        wobble *= exp(-6 * dt)
        // Coins resting on the rubber band move with it (wobble after a shot, stretch while pulling)
        val bandE = if (drag == null) sin(now / 1.8e7f) * 170 * wobble else 0f
        val pc = if (dragMode == 2) drag else null
        arrangeBand(dt)
        for (k in coins) if (k.state == REST) k.y = bandYAt(k.x, pc, bandE) - COIN_R
        if (won > 0) won += dt
        time += dt; intro -= dt; sparkT -= dt
        if (moodT > 0) { moodT -= dt; if (moodT <= 0 && won == 0f) mood = 0 }

        // Bonus game replaces the whole screen while it is active
        if (bonus.active) {
            bonus.update(dt)
            bonus.draw(c, width.toFloat(), height.toFloat())
            postInvalidateOnAnimation()
            return
        }

        scale = min(width / 1449f, height / 2576f)
        ox = (width - 1449 * scale) / 2; oy = (height - 2576 * scale) / 2
        c.drawColor(0xFF2E6B35.toInt())
        c.save(); c.translate(ox, oy); c.scale(scale, scale)
        // one picture, larger than the board, so every screen shape is filled with no seams
        c.drawBitmap(board, null, RectF(-500f, -540f, 1949f, 3116f), paint)

        // Top bar buttons (positioned at the very top, outside play board)
        circle(c, speaker.x, speaker.y + 6f, 55f, 0xFF1D5C99.toInt())
        circle(c, speaker.x, speaker.y, 55f, 0xFF3D9BE9.toInt())
        text(c, if (voice() == 2 && !sfx()) "🔇" else "🔊", speaker.x, speaker.y, 55f, Color.WHITE)

        val currentUser = userManager.getCurrentUser()
        paint.style = Paint.Style.FILL
        paint.color = 0xFF1565C0.toInt()
        c.drawRoundRect(userPill, 55f, 55f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = 0xFF90CAF9.toInt()
        c.drawRoundRect(userPill.left + 4f, userPill.top + 4f, userPill.right - 4f, userPill.bottom - 4f, 51f, 51f, paint)
        text(c, "👤 $currentUser", 724f, 120f, 48f, Color.WHITE)

        circle(c, gear.x, gear.y + 6f, 55f, 0xFF1D5C99.toInt())
        circle(c, gear.x, gear.y, 55f, 0xFF3D9BE9.toInt())
        text(c, "⚙", gear.x, gear.y, 68f, Color.WHITE)

        // Stars display (below top bar)
        val stars = userManager.getStars(currentUser)
        text(c, "★".repeat(min(5, stars)) + "☆".repeat(max(0, 5 - stars)), 724f, 230f, 85f, 0xFFFF8F00.toInt())

        // copy the painted hole for the second hole
        for (h in physicsEngine.holes) if (h.x != HX) {
            c.save()
            c.clipPath(Path().apply { addCircle(h.x, HY, 104f, Path.Direction.CW) })
            c.drawBitmap(board, Rect(1121, 869, 1329, 1077), RectF(h.x - 104, HY - 104, h.x + 104, HY + 104), paint)
            c.restore()
        }

        if (won == 0f && physicsEngine.holes.size > 1) for (h in physicsEngine.holes) if (!h.filled) {
            val pulse = (sin(time * 4f) + 1f) / 2f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 10f
            paint.color = Color.argb((120 + 100 * pulse).toInt(), 255, 213, 79)
            c.drawCircle(h.x, HY, TOP_R + 12f + 8f * pulse, paint)
        }
        for ((i, p) in topCoins().withIndex())
            coin(c, p.first, HY, topR(), colors[if (i < topCoins().size / 2) 0 else 1], p.second)

        wordPicture(c)
        if (won <= .5f) {
            buddy(c, bear, 195f, true); buddy(c, fox, 975f, false)
            if (moodT > 0 && mood < 0) bubble(c, "Almost! Try again.", 450f, 1640f)
            else if (intro > 3) bubble(c, "Hi! Let's play!", 370f, 1640f)
            else if (intro > 0) bubble(c, if (voice() == 1) "Find the ${letterText()}!" else "Spell the word!", 1000f, 1640f)
        }
        if (misses >= 2 && won == 0f) coins.filter { it.ch in needed && it.state == REST }.forEach {
            circle(c, it.x, it.y, COIN_R + 22 + 10 * sin(time * 6), 0xAAFFEB3B.toInt())
        }

        // rubber band
        val band = Path().apply { moveTo(195f, 1968f) }
        val d = pc
        if (d != null) { band.lineTo(d.x, d.y + COIN_R); band.lineTo(1253f, 1968f) }
        else band.quadTo(724f, 2272f + sin(now / 1.8e7f) * 170 * wobble, 1253f, 1968f)
        paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND
        paint.color = 0xFFA82824.toInt(); paint.strokeWidth = 26f; c.drawPath(band, paint)
        paint.color = if (d == null) 0xFFE9483F.toInt() else
            Color.HSVToColor(floatArrayOf(120f * (1 - min(1f, hypot(d.sx - d.x, d.sy - d.y) / physicsEngine.maxPull)), .9f, .95f))
        paint.strokeWidth = 16f; c.drawPath(band, paint)
        for (k in coins.sortedBy { if (it === drag) 1 else 0 }) {
            if (k === drag) circle(c, k.x, k.y, COIN_R + 14f, 0x99FFF59D.toInt())
            val r = when (k.state) {
                SINK -> COIN_R * (1 - .5f * min(1f, k.t / .6f))
                DONE -> TOP_R
                else -> COIN_R
            }
            coin(c, k.x, k.y, r, k.color, k.ch)
        }

        if (d != null) aimGuide(c, d)

        if (won > .5f) {
            congratsOverlay.draw(
                c = c,
                won = won,
                word = word,
                lit = lit,
                spelled = spelled,
                colors = colors,
                balloonsEmpty = true,
                drawBuddy = { canvas, isBear, x, _ ->
                    buddy(canvas, if (isBear) bear else fox, x, isBear)
                },
                drawBubble = { canvas, text, x, y ->
                    bubble(canvas, text, x, y)
                }
            )
        }
        if (!prefs.getBoolean("guided", false) && drag == null && won == 0f) {
            val p = time % 1.8f / 1.8f
            text(c, "👆", 724f, 2070f + 170 * p, 130f, Color.BLACK)
            bubble(c, "Pull and let go!", 724f, 1780f)
        }
        if (sparkT > 0) for (i in 0..7) {
            val a = i * PI.toFloat() / 4
            val d = 60 + 160 * (1 - sparkT)
            text(c, "✨", spark.x + cos(a) * d, spark.y + sin(a) * d, 60f, Color.YELLOW)
        }
        c.restore()
        settingsUi.update(dt)
        settingsUi.draw(c, width.toFloat(), height.toFloat())
        postInvalidateOnAnimation()
    }
}