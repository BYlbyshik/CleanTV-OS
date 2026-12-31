@file:Suppress("DEPRECATION")

package org.cleantv.launcher

import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.*

internal data class SheetRow(
    val title: String,
    val value: String? = null,
    val icon: Int? = null,
    val sample: Int? = null,
    val marked: Boolean = false,
    val summary: String? = null,
    val open: () -> Unit
)

/** A single side sheet. The home screen remains visible while previewing choices. */
internal class RemoteSheet(
    private val host: MainActivity,
    private val palette: Palette,
    private val title: String,
    private val subtitle: String,
    private val rows: List<SheetRow>,
    private val position: Int,
    private val parent: (() -> Unit)?,
    private val wide: Boolean = false
) : Dialog(host, android.R.style.Theme_Material_Dialog_NoActionBar) {
    private fun px(v: Int) = host.px(v)
    private fun column() = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
    private fun label(size: Int, colour: Int, medium: Boolean = false) = TextView(host).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
        includeFontPadding = false
        setTextColor(colour)
        gravity = Gravity.CENTER_VERTICAL
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        ellipsize = TextUtils.TruncateAt.END
        maxLines = 1
    }

    private inner class Option : LinearLayout(host) {
        private val icon = ImageView(host)
        private val name = label(15, palette.text, true)
        private val summary = label(12, palette.quiet)
        private val value = label(13, palette.quiet)
        private val arrow = ImageView(host)
        private val active = shape(palette.accent, px(13))
        private val resting = shape(palette.picked, px(13))

        init {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(12), 0, px(12), 0)
            layoutParams = AbsListView.LayoutParams(-1, px(46))
            addView(icon, LayoutParams(px(22), px(22)).apply { marginEnd = px(10) })
            val copy = column().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(name, -1, px(21))
                addView(summary, -1, px(17))
            }
            addView(copy, LayoutParams(0, -1, 1f))
            value.maxWidth = px(135)
            addView(value, LayoutParams(-2, -1).apply { marginStart = px(4) })
            addView(arrow, LayoutParams(px(16), px(16)).apply { marginStart = px(8) })
        }

        fun bind(row: SheetRow) {
            name.text = row.title
            summary.text = row.summary
            summary.visibility = if (row.summary.isNullOrBlank()) GONE else VISIBLE
            layoutParams.height = px(if (row.summary.isNullOrBlank()) 46 else 54)
            value.text = row.value
            value.visibility = if (row.value == null) GONE else VISIBLE
            icon.visibility = if (row.icon != null || row.sample != null) VISIBLE else GONE
            icon.setImageDrawable(null)
            icon.background = null
            row.icon?.let { icon.setImageResource(it) }
            row.sample?.let { icon.background = shape(it, px(12), px(2), palette.surface) }
            arrow.setImageResource(if (row.marked) R.drawable.home_check else R.drawable.home_chevron)
            tag = row
            paintSelection(isSelected)
        }

        private fun paintSelection(selected: Boolean) {
            val marked = (tag as? SheetRow)?.marked == true
            val fore = if (selected) palette.onAccent else if (marked) palette.accent else palette.text
            background = if (selected) active else if (marked) resting else null
            name.setTextColor(fore)
            icon.setColorFilter(if (selected) fore else palette.accent)
            value.setTextColor(if (selected) fore else palette.quiet)
            summary.setTextColor(if (selected) fore else palette.quiet)
            arrow.setColorFilter(if (selected || marked) fore else palette.quiet)
        }

        override fun setSelected(selected: Boolean) {
            super.setSelected(selected)
            if (tag != null) paintSelection(selected)
        }
    }

    fun display() {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val window = requireNotNull(this.window)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.setGravity(Gravity.END or Gravity.CENTER_VERTICAL)
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(if (palette.beige) .19f else .32f)
        window.decorView.systemUiVisibility = host.window.decorView.systemUiVisibility
        val body = column().apply {
            background = shape(mix(palette.base, palette.surface, .48f), px(23), px(1),
                mix(palette.base, palette.text, .15f))
            setPadding(px(17), px(19), px(17), px(14))
        }
        fun info(line: TextView, height: Int) {
            line.setPadding(px(9), 0, px(9), 0)
            body.addView(line, -1, px(height))
        }
        info(label(11, palette.accent, true).apply {
            setText(R.string.as_brand)
            letterSpacing = .08f
        }, 19)
        info(label(24, palette.text, true).apply { text = title }, 35)
        info(label(13, palette.quiet).apply {
            text = subtitle
            maxLines = 2
        }, 42)
        val list = ListView(host).apply {
            divider = ColorDrawable(Color.TRANSPARENT)
            dividerHeight = px(3)
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = true
            scrollBarStyle = View.SCROLLBARS_OUTSIDE_INSET
            overScrollMode = View.OVER_SCROLL_NEVER
            isFocusableInTouchMode = true
            adapter = object : BaseAdapter() {
                override fun getCount() = rows.size
                override fun getItem(position: Int) = rows[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, recycled: View?, parent: ViewGroup): View =
                    (recycled as? Option ?: Option()).apply { bind(rows[position]) }
            }
            setOnItemClickListener { _, _, index, _ ->
                dismiss()
                rows.getOrNull(index)?.open?.invoke()
            }
        }
        body.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        info(label(12, palette.quiet).apply { text = host.getString(R.string.home_menu_hint) }, 30)
        setContentView(body)
        setOnCancelListener { parent?.invoke() }
        setOnKeyListener { _, key, event ->
            when (key) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (event.action == KeyEvent.ACTION_UP) cancel()
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (event.action == KeyEvent.ACTION_UP) {
                        val index = list.selectedItemPosition
                        if (index in rows.indices) {
                            dismiss()
                            rows[index].open()
                        }
                    }
                    true
                }
                else -> false
            }
        }
        show()
        window.attributes = window.attributes.apply {
            x = px(16)
            width = px(if (wide) 450 else 388)
            height = px(500)
        }
        list.requestFocus()
        list.setSelection(position.coerceIn(rows.indices))
    }
}
