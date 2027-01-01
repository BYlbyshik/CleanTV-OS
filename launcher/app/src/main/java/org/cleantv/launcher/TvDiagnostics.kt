@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package org.cleantv.launcher

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.MediaStore
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

/** Single-process private storage. No worker, timer or disk writes while disabled. */
internal object TvDiagnostics {
    private fun prefs(context: Context) =
        context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = runCatching {
        prefs(context).getBoolean("enabled", false)
    }.getOrDefault(false)

    @Synchronized fun event(context: Context, code: String) {
        runCatching {
            if (!enabled(context)) return
            val store = prefs(context)
            val text = DiagnosticLog.append(store.getString("log", "").orEmpty(),
                System.currentTimeMillis(), code) ?: return
            store.edit().putString("log", text).apply()
        }
    }

    @Synchronized fun toggle(context: Context) {
        val next = !enabled(context)
        prefs(context).edit().putBoolean("enabled", next).apply()
        if (next) event(context, "diagnostics_enabled")
    }

    @Synchronized fun clear(context: Context) {
        prefs(context).edit().remove("log").apply()
    }

    fun entries(context: Context) = runCatching {
        DiagnosticLog.read(prefs(context).getString("log", "").orEmpty())
    }.getOrDefault(emptyList())
}

class DiagnosticsActivity : Activity() {
    private val colors by lazy {
        val style = HomeSettings(getSharedPreferences("home", MODE_PRIVATE)::getInt)
        Palette(style.mode, style.swatch)
    }
    private val scale by lazy {
        resources.displayMetrics.let { min(it.widthPixels / 960f, it.heightPixels / 540f) }
    }
    private val writer = Executors.newSingleThreadExecutor()
    private val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    private lateinit var body: LinearLayout
    private lateinit var viewport: ScrollView
    private lateinit var toggleButton: TextView
    private lateinit var state: TextView
    private lateinit var message: TextView
    private lateinit var previous: View
    private var report = ""
    private var saving = false
    private var confirmation: AlertDialog? = null

    private fun px(v: Int) = (v * scale).roundToInt().coerceAtLeast(1)
    private fun str(id: Int) = getString(id)
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun label(line: String, size: Int, shade: Int = colors.text, strong: Boolean = false) =
        TextView(this).apply {
            text = line
            setTextColor(shade)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
            if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (!colors.light) setTheme(R.style.Night)
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        val frame = LinearLayout(this).apply {
            setPadding(px(38), px(29), px(38), px(29))
            background = Landscape(colors, scene = if (colors.beige) 4 else 3)
        }
        val menu = column()
        frame.addView(menu, LinearLayout.LayoutParams(px(278), -1).apply { marginEnd = px(25) })
        menu.addView(label(str(R.string.as_brand), 14, colors.accent, true), -1, px(21))
        menu.addView(label(str(R.string.diag_title), 29, strong = true), -1, px(42))
        state = label("", 15, colors.accent, true)
        menu.addView(state, -1, px(39))

        body = column().apply { setPadding(px(18), px(5), px(18), px(18)) }
        viewport = ScrollView(this).apply {
            addView(body)
            isFocusable = true
            isFocusableInTouchMode = true
            overScrollMode = View.OVER_SCROLL_NEVER
            background = shape(colors.surface, px(18))
            setOnFocusChangeListener { _, active ->
                background = shape(colors.surface, px(18), if (active) px(3) else 0, colors.accent)
            }
            setOnKeyListener { _, key, event ->
                when (key) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (event.action == KeyEvent.ACTION_DOWN) previous.requestFocus()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (event.action == KeyEvent.ACTION_DOWN) {
                            val step = if (key == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                            smoothScrollBy(0, px(96) * step)
                        }
                        true
                    }
                    else -> false
                }
            }
        }
        fun action(id: Int, onClick: () -> Unit): TextView {
            val button = label(str(id), 16, strong = true).apply {
                setPadding(px(15), 0, px(12), 0)
                isFocusable = true
                isFocusableInTouchMode = true
                if (Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false)
                background = shape(colors.surface, px(12))
                setOnFocusChangeListener { _, active ->
                    setTextColor(if (active) colors.onAccent else colors.text)
                    background = shape(if (active) colors.accent else colors.surface, px(12))
                }
                setOnKeyListener { item, key, event ->
                    if (key != KeyEvent.KEYCODE_DPAD_RIGHT) return@setOnKeyListener false
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        previous = item
                        viewport.requestFocus()
                    }
                    true
                }
                setOnClickListener { if (!saving) onClick() }
            }
            menu.addView(button, LinearLayout.LayoutParams(-1, px(41)).apply { bottomMargin = px(6) })
            return button
        }
        toggleButton = action(R.string.diag_enable) {
            TvDiagnostics.toggle(this)
            refresh()
        }
        previous = toggleButton
        action(R.string.diag_refresh) { refresh() }
        action(R.string.diag_export) { chooseFile() }
        action(R.string.diag_local) { save(null) }
        action(R.string.diag_clear) { confirmClear() }
        action(R.string.diag_back) { finish() }

        message = label("", 13, colors.quiet).apply {
            setLineSpacing(px(2).toFloat(), 1f)
            setPadding(px(3), 0, px(3), 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        menu.addView(message, LinearLayout.LayoutParams(-1, 0, 1f))

        val right = column()
        right.addView(label(str(R.string.diag_summary), 23, strong = true), -1, px(40))
        right.addView(label(str(R.string.diag_hint), 13, colors.quiet), -1, px(31))
        right.addView(viewport, LinearLayout.LayoutParams(-1, 0, 1f))
        frame.addView(right, LinearLayout.LayoutParams(0, -1, 1f))
        setContentView(frame)
        refresh()
        toggleButton.requestFocus()
    }

    override fun onDestroy() {
        confirmation?.dismiss()
        writer.shutdown()
        super.onDestroy()
    }

    private fun confirmClear() {
        confirmation = AlertDialog.Builder(this)
            .setTitle(R.string.diag_clear_question)
            .setMessage(R.string.diag_clear_note)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.diag_clear) { _, _ ->
                TvDiagnostics.clear(this)
                refresh()
                message.setText(R.string.diag_cleared)
            }.show()
    }

    private fun flag(enabled: Boolean) = str(if (enabled) R.string.diag_yes else R.string.diag_no)
    private fun stamp(millis: Long) = date.format(Date(millis))
    private fun field(value: String?) = DiagnosticLog.deviceValue(value) ?: str(R.string.diag_unknown)

    private fun defaultHome(): String {
        if (resolvedHome().ours) return packageName
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val info = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        val name = DiagnosticLog.packageName(info?.packageName)
        if (name == null || info == null || info.name.endsWith(".FallbackHome") ||
            info.name.endsWith(".ResolverActivity") || info.name.endsWith(".ChooserActivity")) {
            return str(R.string.diag_not_set)
        }
        return name
    }

    private fun eventLabel(code: String): String = when (code) {
        "diagnostics_enabled" -> str(R.string.diag_event_diagnostics_enabled)
        "launcher_start" -> str(R.string.diag_event_launcher_start)
        "home_intent" -> str(R.string.diag_event_home_intent)
        "return_to_home" -> str(R.string.diag_event_return_to_home)
        "back_on_home" -> str(R.string.diag_event_back_on_home)
        "boot_received" -> str(R.string.diag_event_boot_received)
        "boot_open" -> str(R.string.diag_event_boot_open)
        "boot_skipped" -> str(R.string.diag_event_boot_skipped)
        "boot_error" -> str(R.string.diag_event_boot_error)
        "boot_adb_open" -> str(R.string.adb_boot_opened)
        "boot_adb_error" -> str(R.string.adb_boot_error)
        "boot_adb_retry" -> str(R.string.adb_boot_retry)
        "boot_adb_applied" -> str(R.string.adb_boot_applied)
        "boot_adb_partial" -> str(R.string.adb_boot_partial)
        "boot_adb_ok" -> str(R.string.adb_boot_ok)
        "role_picker" -> str(R.string.diag_event_role_picker)
        "home_assigned" -> str(R.string.diag_event_home_assigned)
        "home_other" -> str(R.string.diag_event_home_other)
        "home_return_request" -> str(R.string.return_requested)
        "home_return_error" -> str(R.string.return_failed)
        "shortcut_received" -> str(R.string.shortcut_received)
        "shortcut_request" -> str(R.string.shortcut_request)
        "fast_request" -> str(R.string.fast_request)
        "fast_unavailable" -> str(R.string.fast_unavailable)
        "quiet_applied" -> str(R.string.quiet_applied)
        "quiet_restored" -> str(R.string.quiet_restored)
        "quiet_unconfirmed" -> str(R.string.quiet_unconfirmed)
        "adb_home_applied" -> str(R.string.diag_event_adb_home_applied)
        "adb_home_restored" -> str(R.string.diag_event_adb_home_restored)
        "adb_home_failed" -> str(R.string.diag_event_adb_home_failed)
        "adb_error" -> str(R.string.diag_event_adb_error)
        "care_scan" -> str(R.string.diag_event_care_scan)
        "care_auto" -> str(R.string.diag_event_care_auto)
        "care_manual" -> str(R.string.diag_event_care_manual)
        "care_paused" -> str(R.string.diag_event_care_paused)
        "care_low_skip" -> str(R.string.diag_event_care_low_skip)
        else -> str(R.string.diag_unknown)
    }

    private fun refresh() {
        val active = TvDiagnostics.enabled(this)
        toggleButton.setText(if (active) R.string.diag_disable else R.string.diag_enable)
        state.setText(if (active) R.string.diag_on else R.string.diag_off)
        message.setText(R.string.diag_note)
        body.removeAllViews()
        val out = StringBuilder()
        fun section(id: Int, lines: String) {
            val name = str(id)
            body.addView(label(name, 16, colors.accent, true).apply {
                setPadding(0, px(13), 0, px(4))
            })
            body.addView(label(lines, 14).apply { setLineSpacing(px(4).toFloat(), 1f) })
            out.append(name).append('\n').append(lines).append("\n\n")
        }
        fun read(block: () -> String) = runCatching(block).getOrElse { str(R.string.diag_unknown) }
        fun space(free: Long, total: Long): String {
            check(total > 0L && free in 0..total)
            return getString(R.string.diag_of, Formatter.formatShortFileSize(this, free),
                Formatter.formatShortFileSize(this, total))
        }
        fun row(id: Int, value: () -> String) = str(id) + "   ·   " + read(value)
        val version = read { field(packageManager.getPackageInfo(packageName, 0).versionName) }
        val minutes = SystemClock.elapsedRealtime() / 60_000
        section(R.string.diag_system, listOf(
            "CatTV $version    ·    " + stamp(System.currentTimeMillis()) + " UTC",
            row(R.string.diag_device) { field(Build.MANUFACTURER) + " " + field(Build.MODEL) },
            "Android " + field(Build.VERSION.RELEASE) + "   ·   API " + Build.VERSION.SDK_INT +
                "   ·   " + str(R.string.diag_build) + " " + field(Build.ID),
            row(R.string.diag_uptime) { getString(R.string.diag_duration, minutes / 60, minutes % 60) },
            row(R.string.diag_ram) {
                val mem = ActivityManager.MemoryInfo()
                requireNotNull(getSystemService(ActivityManager::class.java)).getMemoryInfo(mem)
                space(mem.availMem, mem.totalMem)
            },
            row(R.string.diag_disk) {
                val disk = StatFs(filesDir.absolutePath)
                space(disk.availableBytes, disk.totalBytes)
            }
        ).joinToString("\n"))

        val home = mutableListOf(row(R.string.diag_resolved) { defaultHome() })
        home += row(R.string.system_boot_home) { resolvedHome(0).component ?: "—" }
        if (FastHome.supported) home += row(R.string.fast_home) { flag(FastHome.active(this, HomeReturn.target(this))) }
        if (Build.VERSION.SDK_INT >= 29) {
            home += row(R.string.diag_role) {
                val manager = requireNotNull(getSystemService(RoleManager::class.java))
                check(manager.isRoleAvailable(RoleManager.ROLE_HOME))
                flag(manager.isRoleHeld(RoleManager.ROLE_HOME))
            }
        }
        home += row(R.string.diag_fallback) { flag(BootHome.enabled(this)) }
        home += row(R.string.return_title) { flag(HomeReturn.active(this, HomeReturn.target(this))) }
        if (HomeShortcut.supported) {
            home += row(R.string.shortcut_title) { flag(HomeShortcut.ready(this, HomeReturn.target(this))) }
        }
        home += row(R.string.direct_home) { flag(systemScreen(Intent(android.provider.Settings.ACTION_HOME_SETTINGS)) != null) }
        home += row(R.string.direct_access) { flag(systemScreen(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) != null) }
        if (BootHome.enabled(this) && BootHome.permissionNeeded(this)) {
            home += str(R.string.boot_needs)
        }
        section(R.string.diag_home, home.joinToString("\n"))

        val store = SetupStore(this)
        val care = mutableListOf(
            row(R.string.diag_vpn) { flag(PrivacyShield.state.active) },
            row(R.string.diag_auto) { flag(store.auto) },
            row(R.string.scan_low) { flag(store.lowOnly) }
        )
        val last = runCatching { store.prefs.getLong("last", 0) }.getOrDefault(0)
        if (last > 0L) {
            care += row(R.string.diag_last) { stamp(last) + " UTC" }
            care += read {
                fun count(key: String) = store.prefs.getInt(key, 0).coerceIn(0, 100000)
                getString(R.string.diag_counts, count("released"), count("running"), count("skipped"))
            }
        }
        section(R.string.diag_care, care.joinToString("\n"))

        val events = TvDiagnostics.entries(this).asReversed()
        val lines = events.joinToString("\n") { stamp(it.millis) + "    " + eventLabel(it.code) }
        section(R.string.diag_events, lines.ifEmpty { str(R.string.diag_empty) })
        out.append(state.text).append('\n')
        for (entry in events) out.append(stamp(entry.millis)).append(' ').append(entry.code).append('\n')
        report = out.toString()
        viewport.scrollTo(0, 0)
    }

    private fun name() = "CatTV-" + System.currentTimeMillis() + ".txt"

    private fun chooseFile() {
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                putExtra(Intent.EXTRA_TITLE, name())
                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            }, CREATE_REPORT)
        } catch (_: android.content.ActivityNotFoundException) {
            save(null)
        } catch (_: SecurityException) {
            message.setText(R.string.diag_failed)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != CREATE_REPORT) return
        val uri = data?.data
        when {
            resultCode != RESULT_OK -> message.setText(R.string.diag_cancelled)
            uri == null || uri.scheme != "content" -> message.setText(R.string.diag_failed)
            else -> save(uri)
        }
    }

    private fun save(destination: Uri?) {
        val snapshot = report
        saving = true
        message.setText(R.string.diag_saving)
        writer.execute {
            val result = runCatching {
                if (destination == null) saveOnTv(snapshot) else {
                    write(destination, snapshot)
                    str(R.string.diag_saved)
                }
            }.getOrElse { str(R.string.diag_failed) }
            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    saving = false
                    message.text = result
                }
            }
        }
    }

    private fun write(uri: Uri, text: String) {
        requireNotNull(contentResolver.openOutputStream(uri, "wt")).use {
            it.write(text.toByteArray(Charsets.UTF_8))
        }
    }

    private fun saveOnTv(text: String): String {
        val fileName = name()
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CatTV/")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = requireNotNull(contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
            try {
                write(uri, text)
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                check(contentResolver.update(uri, values, null, null) == 1)
            } catch (e: Exception) {
                // Only discard the unpublished row we just created.
                contentResolver.delete(uri, null, null)
                throw e
            }
            return getString(R.string.diag_downloads, fileName)
        }
        val directory = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: filesDir
        val file = File(directory, fileName)
        check(file.createNewFile())
        try {
            file.writeText(text, Charsets.UTF_8)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        return getString(R.string.diag_private_file, file.absolutePath)
    }

    private companion object {
        const val CREATE_REPORT = 47
    }
}
