@file:Suppress("DEPRECATION")
package org.cleantv.launcher

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.min
import kotlin.math.roundToInt

internal fun stepPattern(index: Int, delta: Int, count: Int): Int {
    require(index in 0 until count && delta in -1..1)
    return (index + delta + count) % count
}

/** Manual patterns only. No timed cycling, window brightness override or system display changes. */
class PanelTestActivity : Activity() {
    private val patterns = listOf(
        R.string.panel_gray to intArrayOf(Color.GRAY),
        R.string.panel_dark to intArrayOf(Color.rgb(26,26,26)),
        R.string.panel_black to intArrayOf(Color.BLACK),
        R.string.panel_white to intArrayOf(Color.WHITE),
        R.string.panel_red to intArrayOf(Color.RED),
        R.string.panel_green to intArrayOf(Color.GREEN),
        R.string.panel_blue to intArrayOf(Color.BLUE),
        R.string.panel_steps to IntArray(17) { val c = it * 255 / 16; Color.rgb(c,c,c) },
        R.string.panel_bars to intArrayOf(Color.WHITE, Color.YELLOW, Color.CYAN, Color.GREEN,
            Color.MAGENTA, Color.RED, Color.BLUE, Color.BLACK)
    )
    private var current = 0
    private lateinit var screen: View
    private lateinit var title: TextView
    private val hideTitle = Runnable { title.visibility = View.GONE }
    private val timeout = Runnable { finish() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        val scale = resources.displayMetrics.let { min(it.widthPixels / 960f, it.heightPixels / 540f) }
        fun px(value: Int) = (value * scale).roundToInt()
        screen = object : View(this) {
            private val fill = Paint()
            override fun onDraw(canvas: Canvas) {
                val bars = patterns[current].second
                bars.forEachIndexed { index, color ->
                    fill.color = color
                    val left = index * width / bars.size
                    val right = (index + 1) * width / bars.size
                    canvas.drawRect(left.toFloat(), 0f, right.toFloat(), height.toFloat(), fill)
                }
            }
        }
        title = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(16).toFloat())
            setPadding(px(23), px(12), px(23), px(12))
            gravity = Gravity.CENTER
            background = shape(0xe3221e1a.toInt(), px(14))
        }
        setContentView(FrameLayout(this).apply {
            addView(screen, -1, -1)
            addView(title, FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                .apply { bottomMargin = px(36) })
            setOnClickListener { advance(1) }
        })
    }

    override fun onResume() {
        super.onResume()
        advance(0)
    }

    private fun advance(delta: Int) {
        current = stepPattern(current, delta, patterns.size)
        screen.invalidate()
        title.text = listOf("${current + 1} / ${patterns.size}", getString(patterns[current].first),
            getString(R.string.panel_keys)).joinToString("     ·     ")
        title.removeCallbacks(hideTitle)
        title.visibility = if (delta == 0) View.VISIBLE else View.GONE
        if (delta == 0) title.postDelayed(hideTitle, 3500)
        screen.removeCallbacks(timeout)
        screen.postDelayed(timeout, 60_000)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val delta = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> 0
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) advance(delta)
        return true
    }

    override fun onPause() {
        title.removeCallbacks(hideTitle)
        screen.removeCallbacks(timeout)
        super.onPause()
    }
}
