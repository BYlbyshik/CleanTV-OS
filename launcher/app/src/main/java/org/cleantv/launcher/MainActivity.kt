@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package org.cleantv.launcher

import android.app.Activity
import android.content.*
import android.content.res.ColorStateList
import android.text.TextUtils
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
    @Volatile internal var homeFocused = false
        private set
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
    private lateinit var look: HomeSettings
    private val columns get() = look.columns
    private var inviteVisible = false
    private var invitation: LinearLayout? = null
    private val release by lazy { packageManager.getPackageInfo(packageName, 0).versionCode }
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
    private var dialog: android.app.Dialog? = null
    private var controlToken = 0
    private var returnToTool: Int? = null
    private var resumed = false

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
        if (HomeSettings(storage::getInt).mode in listOf(0, 2)) setTheme(R.style.Night)
        super.onCreate(state)
        TvDiagnostics.event(this, "launcher_start")
        look = HomeSettings(storage::getInt)
        page = state?.getInt("page", look.startup)?.coerceIn(0, 2) ?: look.startup
        inviteVisible = showInvite(storage.getInt("invitation", -1), release,
            state?.takeIf { it.containsKey("inviteVisible") }?.getBoolean("inviteVisible"))
        immersive()
        layout()
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::backToHome)
        }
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
        resumed = true
        visible = true
        HomeShortcut.sync(this)
        TvDiagnostics.event(this, "return_to_home")
        homeFocused = hasWindowFocus()
        network()
        AutoCare.onHome(this)
        returnToTool?.let {
            returnToTool = null
            controls(ControlPage.EXTRAS, it)
        }
        if (page == 2 && loaded) refreshSources()
    }

    override fun onPause() {
        resumed = false
        visible = false
        controlToken++
        homeFocused = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        returnToTool = null
        if (intent.hasCategory(Intent.CATEGORY_HOME)) TvDiagnostics.event(this, "home_intent")
        consumed = -1
        controlToken++
        dialog?.dismiss()
        cancelMove()
        page = look.startup
        render(0)
        if (page == 2) refreshSources()
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putInt("page", page)
        state.putBoolean("inviteVisible", inviteVisible)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        homeFocused = hasFocus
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
                val first = initial && inviteVisible
                render(if (!first && (initial || grid.hasFocus())) position.coerceAtLeast(0) else null)
                if (first) top[page].requestFocus()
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
                if (page == 2) render(if (grid.hasFocus()) grid.selectedItemPosition.coerceAtLeast(0) else null)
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

    private fun actionButton(title: Int, icon: Int? = null, action: () -> Unit): TextView {
        val focus = intArrayOf(android.R.attr.state_focused)
        val colours = ColorStateList(arrayOf(focus, intArrayOf()), intArrayOf(palette.onAccent, palette.accent))
        return text(getString(title), 14, true).apply {
            isFocusable = true
            gravity = Gravity.CENTER
            setTextColor(colours)
            setPadding(px(14), 0, px(14), 0)
            if (icon != null) {
                val glyph = this@MainActivity.getDrawable(icon)?.mutate()?.apply {
                    setTintList(colours)
                    setBounds(0, 0, px(18), px(18))
                }
                setCompoundDrawablesRelative(glyph, null, null, null)
                compoundDrawablePadding = px(7)
            }
            background = StateListDrawable().apply {
                addState(focus, shape(palette.accent, px(24)))
                addState(intArrayOf(), shape(palette.picked, px(24), px(1),
                    mix(palette.picked, palette.accent, .30f)))
            }
            setOnClickListener { action() }
        }
    }

    private fun hideInvitation() {
        inviteVisible = false
        invitation?.let { root.removeView(it) }
        invitation = null
        render(grid.selectedItemPosition.coerceAtLeast(0))
    }

    private fun openSetup() {
        if (inviteVisible) hideInvitation()
        open(Intent(this, SetupActivity::class.java))
    }

    private fun welcome(): LinearLayout = horizontal().apply {
        background = shape(palette.surface, px(17), px(1), mix(palette.surface, palette.accent, .25f))
        setPadding(px(16), 0, px(14), 0)
        addView(ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.home_magic)
            setColorFilter(palette.accent)
        }, px(25), px(25))
        gap(15)
        val copy = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            val home = resolvedHome()
            val target = HomeReturn.target(this@MainActivity, home)
            val stock = home.label?.takeUnless { home.ours || HomeReturn.active(this@MainActivity, target)
                || HomeShortcut.ready(this@MainActivity, target) }
            addView(text(getString(if (stock == null) R.string.home_invite else R.string.return_invite), 16, true), -1, px(22))
            val hint = if (stock == null) getString(R.string.home_invite_hint) else getString(R.string.return_hint, stock)
            addView(text(hint, 13).apply {
                setTextColor(palette.quiet)
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
            }, -1, px(21))
        }
        addView(copy, LinearLayout.LayoutParams(0, -1, 1f))
        gap(10)
        addView(actionButton(R.string.home_begin) { openSetup() }, -2, px(36))
        gap(6)
        addView(button(R.string.home_skip) { hideInvitation() }, -2, px(36))
    }

    private fun backdrop(): Landscape =
        Landscape(palette, photo.takeIf { storage.getBoolean("usePhoto", true) }, look.scene)

    private fun layout() {
        look = HomeSettings(storage::getInt)
        palette = Palette(look.mode, look.swatch)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = backdrop()
            setPadding(px(43), px(22), px(43), px(15))
        }
        val header = horizontal()
        header.gap(5)
        header.addView(ImageView(this).apply { setImageResource(R.drawable.logo) }, px(38), px(38))
        header.gap(9)
        header.addView(text(getString(R.string.as_brand), 24, true))
        header.space()
        top = tabs.mapIndexed { i, title -> button(title) {
            page = i
            render(0)
            if (page == 2) refreshSources()
        }}
        top.forEach { header.addView(it, -2, px(40)) }
        header.space()
        header.addView(actionButton(R.string.home_setup, R.drawable.home_magic) { openSetup() }, -2, px(40))
        header.gap(10)
        header.addView(button(R.string.tune, R.drawable.tune) { personalise() }, px(40), px(40))
        header.gap(10)
        val gear = button(R.string.ctl_title, R.drawable.settings) { controls() }
        gear.setOnLongClickListener { controls(ControlPage.EXTRAS); true }
        header.addView(gear, px(40), px(40))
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
            typeface = when {
                isDate -> Typeface.SANS_SERIF
                look.clock == 2 -> Typeface.DEFAULT_BOLD
                look.clock == 1 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
                else -> Typeface.create("sans-serif-light", Typeface.NORMAL)
            }
            includeFontPadding = false
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
            if (!isDate) letterSpacing = -.035f
        }
        if (look.hasClock) hero.addView(clock(look.clockSize, "HH:mm"))
        val metadata = horizontal()
        val showNetwork = storage.getBoolean("network", true)
        if (look.hasDate) {
            val skeleton = if (look.date == 0) "EEEEdMMMM" else "dMMM"
            metadata.addView(clock(17, DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), skeleton), true))
            if (showNetwork) {
                metadata.gap(18)
                metadata.addView(View(this).apply { background = shape(palette.quiet, px(2)) }, px(3), px(3))
                metadata.gap(18)
            }
        }
        status = text("", 15, true)
        if (showNetwork) metadata.addView(status)
        if (look.hasDate || showNetwork) hero.addView(metadata, -1, px(34))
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
            verticalSpacing = px((look.gutter - 3).coerceAtLeast(1))
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFocusableInTouchMode = true
            setOnItemClickListener { _, _, i, _ -> activate(i) }
            setOnItemLongClickListener { _, _, i, _ -> menu(i); true }
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    tiles.highlight()
                    if (page == 2) {
                        hint.text = listOfNotNull(
                            tiles.entries.getOrNull(position)?.connectionLabel?.let { getString(it) },
                            getString(R.string.ctl_source_key)
                        ).joinToString("  •  ")
                    }
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = tiles.highlight()
            }
            setOnFocusChangeListener { _, _ -> tiles.highlight() }
        }
        tiles = Tiles(this, grid, palette, pictures, worker, look, motion)
        grid.adapter = tiles
        root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        invitation = if (inviteVisible) welcome().also { bar ->
            root.addView(bar, LinearLayout.LayoutParams(-1, px(61)).apply {
                topMargin = px(7)
                marginStart = px(7)
                marginEnd = px(7)
            })
        } else null
        setContentView(root)
        if (inviteVisible) storage.edit().putInt("invitation", release).apply()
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
            page == 2 -> getString(R.string.ctl_source_key)
            entries.isNotEmpty() -> getString(R.string.hold)
            else -> ""
        }
        tiles.entries = entries + addButton
        hero.visibility = if (look.hero == 2) View.GONE else View.VISIBLE
        val heroHeight = px(look.bannerHeight(page == 0 && tiles.count <= columns, inviteVisible))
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
        fun runAction(label: Int) {
            when (label) {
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
        val choices = labels.map { label ->
            val icon = when (label) {
                R.string.move -> R.drawable.home_move
                R.string.hide -> R.drawable.home_hide
                R.string.app_info -> R.drawable.settings
                else -> R.drawable.star
            }
            SheetRow(getString(label), icon = icon) { runAction(label) }
        }
        sheet(entry.title, R.string.home_app_menu, choices)
    }

    private fun cancelMove() {
        original?.let { shelf = it }
        original = null
        moving = null
    }

    // Both TV remote BACK and system Back stay inside the launcher, even when
    // Android started us from a normal app tile instead of the HOME activity.
    override fun onBackPressed() = backToHome()

    private fun backToHome() {
        controlToken++
        val chosen = moving
        when {
            chosen != null -> {
                cancelMove()
                render(shelf.visible(page == 0).indexOf(chosen))
            }
            invitation?.hasFocus() == true -> {
                if (tiles.count > 0) grid.requestFocus() else top[page].requestFocus()
            }
            page != look.startup -> {
                page = look.startup
                render(0)
                if (page == 2) refreshSources()
            }
            else -> {
                if (!grid.hasFocus()) TvDiagnostics.event(this, "back_on_home")
                top[page].requestFocus()
            }
        }
    }

    private var consumed = -1
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key = event.keyCode
        if (key == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) backToHome()
            return true
        }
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
                else -> return super.dispatchKeyEvent(event)
            }
            if (delta != 0) shelf = shelf.move(page == 0, chosen, delta)
            render(shelf.visible(page == 0).indexOf(chosen))
        } else if (key == KeyEvent.KEYCODE_TV_INPUT || (key == KeyEvent.KEYCODE_MENU && page == 2)) {
            if (event.repeatCount == 0) controls(ControlPage.INPUTS)
        } else if (key == KeyEvent.KEYCODE_MENU) {
            if (grid.isFocused && page != 2 && tiles.entries.getOrNull(grid.selectedItemPosition)?.id != null)
                menu(grid.selectedItemPosition)
            else personalise()
        } else if (invitation?.hasFocus() == true && key == KeyEvent.KEYCODE_DPAD_UP) {
            if (tiles.count > 0) grid.requestFocus() else top[page].requestFocus()
        } else if (key == KeyEvent.KEYCODE_DPAD_UP && grid.isFocused && grid.selectedItemPosition < columns) {
            top[page].requestFocus()
        } else if (key == KeyEvent.KEYCODE_DPAD_DOWN && !grid.isFocused && invitation?.hasFocus() != true && tiles.count > 0) {
            grid.requestFocus()
            grid.setSelection(0)
        } else return super.dispatchKeyEvent(event)
        consumed = key
        return true
    }

    private fun controls(target: ControlPage = ControlPage.MAIN, position: Int = 0) {
        val token = ++controlToken
        val panel = TvControls(this, ::controlSheet, { open(it) }, { controls(it) }, { personalise() },
            { intent, row -> open(intent, FIRST_TOOL + row) })
        val waiting = Runnable {
            if (resumed && token == controlToken && !isDestroyed) notify(R.string.ctl_loading)
        }
        val view = root
        view.postDelayed(waiting, 400L)
        worker.execute {
            val loaded = runCatching { panel.read() }.isSuccess
            runOnUiThread {
                view.removeCallbacks(waiting)
                if (token != controlToken || !resumed || isFinishing || isDestroyed || dialog?.isShowing == true)
                    return@runOnUiThread
                if (loaded) panel.show(target, position) else notify(R.string.unavailable)
            }
        }
    }

    private fun controlSheet(page: ControlView) {
        if (isDestroyed || isFinishing || page.rows.isEmpty()) return
        dialog?.dismiss()
        dialog = RemoteSheet(this, palette, page.title, page.hint, page.rows, page.selected, page.back,
            wide = true).also { it.display() }
    }

    private fun sheet(title: String, help: Int, rows: List<SheetRow>, index: Int = 0,
                      back: (() -> Unit)? = null) {
        if (rows.isEmpty() || isDestroyed || isFinishing) return
        controlToken++
        dialog?.dismiss()
        dialog = RemoteSheet(this, palette, title, getString(help), rows, index, back).also { it.display() }
    }

    private fun licenses(back: () -> Unit) {
        worker.execute {
            val notice = runCatching { assets.open("third-party.txt").bufferedReader().use { it.readText() } }
            runOnUiThread {
                if (isFinishing || isDestroyed || dialog?.isShowing == true) return@runOnUiThread
                val content = notice.getOrNull() ?: return@runOnUiThread notify(R.string.unavailable)
                val page = android.app.Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar)
                val window = requireNotNull(page.window)
                window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                window.decorView.systemUiVisibility = this.window.decorView.systemUiVisibility
                val sheet = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(px(26), px(18), px(26), px(15))
                    background = shape(palette.surface, px(21))
                    addView(text(getString(R.string.home_licenses), 22, true), -1, px(38))
                }
                val scroll = ScrollView(this).apply {
                    isFocusableInTouchMode = true
                    addView(text(content, 14).apply {
                        setLineSpacing(px(3).toFloat(), 1f)
                        setPadding(0, px(8), px(8), px(8))
                    }, -1, -2)
                }
                sheet.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
                sheet.addView(text(getString(R.string.home_scroll), 13).apply {
                    setTextColor(palette.accent)
                }, -1, px(28))
                page.setContentView(sheet)
                page.setOnCancelListener { back() }
                dialog = page
                page.show()
                window.setLayout(px(720), px(482))
                scroll.requestFocus()
            }
        }
    }

    private fun personalise(section: Int = R.string.tune, position: Int = 0, parent: (() -> Unit)? = null) {
        val actions = mutableListOf<SheetRow>()
        fun action(label: Int, icon: Int, value: String? = null, handler: () -> Unit) {
            actions += SheetRow(getString(label), value, icon) { handler() }
        }
        fun resume(index: Int) = personalise(section, index, parent)
        fun group(label: Int, icon: Int) {
            val current = actions.size
            action(label, icon) { personalise(label, 0) { resume(current) } }
        }
        fun toggle(label: Int, icon: Int, key: String) {
            val current = actions.size
            val checked = storage.getBoolean(key, true)
            action(label, icon, getString(if (checked) R.string.yes else R.string.no)) {
                storage.edit().putBoolean(key, !checked).apply()
                layout()
                resume(current)
            }
        }
        fun select(label: Int, key: String, options: List<String>, index: Int,
                   offset: Int = 0, help: Int = R.string.home_pick,
                   order: List<Int> = options.indices.toList()) {
            val current = actions.size
            val custom = key == look.sceneKey && photo != null && storage.getBoolean("usePhoto", true)
            actions += SheetRow(getString(label),
                if (custom) getString(R.string.home_photo) else options[index]) {
                val rows = order.map { i ->
                    val sample = when (key) {
                        look.swatchKey -> Palette(look.mode, i).accent
                        "mode" -> Palette(i, if (i == 3) 6 else 0).base
                        else -> null
                    }
                    SheetRow(options[i], sample = sample, marked = !custom && i == index) {
                        storage.edit().apply {
                            putInt(key, i + offset)
                            if (key == look.sceneKey) putBoolean("usePhoto", false)
                        }.apply()
                        layout()
                        resume(current)
                    }
                }
                sheet(getString(label), help, rows, order.indexOf(index)) { resume(current) }
            }
        }
        fun names(vararg labels: Int) = labels.map { getString(it) }
        val help = when (section) {
            R.string.home_style -> {
                select(R.string.themes, "mode", names(R.string.dark, R.string.light, R.string.oled,
                    R.string.beige), look.mode, order = listOf(3, 0, 1, 2))
                select(R.string.accent, look.swatchKey, names(R.string.mint, R.string.ice, R.string.rose,
                    R.string.home_lilac, R.string.home_amber, R.string.home_lime, R.string.caramel,
                    R.string.cocoa, R.string.clay, R.string.sage), look.swatch,
                    order = if (palette.beige) listOf(6,7,8,9,0,1,2,3,4,5) else (0..9).toList())
                if (!palette.oled) {
                    select(R.string.home_scene, look.sceneKey, names(R.string.home_alps, R.string.home_aurora,
                        R.string.home_dusk, R.string.home_waves, R.string.home_solid, R.string.cat_hills), look.scene,
                        order = if (palette.beige) listOf(5,0,1,2,3,4) else (0..5).toList())
                }
                action(R.string.wallpaper, R.drawable.home_look) {
                    open(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                        putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                    }, PICK_PICTURE)
                }
                if (photo != null) {
                    if (!storage.getBoolean("usePhoto", true)) {
                        action(R.string.home_photo, R.drawable.home_look) {
                            storage.edit().putBoolean("usePhoto", true).apply()
                            layout()
                            resume(0)
                        }
                    }
                    action(R.string.reset_wall, R.drawable.home_look) {
                        worker.execute { wall.clear() }
                        wallpaper(null)
                        resume(0)
                    }
                }
                when {
                    photo != null && storage.getBoolean("usePhoto", true) -> R.string.home_photo_mode
                    palette.oled -> R.string.home_oled_hint
                    else -> R.string.home_theme_hint
                }
            }
            R.string.home_display -> {
                select(R.string.home_banner, "hero", names(R.string.home_panorama, R.string.home_small,
                    R.string.home_none), look.hero)
                if (look.hero != 2) {
                    select(R.string.home_clock, "clock", names(R.string.home_regular, R.string.compact,
                        R.string.home_heavy, R.string.home_none), look.clock)
                    select(R.string.home_date, "date", names(R.string.home_full, R.string.home_short,
                        R.string.home_none), look.date)
                    toggle(R.string.home_network, R.drawable.wifi, "network")
                }
                R.string.home_time_hint
            }
            R.string.home_layout -> {
                select(R.string.columns, "columns", (3..7).map { it.toString() }, columns - 3, 3)
                select(R.string.size, "height", names(R.string.compact, R.string.normal, R.string.large), look.height)
                select(R.string.home_density, "spacing", names(R.string.home_dense, R.string.normal,
                    R.string.home_space), look.spacing)
                select(R.string.home_labels, "labels", names(R.string.home_regular, R.string.home_heavy,
                    R.string.home_focus_only, R.string.home_none), look.labels)
                select(R.string.home_corners, "corner", names(R.string.home_angular, R.string.home_rounded,
                    R.string.home_pill), look.corner)
                R.string.home_grid_hint
            }
            else -> {
                action(R.string.home_setup, R.drawable.home_magic) { openSetup() }
                action(R.string.ctl_title, R.drawable.settings) { controls() }
                action(R.string.ctl_privacy, R.drawable.ctl_shield,
                    if (PrivacyShield.state.active) getString(R.string.ctl_active) else null) {
                    open(Intent(this, PrivacyActivity::class.java))
                }
                group(R.string.home_style, R.drawable.home_look)
                group(R.string.home_display, R.drawable.home_clock)
                group(R.string.home_layout, R.drawable.grid)
                select(R.string.home_startup, "startup", tabs.map { getString(it) }, look.startup,
                    help = R.string.home_start_hint)
                toggle(R.string.motion, R.drawable.tune, "motion")
                if (shelf.hidden.isNotEmpty()) {
                    val current = actions.size
                    action(R.string.hidden, R.drawable.home_hide, shelf.hidden.size.toString()) {
                        val hidden = shelf.hidden.map { id ->
                            SheetRow(apps[id]?.title ?: id, icon = R.drawable.grid) {
                                shelf = shelf.copy(hidden = shelf.hidden - id)
                                save()
                                render(0)
                                resume(current)
                            }
                        }
                        sheet(getString(R.string.hidden), R.string.hidden_help, hidden) { resume(current) }
                    }
                }
                action(R.string.home, R.drawable.home_place) { openSetup() }
                if (!resolvedHome().ours) {
                    action(R.string.exit_cattv, R.drawable.home_chevron) {
                        HomeReturnService.allowExit()
                        finish()
                    }
                }
                val licenseIndex = actions.size
                action(R.string.home_licenses, R.drawable.input) { licenses { resume(licenseIndex) } }
                R.string.home_direct
            }
        }
        sheet(getString(section), help, actions, position, parent)
    }

    private fun wallpaper(value: Bitmap?) {
        photo = value
        root.background = backdrop()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode in FIRST_TOOL until FIRST_TOOL + 4) {
            returnToTool = requestCode - FIRST_TOOL
            return
        }
        if (requestCode != PICK_PICTURE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        worker.execute {
            val image = runCatching { wall.import(uri) }.getOrNull()
            runOnUiThread {
                if (!isDestroyed) {
                    if (image != null) {
                        storage.edit().putBoolean("usePhoto", true).apply()
                        wallpaper(image)
                    } else notify(R.string.image_error)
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
        @Volatile internal var visible = false
            private set
        const val PICK_PICTURE = 1
        private const val FIRST_TOOL = 10
    }
}
