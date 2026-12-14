package com.kodsling

import android.graphics.*
import kotlin.math.*

class CongratsOverlay {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val cardBounds = RectF()

    private fun circle(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        c.drawCircle(x, y, r, paint)
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.textSize = size
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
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

    fun draw(
        c: Canvas,
        won: Float,
        word: String,
        lit: Int,
        spelled: Boolean,
        colors: IntArray,
        balloonsEmpty: Boolean,
        drawBuddy: (Canvas, Boolean, Float, Float) -> Unit,
        drawBubble: (Canvas, String, Float, Float) -> Unit
    ) {
        if (won <= 0.5f) return

        // 1. Soft dim background backdrop
        paint.style = Paint.Style.FILL
        paint.color = 0xAA0B1021.toInt()
        c.drawRect(0f, 0f, 1449f, 2576f, paint)

        // 2. Animated pop-in scale for the card dialog
        val t = min(1f, (won - 0.5f) * 2.5f)
        val popScale = t + sin(t * PI.toFloat()) * 0.15f

        // Subtle golden star sparkles (replacing heavy raining rectangles)
        for (i in 0..14) {
            val angle = i * 0.42f + won * 0.8f
            val dist = 250f + (i * 37) % 400 + sin(won * 2f + i) * 30f
            val px = 724f + cos(angle) * dist
            val py = 1250f + sin(angle * 1.3f) * dist - (won * 80f % 200f)
            val alpha = ((sin(won * 4f + i) + 1f) * 0.5f * 180 + 75).toInt().coerceIn(0, 255)
            text(c, "✨", px, py, 42f + (i % 3) * 12f, Color.argb(alpha, 255, 215, 64))
        }

        c.save()
        c.scale(popScale, popScale, 724f, 1250f)

        // 3. Victory Card Container
        val cardLeft = 140f
        val cardTop = 600f
        val cardRight = 1309f
        val cardBottom = 1980f
        val radius = 56f

        // Card Drop Shadow
        cardBounds.set(cardLeft + 6f, cardTop + 14f, cardRight + 6f, cardBottom + 14f)
        paint.style = Paint.Style.FILL
        paint.color = 0x33000000
        c.drawRoundRect(cardBounds, radius, radius, paint)

        // Main White Card Background
        cardBounds.set(cardLeft, cardTop, cardRight, cardBottom)
        paint.color = 0xFFFFFFFF.toInt()
        c.drawRoundRect(cardBounds, radius, radius, paint)

        // Card Golden Border Accent
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 8f
        paint.color = 0xFFFFD54F.toInt()
        c.drawRoundRect(cardBounds, radius, radius, paint)

        // 4. Header Banner ("GREAT JOB!")
        paint.style = Paint.Style.FILL
        val headerY = cardTop + 130f
        paint.color = 0xFFFFB300.toInt()
        c.drawRoundRect(724f - 320f, headerY - 65f, 724f + 320f, headerY + 65f, 40f, 40f, paint)

        // Banner inner border
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = 0xFFFFF8E1.toInt()
        c.drawRoundRect(724f - 314f, headerY - 59f, 724f + 314f, headerY + 59f, 36f, 36f, paint)

        text(c, "🎉 GREAT JOB! 🎉", 724f, headerY, 82f, Color.WHITE)

        // 5. Word Emoji Artwork Container
        val emojiY = cardTop + 340f
        circle(c, 724f, emojiY + 4f, 125f, 0x1A000000)
        circle(c, 724f, emojiY, 125f, 0xFFF5F5F7.toInt())
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        paint.color = 0xFFFFE082.toInt()
        c.drawCircle(724f, emojiY, 125f, paint)

        text(c, Words.emoji[word] ?: "", 724f, emojiY, 140f, Color.BLACK)

        // 6. Coins Display & Spelling Animation
        val coinsY = cardTop + 670f
        val gap = if (word.length == 3) 260f else 210f
        val coinRadius = if (word.length == 3) 115f else 95f

        word.forEachIndexed { i, ch ->
            val x = 724f + (i - (word.length - 1) / 2f) * gap
            val offsetY = sin(won * 5f + i * 0.8f) * 18f

            // Lit glow effect when spelling out letters
            if (lit == i) {
                circle(c, x, coinsY + offsetY, coinRadius + 26f, 0xCCFFD54F.toInt())
                circle(c, x, coinsY + offsetY, coinRadius + 14f, 0xFFFFF176.toInt())
            }

            coin(c, x, coinsY + offsetY, coinRadius, colors[i % colors.size], ch)
        }

        // Word Text
        val wordTextY = cardTop + 910f
        text(c, word, 724f, wordTextY, 130f, 0xFF37474F.toInt())

        // 7. Action Button ("Tap to continue")
        val btnY = cardTop + 1150f
        val btnPulse = if (spelled) 1f + sin(won * 6f) * 0.04f else 1f

        c.save()
        c.scale(btnPulse, btnPulse, 724f, btnY)

        val btnW = 340f
        val btnH = 60f
        val btnColor = if (spelled) 0xFF4CAF50.toInt() else 0xFF78909C.toInt()

        // Button shadow
        paint.style = Paint.Style.FILL
        paint.color = 0x26000000
        c.drawRoundRect(724f - btnW, btnY - btnH + 6f, 724f + btnW, btnY + btnH + 6f, 40f, 40f, paint)

        // Button body
        paint.color = btnColor
        c.drawRoundRect(724f - btnW, btnY - btnH, 724f + btnW, btnY + btnH, 40f, 40f, paint)

        val btnText = if (spelled) "Tap to continue ▶" else "Spelling..."
        text(c, btnText, 724f, btnY, 52f, Color.WHITE)

        c.restore()

        c.restore()

        // Mascots at bottom if no balloon mini-game active
        if (balloonsEmpty) {
            drawBuddy(c, true, 195f, 2050f)
            drawBuddy(c, false, 975f, 2050f)
            drawBubble(c, "Super!", 340f, 2000f)
        }
    }
}
