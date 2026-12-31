@file:Suppress("DEPRECATION")
package org.cleantv.launcher

import android.app.Activity
import android.graphics.Typeface
import android.media.MediaCodecList
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Display
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.NumberFormat
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

/** Read-only snapshot. A display mode is not evidence that a specific stream will play. */
class VideoInfoActivity : Activity() {
    private val colors by lazy {
        val style = HomeSettings(getSharedPreferences("home", MODE_PRIVATE)::getInt)
        Palette(style.mode, style.swatch)
    }
    private val scale by lazy {
        resources.displayMetrics.let { min(it.widthPixels / 960f, it.heightPixels / 540f) }
    }
    private val hz by lazy { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 3 } }
    private val worker = Executors.newSingleThreadExecutor()
    private val unknown get() = getString(R.string.video_unknown)
    private fun px(v: Int) = (v * scale).roundToInt().coerceAtLeast(1)
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun label(value: String, size: Int, color: Int = colors.quiet) = TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
        setTextColor(color)
        includeFontPadding = false
        if (size >= 16) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun LinearLayout.caption(id: Int) {
        addView(label(getString(id), 14).apply { setPadding(0, px(15), 0, px(5)) })
    }

    private fun LinearLayout.entry(title: String, description: String? = null) {
        val heading = label(title, 16, colors.text)
        val detail = description?.let { label(it, 13).apply { setPadding(0, px(3), 0, 0) } }
        val card = column().apply {
            setPadding(px(16), px(11), px(16), px(11))
            isFocusable = true
            if (Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false)
            addView(heading)
            if (detail != null) addView(detail)
            background = shape(colors.surface, px(11))
            setOnFocusChangeListener { _, active ->
                background = shape(if (active) colors.accent else colors.surface, px(11))
                heading.setTextColor(if (active) colors.onAccent else colors.text)
                detail?.setTextColor(if (active) colors.onAccent else colors.quiet)
            }
        }
        addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(6) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (!colors.light) setTheme(R.style.Night)
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        val screen = read { windowManager.defaultDisplay }
        val active = read { screen?.mode }
        val frame = LinearLayout(this).apply {
            setPadding(px(44), px(36), px(44), px(36))
            background = Landscape(colors, scene = if (colors.beige) 4 else 3)
        }
        val ui = label(unknown, 19, colors.text)
        frame.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            val size = dimensions(r - l, b - t)
            if (ui.text.toString() != size) ui.text = size
        }
        val info = column().apply {
            setPadding(px(23), px(22), px(23), px(18))
            background = shape(colors.surface, px(24))
            addView(ImageView(this@VideoInfoActivity).apply {
                setImageResource(R.drawable.tv)
                setColorFilter(colors.accent)
            }, px(36), px(36))
            caption(R.string.video_current)
            addView(label(active?.let { dimensions(it.physicalWidth, it.physicalHeight) } ?: unknown,
                29, colors.text))
            addView(label(rate(active?.refreshRate), 19, colors.accent))
            caption(R.string.video_ui)
            addView(ui)
            caption(R.string.video_hdr)
            val hdr = if (Build.VERSION.SDK_INT >= 24) read {
                screen?.hdrCapabilities?.supportedHdrTypes
            } else null
            addView(label(hdrNames(hdr), 17, colors.text))
            addView(label(getString(R.string.video_limits), 13).apply {
                setPadding(0, px(17), 0, 0)
            })
        }
        frame.addView(info, LinearLayout.LayoutParams(px(340), -1).apply { marginEnd = px(32) })
        val list = column()
        val scroll = ScrollView(this).apply {
            isFocusable = false
            isSmoothScrollingEnabled = false
            addView(list)
        }
        val right = column().apply {
            addView(label(getString(R.string.video_info), 26, colors.text))
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(label(getString(R.string.video_keys), 13).apply { setPadding(0, px(10), 0, 0) })
        }
        frame.addView(right, LinearLayout.LayoutParams(0, -1, 1f))
        list.caption(R.string.video_modes)
        val modes = read {
            screen?.supportedModes?.map { mode ->
                val title = dimensions(mode.physicalWidth, mode.physicalHeight) + "   ·   " +
                    rate(mode.refreshRate)
                val hdr = if (Build.VERSION.SDK_INT >= 34) read { mode.supportedHdrTypes } else null
                title to hdr?.let { hdrNames(it) }
            }?.distinct()
        }.orEmpty()
        if (modes.isEmpty()) list.entry(unknown)
        else modes.forEach { (name, hdr) -> list.entry(name, hdr) }
        list.caption(R.string.video_decoders)
        val loading = label(getString(R.string.video_reading), 14)
        list.addView(loading)
        setContentView(frame)
        list.getChildAt(1).apply { isFocusableInTouchMode = true; requestFocus() }
        worker.execute {
            val report = read { decoders() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                list.removeView(loading)
                when {
                    report == null -> list.entry(unknown)
                    report.isEmpty() -> list.entry(getString(R.string.video_empty))
                    else -> report.forEach { (title, detail) -> list.entry(title, detail) }
                }
            }
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun dimensions(w: Int, h: Int) = if (w > 0 && h > 0) "$w × $h" else unknown
    private fun rate(value: Float?) = if (value != null && value.isFinite() && value > 0)
        getString(R.string.video_rate, hz.format(value.toDouble())) else unknown

    private fun hdrNames(types: IntArray?): String {
        if (types == null) return unknown
        return types.distinct().joinToString(" · ") {
            when (it) {
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
                Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
                else -> "HDR #$it"
            }
        }.ifEmpty { getString(R.string.video_empty) }
    }

    // Keep MIME identity for unknown vendor formats. Never infer acceleration from codec names.
    private fun format(mime: String) = when (mime) {
        "video/avc" -> "H.264 / AVC"
        "video/hevc" -> "H.265 / HEVC"
        "video/x-vnd.on2.vp8" -> "VP8"
        "video/x-vnd.on2.vp9" -> "VP9"
        "video/av01" -> "AV1"
        "video/dolby-vision" -> "Dolby Vision"
        "video/mp4v-es" -> "MPEG-4 Visual"
        "video/mpeg2" -> "MPEG-2"
        "video/3gpp" -> "H.263"
        else -> mime
    }

    private fun decoders(): List<Pair<String, String?>> {
        val result = mutableListOf<Pair<String, String?>>()
        var partial = false
        for (codec in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
            if (Thread.currentThread().isInterrupted) break
            val ok = read {
                if (!codec.isEncoder && (Build.VERSION.SDK_INT < 29 || !codec.isAlias)) {
                    val types = codec.supportedTypes.filter { it.startsWith("video/") }
                    if (types.isNotEmpty()) {
                        val category = when {
                            Build.VERSION.SDK_INT < 29 -> R.string.video_other
                            codec.isHardwareAccelerated -> R.string.video_hw
                            codec.isSoftwareOnly -> R.string.video_sw
                            else -> R.string.video_other
                        }
                        val subtitle = getString(category) + " · " + codec.name
                        types.forEach { result += format(it) to subtitle }
                    }
                }
                true
            }
            if (ok == null) partial = true
        }
        if (partial) result += getString(R.string.video_partial) to null
        return result.distinct().sortedBy { it.first }
    }

    private inline fun <T> read(block: () -> T): T? = try {
        block()
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        null
    }
}
