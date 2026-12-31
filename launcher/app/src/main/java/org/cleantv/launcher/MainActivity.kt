@file:Suppress("DEPRECATION")

package org.cleantv.launcher

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.*
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.StateListDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.*
import android.widget.*
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val storage by lazy { getSharedPreferences("home", MODE_PRIVATE) }
    private val pictures by lazy { ArtCache(applicationContext) }
    private val wall by lazy { Wallpaper(applicationContext) }
    private val scale by lazy {
        val screen = Point().also { windowManager.defaultDisplay.getRealSize(it) }
        min(screen.x / 960f, screen.y / 540f)
    }
    internal fun px(v: Int) = (v * scale).roundToInt().coerceAtLeast(1)
    private val tabs = listOf(R.string.favorites, R.string.applications, R.string.inputs)
    private val heights = listOf(70, 87, 116)
    private val mode get() = storage.getInt("mode", 0).coerceIn(0, 2)
    private val swatch get() = storage.getInt("swatch", 0).coerceIn(0, 2)
    private val columns get() = storage.getInt("columns", 5).coerceIn(3, 7)
    private val height get() = storage.getInt("height", 1).coerceIn(0, 2)
    private val motion get() = storage.getBoolean("motion", true)
    private lateinit var palette: Palette
    private lateinit var root: LinearLayout
    private lateinit var hero: LinearLayout
    private lateinit var heading: TextView
    private lateinit var hint: TextView
    private lateinit var status: TextView
    private lateinit var empty: TextView
    private lateinit var grid: GridView
    private lateinit var tiles: Tiles
    private lateinit var top: List<View>
    private var apps = emptyMap<String,Entry>()
    private var sources = emptyList<Entry>()
    private var photo: Bitmap? = null
    private var shelf = Shelf(emptyList(), emptyList(), emptySet())
    private var original: Shelf? = null
    private var page = 0
    private var loaded = false
    private var failed = false
    private var moving: String? = null
    private var dialog: AlertDialog? = null

    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            pictures.clear()
            refresh()
        }
    }
    private val connection = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = network()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        page = state?.getInt("page", 0)?.coerceIn(0,2) ?: 0
        immersive()
        layout()
        refresh()
        worker.execute {
            val stored = runCatching { wall.load() }.getOrNull() ?: return@execute
            runOnUiThread { if (!isDestroyed) wallpaper(stored) }
        }
        observe(packages, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        })
        observe(connection, IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION))
    }

    private fun observe(receiver: BroadcastReceiver, filter: IntentFilter) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, filter)
    }

    override fun onResume() {
        super.onResume()
        network()
        if (page == 2 && loaded) refreshSources()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        dialog?.dismiss()
        cancelMove()
        page = 0
        render(0)
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putInt("page", page)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    private fun immersive() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) pictures.clear()
    }

    override fun onDestroy() {
        dialog?.dismiss()
        unregisterReceiver(connection)
        unregisterReceiver(packages)
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun refresh() {
        worker.execute {
            val result = runCatching { applications() }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val initial = !loaded
                val position = grid.selectedItemPosition
                failed = result.isFailure
                loaded = true
                if (!failed) {
                    cancelMove()
                    apps = result.getOrThrow()
                    fun ids(key: String) = storage.getString(key, null)?.split(',')?.filter { it.isNotEmpty() }
                    shelf = Shelf.read(apps.keys.toList(), ids("order").orEmpty(), ids("favourites"),
                        ids("hidden").orEmpty().toSet(), columns - 1)
                    if (apps.isNotEmpty() && !storage.contains("favourites")) save()
                }
                render(if (initial || grid.hasFocus()) position.coerceAtLeast(0) else null)
            }
        }
        if (page == 2) refreshSources()
    }

    private fun refreshSources() {
        worker.execute {
            val available = runCatching { inputs() }.getOrDefault(emptyList())
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                sources = available
                if (page == 2) render(grid.selectedItemPosition.coerceAtLeast(0))
            }
        }
    }

    private fun save() {
        storage.edit().putString("order", shelf.order.joinToString(","))
            .putString("favourites", shelf.favourites.joinToString(","))
            .putString("hidden", shelf.hidden.joinToString(",")).apply()
    }

    private fun horizontal() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun LinearLayout.space() = addView(Space(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
    private fun LinearLayout.gap(v: Int) = addView(Space(this@MainActivity), px(v), 1)
    private fun text(label: String, size: Int, medium: Boolean = false) = TextView(this).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
        includeFontPadding = false
        setTextColor(palette.text)
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun button(label: Int, icon: Int? = null, click: () -> Unit): View {
        val states = arrayOf(intArrayOf(android.R.attr.state_focused),
            intArrayOf(android.R.attr.state_selected), intArrayOf())
        val colours = ColorStateList(states, intArrayOf(palette.onAccent, palette.accent, palette.text))
        val view = if (icon == null) {
            text(getString(label), 15, true).apply {
                setTextColor(colours)
                gravity = Gravity.CENTER
                setPadding(px(17), 0, px(17), 0)
            }
        } else {
            ImageView(this).apply {
                setPadding(px(9), px(9), px(9), px(9))
                setImageResource(icon)
                imageTintList = colours
                contentDescription = getString(label)
            }
        }
        return view.apply {
            id = View.generateViewId()
            isFocusable = true
            setOnClickListener { click() }
            background = StateListDrawable().apply {
                addState(states[0], shape(palette.accent, px(24)))
                addState(states[1], shape(palette.picked, px(24)))
                addState(states[2], shape(if (icon != null) palette.surface else Color.TRANSPARENT, px(24)))
            }
        }
    }

    private fun layout() {
        palette = Palette(mode, swatch)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Landscape(palette, photo)
            setPadding(px(43), px(22), px(43), px(15))
        }
        val header = horizontal()
        header.gap(5)
        header.addView(ImageView(this).apply { setImageResource(R.drawable.logo) }, px(38), px(38))
        header.gap(9)
        header.addView(text("CleanTV", 23, true))
        header.space()
        top = tabs.mapIndexed { i, title -> button(title) {
            page = i
            render(0)
            if (page == 2) refreshSources()
        }}
        top.forEach { header.addView(it, -2, px(40)) }
        header.space()
        header.addView(button(R.string.tune, R.drawable.tune) { personalise() }, px(40), px(40))
        header.gap(10)
        header.addView(button(R.string.system, R.drawable.settings) { open(Intent(Settings.ACTION_SETTINGS)) }, px(40), px(40))
        header.gap(5)
        root.addView(header, -1, px(46))
        hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(8), 0, 0, 0)
            gravity = Gravity.CENTER_VERTICAL
        }
        fun clock(size: Int, format: String, isDate: Boolean = false) = TextClock(this).apply {
            format24Hour = format
            format12Hour = if (isDate) format else "h:mm a"
            setTextColor(if (isDate) palette.quiet else palette.text)
            typeface = Typeface.create(if (isDate) "sans-serif" else "sans-serif-light", Typeface.NORMAL)
            includeFontPadding = false
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
            if (!isDate) letterSpacing = -.035f
        }
        hero.addView(clock(76, "HH:mm"))
        val metadata = horizontal()
        metadata.addView(clock(17, DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEdMMMM"), true))
        metadata.gap(18)
        metadata.addView(View(this).apply { background = shape(palette.quiet, px(2)) }, px(3), px(3))
        metadata.gap(18)
        status = text("", 15, true)
        metadata.addView(status)
        hero.addView(metadata, -1, px(34))
        root.addView(hero, -1, px(170))
        val line = horizontal()
        line.gap(10)
        heading = text("", 21, true)
        hint = text("", 13).apply { setTextColor(palette.quiet) }
        line.addView(heading)
        line.space()
        line.addView(hint)
        line.gap(10)
        root.addView(line, -1, px(42))
        empty = text("", 16).apply {
            setTextColor(palette.quiet)
            gravity = Gravity.CENTER
            setPadding(px(20), px(42), px(20), 0)
        }
        root.addView(empty)
        grid = GridView(this).apply {
            id = View.generateViewId()
            numColumns = columns
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            horizontalSpacing = px(2)
            verticalSpacing = px(2)
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFocusableInTouchMode = true
            setOnItemClickListener { _, _, i, _ -> activate(i) }
            setOnItemLongClickListener { _, _, i, _ -> menu(i); true }
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = tiles.highlight()
                override fun onNothingSelected(parent: AdapterView<*>?) = tiles.highlight()
            }
            setOnFocusChangeListener { _, _ -> tiles.highlight() }
        }
        tiles = Tiles(this, grid, palette, pictures, worker, heights[height], motion)
        grid.adapter = tiles
        root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        network()
        render(0)
    }

    private fun network() {
        val caps = runCatching {
            val manager = getSystemService(ConnectivityManager::class.java)!!
            manager.getNetworkCapabilities(manager.activeNetwork)
        }.getOrNull()
        val (label, icon) = when {
            caps == null -> R.string.offline to R.drawable.offline
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> R.string.wifi to R.drawable.wifi
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> R.string.ethernet to R.drawable.ethernet
            else -> R.string.network to R.drawable.wifi
        }
        status.setText(label)
        val symbol = getDrawable(icon)?.mutate()?.apply {
            setTint(if (caps == null) palette.quiet else palette.accent)
            setBounds(0, 0, px(18), px(18))
        }
        status.setCompoundDrawablesRelative(symbol, null, null, null)
        status.compoundDrawablePadding = px(6)
    }

    private fun render(index: Int? = null) {
        top.forEachIndexed { i, view -> view.isSelected = i == page }
        heading.setText(if (page == 1) R.string.all_apps else tabs[page])
        val entries = when {
            page == 2 -> sources
            !loaded -> emptyList()
            else -> shelf.visible(page == 0).mapNotNull { apps[it] }
        }
        val addButton = if (loaded && !failed && page == 0 && moving == null &&
            shelf.visible(false).size > entries.size) {
            listOf(Entry(getString(R.string.add), null, symbol = R.drawable.plus))
        } else emptyList()
        hint.text = when {
            moving != null -> getString(R.string.move_help)
            entries.isNotEmpty() && page != 2 -> getString(R.string.hold)
            else -> ""
        }
        tiles.entries = entries + addButton
        val heroHeight = px(if (page == 0 && tiles.count <= columns) 202 else 170)
        if (hero.layoutParams.height != heroHeight) {
            hero.layoutParams = LinearLayout.LayoutParams(-1, heroHeight)
        }
        tiles.stars = if (page == 1) shelf.favourites.toSet() else emptySet()
        tiles.moving = moving
        tiles.notifyDataSetChanged()
        val isEmpty = tiles.count == 0
        empty.visibility = if (isEmpty) View.VISIBLE else View.GONE
        empty.setText(when {
            !loaded -> R.string.loading
            page == 2 -> R.string.no_inputs
            failed -> R.string.app_error
            else -> R.string.no_apps
        })
        grid.visibility = if (isEmpty) View.GONE else View.VISIBLE
        if (isEmpty) {
            if (index != null) top[page].requestFocus()
        } else if (index != null) {
            grid.nextFocusUpId = top[page].id
            grid.requestFocus()
            grid.setSelection(index.coerceIn(0, tiles.count - 1))
            grid.post { tiles.highlight() }
        }
    }

    private fun activate(position: Int) {
        val entry = tiles.entries.getOrNull(position) ?: return
        if (entry.intent == null) {
            page = 1
            render(0)
            notify(R.string.add_help)
        } else open(entry.intent)
    }

    private fun menu(position: Int) {
        val entry = tiles.entries.getOrNull(position) ?: return
        val id = entry.id ?: return
        if (moving != null) return
        val labels = mutableListOf(if (id in shelf.favourites) R.string.unfavorite else R.string.add_favorite,
            R.string.hide, R.string.app_info)
        if (shelf.visible(page == 0).size > 1) labels.add(1, R.string.move)
        choose(entry.title, labels.map { getString(it) }) { which ->
            when (labels[which]) {
                R.string.move -> {
                    original = shelf
                    moving = id
                }
                R.string.hide -> shelf = shelf.copy(hidden = shelf.hidden + id)
                R.string.app_info -> open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$id")))
                else -> shelf = shelf.toggle(id)
            }
            if (moving == null) save()
            render(position)
        }
    }

    private fun cancelMove() {
        original?.let { shelf = it }
        original = null
        moving = null
    }

    private var consumed = -1
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key = event.keyCode
        if (event.action == KeyEvent.ACTION_UP && key == consumed) {
            consumed = -1
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        val chosen = moving
        if (chosen != null) {
            val delta = when (key) {
                KeyEvent.KEYCODE_DPAD_LEFT -> -1
                KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                KeyEvent.KEYCODE_DPAD_UP -> -columns
                KeyEvent.KEYCODE_DPAD_DOWN -> columns
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    save()
                    original = null
                    moving = null
                    0
                }
                KeyEvent.KEYCODE_BACK -> { cancelMove(); 0 }
                else -> return super.dispatchKeyEvent(event)
            }
            if (delta != 0) shelf = shelf.move(page == 0, chosen, delta)
            render(shelf.visible(page == 0).indexOf(chosen))
        } else if (key == KeyEvent.KEYCODE_MENU && grid.isFocused && page != 2) {
            menu(grid.selectedItemPosition)
        } else if (key == KeyEvent.KEYCODE_BACK && (page != 0 || grid.isFocused)) {
            if (page != 0) {
                page = 0
                render(0)
            } else top[page].requestFocus()
        } else if (key == KeyEvent.KEYCODE_DPAD_UP && grid.isFocused && grid.selectedItemPosition < columns) {
            top[page].requestFocus()
        } else if (key == KeyEvent.KEYCODE_DPAD_DOWN && !grid.isFocused && tiles.count > 0) {
            grid.requestFocus()
            grid.setSelection(0)
        } else return super.dispatchKeyEvent(event)
        consumed = key
        return true
    }

    private fun choose(title: String, options: List<String>, onPick: (Int) -> Unit) {
        if (options.isEmpty()) return
        val theme = if (palette.light) AlertDialog.THEME_DEVICE_DEFAULT_LIGHT else AlertDialog.THEME_DEVICE_DEFAULT_DARK
        dialog?.dismiss()
        dialog = AlertDialog.Builder(this, theme).setTitle(title)
            .setItems(options.toTypedArray()) { _, i -> onPick(i) }.show()
    }

    private fun personalise() {
        val modes = listOf(R.string.dark, R.string.light, R.string.oled)
        val colours = listOf(R.string.mint, R.string.ice, R.string.rose)
        val sizes = listOf(R.string.compact, R.string.normal, R.string.large)
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        fun action(label: Int, value: String? = null, handler: () -> Unit) {
            actions.add((getString(label) + if (value == null) "" else "    ·    $value") to handler)
        }
        fun setNumber(name: String, value: Int) {
            storage.edit().putInt(name, value).apply()
            layout()
        }
        fun select(label: Int, key: String, values: List<Int>, selected: Int) {
            action(label, getString(values[selected])) {
                choose(getString(label), values.map { getString(it) }) { setNumber(key, it) }
            }
        }
        select(R.string.themes, "mode", modes, mode)
        select(R.string.accent, "swatch", colours, swatch)
        action(R.string.columns, columns.toString()) {
            choose(getString(R.string.columns), (3..7).map { it.toString() }) { setNumber("columns", it + 3) }
        }
        select(R.string.size, "height", sizes, height)
        action(R.string.motion, getString(if (motion) R.string.yes else R.string.no)) {
            storage.edit().putBoolean("motion", !motion).apply()
            layout()
        }
        if (shelf.hidden.isNotEmpty()) action(R.string.hidden, shelf.hidden.size.toString()) {
            val ids = shelf.hidden.toList()
            choose(getString(R.string.hidden_help), ids.map { apps[it]?.title ?: it }) {
                shelf = shelf.copy(hidden = shelf.hidden - ids[it])
                save()
                render(0)
            }
        }
        action(R.string.wallpaper) {
            open(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            }, PICK_PICTURE)
        }
        if (photo != null) action(R.string.reset_wall) {
            worker.execute { wall.clear() }
            wallpaper(null)
        }
        action(R.string.home) {
            if (Build.VERSION.SDK_INT >= 29) {
                val manager = getSystemService(RoleManager::class.java)
                if (manager != null && manager.isRoleAvailable(RoleManager.ROLE_HOME) &&
                    !manager.isRoleHeld(RoleManager.ROLE_HOME)) {
                    open(manager.createRequestRoleIntent(RoleManager.ROLE_HOME), REQUEST_HOME)
                    return@action
                }
            }
            open(Intent(Settings.ACTION_HOME_SETTINGS))
        }
        choose(getString(R.string.tune), actions.map { it.first }) { actions[it].second() }
    }

    private fun wallpaper(value: Bitmap?) {
        photo = value
        root.background = Landscape(palette, value)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_PICTURE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        worker.execute {
            val image = runCatching { wall.import(uri) }.getOrNull()
            runOnUiThread {
                if (!isDestroyed) {
                    if (image != null) wallpaper(image) else notify(R.string.image_error)
                }
            }
        }
    }

    private fun open(intent: Intent, request: Int = -1) {
        try {
            if (request < 0) startActivity(intent) else startActivityForResult(intent, request)
        } catch (_: ActivityNotFoundException) {
            notify(R.string.unavailable)
        } catch (_: SecurityException) {
            notify(R.string.unavailable)
        }
    }

    private fun notify(message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        const val PICK_PICTURE = 1
        const val REQUEST_HOME = 2
    }
}
