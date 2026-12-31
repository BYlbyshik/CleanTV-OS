package org.cleantv.launcher

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.util.concurrent.Executor

internal fun shape(fill: Int, radius: Int, line: Int = 0, stroke: Int = 0) = GradientDrawable().apply {
    cornerRadius = radius.toFloat()
    setColor(fill)
    if (line > 0) setStroke(line, stroke)
}

internal class Tiles(
    private val host: MainActivity,
    private val grid: GridView,
    private val palette: Palette,
    private val art: ArtCache,
    private val worker: Executor,
    private val settings: HomeSettings,
    private val motion: Boolean
) : BaseAdapter() {
    var entries: List<Entry> = emptyList()
    var stars: Set<String> = emptySet()
    var moving: String? = null

    override fun getCount() = entries.size
    override fun getItem(position: Int) = entries[position]
    override fun getItemId(position: Int) = position.toLong()

    private val tileHeight = settings.tileHeight
    private fun px(v: Int) = host.px(v)

    private inner class Tile : LinearLayout(host) {
        val frame = FrameLayout(host)
        val card = FrameLayout(host)
        val artView = ImageView(host)
        val favourite = ImageView(host)
        val caption = TextView(host)
        var current: Entry? = null
        var highlight = false

        init {
            orientation = VERTICAL
            clipToPadding = false
            clipChildren = false
            isFocusable = false
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setPadding(px(settings.gutter), px(6), px(settings.gutter), px(4))
            frame.setPadding(px(5), px(5), px(5), px(5))
            card.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
                mix(palette.surface, palette.accent, .085f), palette.surface)).apply {
                cornerRadius = px(settings.radius).toFloat()
                setStroke(px(1), mix(palette.surface, palette.text, .085f))
            }
            card.clipToOutline = true
            card.addView(artView, FrameLayout.LayoutParams(-1, -1))
            favourite.setImageResource(R.drawable.star)
            favourite.setColorFilter(palette.accent)
            favourite.setPadding(px(4), px(4), px(4), px(4))
            favourite.background = shape(palette.base, px(12))
            card.addView(favourite, FrameLayout.LayoutParams(px(22), px(22), Gravity.TOP or Gravity.END).apply {
                topMargin = px(6)
                marginEnd = px(6)
            })
            frame.addView(card)
            addView(frame, LayoutParams(-1, px(tileHeight)))
            caption.gravity = Gravity.CENTER
            caption.setSingleLine()
            caption.ellipsize = TextUtils.TruncateAt.END
            caption.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(if (settings.labels == 1) 15 else 14).toFloat())
            if (settings.labels == 1) caption.typeface = android.graphics.Typeface.DEFAULT_BOLD
            caption.setPadding(px(3), 0, px(3), 0)
            caption.includeFontPadding = false
            addView(caption, LayoutParams(-1, px(23)))
        }

        fun outline(active: Boolean, force: Boolean = false) {
            if (active == highlight && !force) return
            highlight = active
            val colour = if (moving != null) palette.text else palette.accent
            frame.background = if (active) shape(Color.TRANSPARENT, px(settings.radius + 5), px(2), colour) else null
            caption.visibility = when {
                current?.id == null -> VISIBLE
                settings.labels == 3 -> INVISIBLE
                settings.labels == 2 && !active -> INVISIBLE
                else -> VISIBLE
            }
            caption.setTextColor(if (active) colour else palette.quiet)
            val scale = if (active) 1.035f else 1f
            frame.animate().cancel()
            if (motion && !force) {
                frame.animate().scaleX(scale).scaleY(scale).setDuration(95).start()
            } else {
                frame.scaleX = scale
                frame.scaleY = scale
            }
        }

        fun render(data: Artwork) {
            artView.clearColorFilter()
            val margin = if (data.wide) 0 else px(tileHeight / 6)
            artView.setPadding(margin, margin, margin, margin)
            artView.scaleType = if (data.wide) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
            artView.setImageBitmap(data.image)
        }

        fun bind(entry: Entry, active: Boolean) {
            current = entry
            contentDescription = entry.title
            caption.text = entry.title
            favourite.visibility = if (entry.id in stars) VISIBLE else GONE
            outline(active, true)
            val cached = entry.id?.let { art[it] }
            if (cached != null) {
                render(cached)
                return
            }
            artView.setImageResource(entry.symbol)
            artView.setColorFilter(palette.accent)
            val pad = px(tileHeight / 4)
            artView.setPadding(pad, pad, pad, pad)
            artView.scaleType = ImageView.ScaleType.FIT_CENTER
            val app = entry.app ?: return
            worker.execute {
                val data = art.load(app) ?: return@execute
                host.runOnUiThread {
                    if (!host.isDestroyed && current === entry) render(data)
                }
            }
        }
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView as? Tile ?: Tile()
        view.bind(entries[position], grid.isFocused && position == grid.selectedItemPosition)
        return view
    }

    fun highlight() {
        for (i in 0 until grid.childCount) {
            (grid.getChildAt(i) as? Tile)?.outline(grid.isFocused && grid.firstVisiblePosition + i == grid.selectedItemPosition)
        }
    }
}
