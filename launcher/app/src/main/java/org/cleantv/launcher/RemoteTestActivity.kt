@file:Suppress("DEPRECATION")

package org.cleantv.launcher

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.KeyEvent.*
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min
import kotlin.math.roundToInt

/** Closed list of remote controls. Text keys, HOME and BACK bypass the tester. */
internal enum class RemoteButton {
    UP, RIGHT, DOWN, LEFT, OK, VOLUME, CHANNEL, MEDIA, MENU, TV, COLOUR;

    companion object {
        fun from(code: Int): RemoteButton? = when (code) {
            KEYCODE_DPAD_UP -> UP
            KEYCODE_DPAD_RIGHT -> RIGHT
            KEYCODE_DPAD_DOWN -> DOWN
            KEYCODE_DPAD_LEFT -> LEFT
            KEYCODE_DPAD_CENTER, KEYCODE_ENTER, KEYCODE_BUTTON_A -> OK
            KEYCODE_VOLUME_UP, KEYCODE_VOLUME_DOWN, KEYCODE_VOLUME_MUTE -> VOLUME
            KEYCODE_CHANNEL_UP, KEYCODE_CHANNEL_DOWN, KEYCODE_LAST_CHANNEL -> CHANNEL
            KEYCODE_MEDIA_PLAY, KEYCODE_MEDIA_PLAY_PAUSE, KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_STOP,
            KEYCODE_MEDIA_NEXT, KEYCODE_MEDIA_PREVIOUS, KEYCODE_MEDIA_REWIND,
            KEYCODE_MEDIA_FAST_FORWARD, KEYCODE_MEDIA_RECORD -> MEDIA
            KEYCODE_MENU, KEYCODE_SETTINGS, KEYCODE_INFO, KEYCODE_GUIDE, KEYCODE_CAPTIONS -> MENU
            KEYCODE_TV, KEYCODE_TV_INPUT, KEYCODE_TV_INPUT_HDMI_1, KEYCODE_TV_INPUT_HDMI_2,
            KEYCODE_TV_INPUT_HDMI_3, KEYCODE_TV_INPUT_HDMI_4 -> TV
            KEYCODE_PROG_RED, KEYCODE_PROG_GREEN, KEYCODE_PROG_YELLOW, KEYCODE_PROG_BLUE -> COLOUR
            else -> null
        }
    }
}

/** A foreground test surface. The current press is discarded when focus is lost. */
class RemoteTestActivity : Activity() {
    private val colors by lazy {
        val style = HomeSettings(getSharedPreferences("home", MODE_PRIVATE)::getInt)
        Palette(style.mode, style.swatch)
    }
    private val scale by lazy {
        resources.displayMetrics.let { min(it.widthPixels / 960f, it.heightPixels / 540f) }
    }
    private fun px(v: Int) = (v * scale).roundToInt().coerceAtLeast(1)
    private lateinit var pad: Pad
    private lateinit var status: TextView
    private lateinit var key: TextView
    private lateinit var name: TextView
    private lateinit var code: TextView
    private lateinit var scan: TextView
    private lateinit var duration: TextView
    private lateinit var repeats: TextView
    private var active = false
    private var downCode = KEYCODE_UNKNOWN
    private var downAt = 0L
    private var repeat = 0

    private fun label(size: Int, color: Int = colors.text, strong: Boolean = false) =
        TextView(this).apply {
            isSaveEnabled = false
            gravity = Gravity.CENTER_VERTICAL
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
            setTextColor(color)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun metric(row: LinearLayout, title: Int): TextView {
        val value = label(23, strong = true)
        val block = column().apply {
            background = shape(mix(colors.surface, colors.accent, .075f), px(14))
            setPadding(px(17), 0, px(12), 0)
            gravity = Gravity.CENTER_VERTICAL
            addView(label(13, colors.quiet).apply { setText(title) }, -1, px(21))
            addView(value, -1, px(33))
        }
        row.addView(block, LinearLayout.LayoutParams(0, -1, 1f).apply {
            if (row.childCount > 0) marginStart = px(10)
        })
        return value
    }

    override fun onCreate(saved: Bundle?) {
        if (!colors.light) setTheme(R.style.Night)
        super.onCreate(saved)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        val frame = column().apply {
            background = Landscape(colors, scene = if (colors.beige) 4 else 3)
            setPadding(px(44), px(28), px(44), px(22))
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(this@RemoteTestActivity).apply { setImageResource(R.drawable.logo) }, px(40), px(40))
            addView(label(26, strong = true).apply {
                setText(R.string.remote_test)
                setPadding(px(16), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -1, 1f))
            addView(label(14, colors.accent, true).apply {
                setText(R.string.remote_exit)
                background = shape(colors.surface, px(22))
                setPadding(px(18), 0, px(18), 0)
                setOnClickListener { finish() }
                isFocusable = false
            }, -2, px(39))
        }
        frame.addView(header, -1, px(54))
        val row = LinearLayout(this)
        frame.addView(row, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = px(20) })
        pad = Pad()
        row.addView(pad, px(327), -1)
        val info = column().apply {
            background = shape(colors.surface, px(25))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(24), 0, px(24), 0)
        }
        row.addView(info, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = px(17) })
        status = label(15, colors.accent, true)
        key = label(31, strong = true)
        name = label(15, colors.quiet).apply { typeface = Typeface.MONOSPACE }
        info.addView(status, -1, px(24))
        info.addView(key, -1, px(47))
        info.addView(name, -1, px(25))
        val first = LinearLayout(this)
        val second = LinearLayout(this)
        info.addView(first, LinearLayout.LayoutParams(-1, px(78)).apply { topMargin = px(20) })
        info.addView(second, LinearLayout.LayoutParams(-1, px(78)).apply { topMargin = px(10) })
        code = metric(first, R.string.remote_code)
        scan = metric(first, R.string.remote_scan)
        duration = metric(second, R.string.remote_duration)
        repeats = metric(second, R.string.remote_repeats)
        frame.addView(label(14, colors.quiet).apply {
            setText(R.string.remote_hint)
            maxLines = 2
            setPadding(px(5), px(9), px(5), 0)
        }, -1, px(63))
        setContentView(frame)
        clear()
        pad.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        active = true
    }

    override fun onPause() {
        active = false
        clear()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && ::pad.isInitialized) clear()
    }

    private fun clear() {
        downCode = KEYCODE_UNKNOWN
        downAt = 0
        repeat = 0
        pad.show(null, false)
        status.setText(R.string.remote_wait)
        key.setText(R.string.remote_press)
        name.text = ""
        for (field in listOf(code, scan, duration, repeats)) field.setText(R.string.remote_empty)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!active || !hasWindowFocus() || event.action !in ACTION_DOWN..ACTION_UP)
            return super.dispatchKeyEvent(event)
        val button = RemoteButton.from(event.keyCode) ?: return super.dispatchKeyEvent(event)
        val pressed = event.action == ACTION_DOWN
        if (pressed && event.repeatCount == 0) {
            downCode = event.keyCode
            downAt = event.downTime
            repeat = 0
        }
        // Ignore release from the menu button that launched this activity and stale events.
        if (event.keyCode == downCode && downAt == event.downTime) {
            repeat = maxOf(repeat, event.repeatCount)
            pad.show(button, pressed)
            status.setText(when {
                event.isCanceled -> R.string.remote_cancel
                !pressed -> R.string.remote_up
                repeat > 0 -> R.string.remote_hold
                else -> R.string.remote_down
            })
            key.setText(when (button) {
                RemoteButton.UP -> R.string.remote_arrow_up
                RemoteButton.RIGHT -> R.string.remote_arrow_right
                RemoteButton.DOWN -> R.string.remote_arrow_down
                RemoteButton.LEFT -> R.string.remote_arrow_left
                RemoteButton.OK -> R.string.remote_ok
                RemoteButton.VOLUME -> R.string.remote_volume
                RemoteButton.CHANNEL -> R.string.remote_channel
                RemoteButton.MEDIA -> R.string.remote_media
                RemoteButton.MENU -> R.string.remote_menu
                RemoteButton.TV -> R.string.remote_tv
                RemoteButton.COLOUR -> R.string.remote_colour
            })
            name.text = KeyEvent.keyCodeToString(event.keyCode)
            code.text = event.keyCode.toString()
            scan.text = if (event.scanCode == 0) getString(R.string.remote_empty) else event.scanCode.toString()
            duration.text = getString(R.string.remote_ms, (event.eventTime - event.downTime).coerceAtLeast(0L))
            repeats.text = repeat.toString()
            if (!pressed) downCode = KEYCODE_UNKNOWN
        }
        return if (button == RemoteButton.VOLUME) super.dispatchKeyEvent(event) else true
    }

    /** Single focus target. Direction keys illuminate a sector instead of moving between fields. */
    private inner class Pad : View(this@RemoteTestActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val arrow = Path().apply { moveTo(-11f, -72f); lineTo(0f, -83f); lineTo(11f, -72f) }
        private val directions = listOf(RemoteButton.UP, RemoteButton.RIGHT, RemoteButton.DOWN, RemoteButton.LEFT)
        private val center = getString(R.string.remote_ok)
        private var selection: RemoteButton? = null
        private var held = false
        init {
            isFocusableInTouchMode = true
            isSaveEnabled = false
            contentDescription = getString(R.string.remote_test)
            background = shape(colors.surface, px(25), px(2), colors.accent)
        }

        fun show(button: RemoteButton?, pressed: Boolean) {
            if (selection == button && held == pressed) return
            selection = button
            held = pressed
            invalidate()
        }

        override fun onDraw(canvas: Canvas) = with(canvas) {
            save()
            translate(this@Pad.width / 2f, this@Pad.height / 2f)
            scale(this@RemoteTestActivity.scale, this@RemoteTestActivity.scale)
            paint.style = Paint.Style.FILL
            paint.color = colors.base
            drawCircle(0f, 0f, 126f, paint)
            paint.color = if (held) colors.accent else colors.picked
            drawCircle(0f, -145f, 5f, paint)
            val chosen = if (held) colors.accent else mix(colors.picked, colors.accent, .4f)
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            for (direction in directions) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 45f
                paint.color = if (selection == direction) chosen else colors.surface
                drawArc(-79f, -79f, 79f, 79f, -112f, 44f, false, paint)
                paint.color = if (held && selection == direction) colors.onAccent else colors.text
                paint.strokeWidth = 5f
                drawPath(arrow, paint)
                rotate(90f)
            }
            paint.style = Paint.Style.FILL
            paint.color = if (selection == RemoteButton.OK) chosen else colors.picked
            drawCircle(0f, 0f, 45f, paint)
            paint.color = if (held && selection == RemoteButton.OK) colors.onAccent else colors.accent
            paint.textSize = 23f
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textAlign = Paint.Align.CENTER
            drawText(center, 0f, -(paint.ascent() + paint.descent()) / 2f, paint)
            restore()
        }
    }
}
