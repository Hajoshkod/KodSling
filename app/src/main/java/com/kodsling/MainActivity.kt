// Developed by Hajoshkod // 2026
package com.kodsling

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import java.util.Locale

class MainActivity : Activity() {
    private var tts: TextToSpeech? = null
    private var ready = false
    private lateinit var game: GameView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        game = GameView(this) { s, queue -> say(s, queue) }
        setContentView(game)
        hideSystemUI()
        tts = TextToSpeech(this) {
            if (it == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                tts?.setSpeechRate(0.75f)
                tts?.setPitch(1.2f)
                ready = true
                game.greet()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemUI()
        }
    }

    private fun hideSystemUI() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.setDecorFitsSystemWindows(false)
                window.insetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                )
            }
        } catch (_: Exception) {}
    }

    private fun say(s: String, queue: Boolean) {
        if (ready) tts?.speak(s, if (queue) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, "w")
    }

    override fun onPause() {
        super.onPause()
        tts?.stop()
        game.cancelDrag()
    }

    override fun onDestroy() {
        tts?.shutdown()
        game.release()
        super.onDestroy()
    }
}
