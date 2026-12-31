@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package org.cleantv.installer

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.text.format.Formatter
import android.text.method.DigitsKeyListener
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.util.concurrent.Executors
import kotlin.math.roundToInt

private data class Host(val ip: String, val port: Int) {
    override fun toString() = "$ip:$port"
}

private enum class Action { DOWNLOAD, PAIR, CHECK, INSTALL }

/** Retained only across configuration changes. Never hold an Activity or persist the address. */
private class Session(private val app: Context) {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val client by lazy { InstallClient(app) }
    var render: (() -> Unit)? = null
    var showProgress: ((Int) -> Unit)? = null
    var draftIp = ""
    var draftPort = "5555"
    var draftPairPort = ""
    var expanded = false
    var scroll = 0
    var busy: Action? = null
        private set
    var completed: Action? = null
        private set
    var progress = -1
        private set
    var error: String? = null
        private set
    var apk: ReleaseApk? = null
        private set
    var tv: Target? = null
        private set
    var checked: Host? = null
        private set

    fun forgetTv() {
        checked = null
        tv = null
        completed = null
        error = null
    }

    fun canInstall(host: Host?): Boolean {
        val target = tv ?: return false
        val latest = apk ?: return false
        return busy == null && target.api >= 23 && host != null && checked == host &&
            (target.versionCode?.let { it < latest.versionCode } ?: true)
    }

    private fun update(value: Int) {
        main.post {
            val current = value.coerceIn(0, 100)
            if (progress != current) {
                progress = current
                showProgress?.invoke(current)
            }
        }
    }

    fun start(action: Action, host: Host? = null, code: ByteArray? = null) {
        if (busy != null || (action == Action.INSTALL && !canInstall(host))) {
            code?.fill(0)
            return
        }
        val release = apk
        if (action == Action.DOWNLOAD) apk = null else forgetTv()
        busy = action
        completed = null
        progress = -1
        error = null
        render?.invoke()
        worker.execute {
            var next: ReleaseApk? = null
            var target: Target? = null
            var problem: String? = null
            try {
                when (action) {
                    Action.DOWNLOAD -> next = client.download(::update)
                    Action.PAIR -> client.pair(host!!.ip, host.port, code!!)
                    Action.CHECK -> target = client.inspect(host!!.ip, host.port)
                    Action.INSTALL -> target = client.install(host!!.ip, host.port, release!!, ::update)
                }
            } catch (e: InstallerFailure) {
                problem = e.message?.takeIf { it.isNotBlank() } ?: app.getString(R.string.failed)
            } catch (_: Exception) {
                problem = app.getString(R.string.failed)
            } catch (_: LinkageError) {
                problem = app.getString(R.string.failed)
            } finally {
                code?.fill(0)
            }
            main.post {
                busy = null
                error = problem
                if (problem == null) {
                    completed = action
                    if (action == Action.DOWNLOAD) apk = next
                    if (action == Action.PAIR) expanded = false
                    if (target != null) {
                        tv = target
                        checked = host
                    }
                }
                render?.invoke()
            }
        }
    }

    fun close() {
        worker.execute { client.clearDownload() }
        worker.shutdown()
    }
}

class MainActivity : Activity() {
    private val cream = Color.rgb(249, 241, 228)
    private val paper = Color.rgb(255, 252, 245)
    private val cocoa = Color.rgb(57, 35, 29)
    private val subtle = Color.rgb(112, 88, 73)
    private val line = Color.rgb(220, 202, 180)
    private val honey = Color.rgb(255, 193, 128)
    private val burnt = Color.rgb(143, 69, 32)
    private val errorColor = Color.rgb(162, 46, 26)
    private val green = Color.rgb(49, 99, 71)
    private val soft = Color.rgb(244, 227, 205)
    private lateinit var session: Session
    private lateinit var scroll: ScrollView
    private lateinit var ip: EditText
    private lateinit var port: EditText
    private lateinit var pairPort: EditText
    private lateinit var pin: EditText
    private lateinit var pairing: LinearLayout
    private lateinit var release: TextView
    private lateinit var source: TextView
    private lateinit var detected: TextView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var download: Button
    private lateinit var inspect: Button
    private lateinit var toggle: Button
    private lateinit var pair: Button
    private lateinit var install: Button
    private var dialog: AlertDialog? = null

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun paint(fill: Int, radius: Int, stroke: Int = 0) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun LinearLayout.add(child: View, top: Int = 0) {
        addView(child, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
    }
    private fun LinearLayout.share(child: View, amount: Float = 1f, gap: Int = 0) {
        addView(child, LinearLayout.LayoutParams(0, -2, amount).apply { marginStart = dp(gap) })
    }
    private fun label(id: Int, size: Float, color: Int = cocoa, bold: Boolean = false) =
        TextView(this).apply {
            if (id != 0) setText(id)
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
            setLineSpacing(dp(2).toFloat(), 1f)
        }

    private fun button(id: Int, fill: Int, ink: Int, click: () -> Unit) =
        Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            setText(id)
            isAllCaps = false
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textSize = 15f
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(48)
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(0x2836221A), paint(fill, 15), paint(Color.WHITE, 15))
            setTextColor(ink)
            setOnClickListener { hideKeyboard(); click() }
        }

    private fun field(parent: LinearLayout, title: Int, initial: String, length: Int,
                      weight: Float, address: Boolean = false, secret: Boolean = false): EditText {
        val block = column()
        val editor = EditText(this).apply {
            id = View.generateViewId()
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setSingleLine()
            setTextColor(cocoa)
            setHintTextColor(subtle)
            textSize = 16f
            filters = arrayOf(InputFilter.LengthFilter(length))
            if (address) {
                keyListener = DigitsKeyListener.getInstance("0123456789.")
                setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
                setHint(R.string.ip_example)
            } else {
                inputType = InputType.TYPE_CLASS_NUMBER or
                    (if (secret) InputType.TYPE_NUMBER_VARIATION_PASSWORD else 0)
            }
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
                (if (secret) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT)
            setText(initial)
            setPadding(dp(11), dp(12), dp(8), dp(12))
            minHeight = dp(49)
            background = paint(paper, 13, line)
            setOnFocusChangeListener { _, focused ->
                background = paint(paper, 13, if (focused) burnt else line)
            }
        }
        block.add(label(title, 13f, subtle, true).apply { labelFor = editor.id })
        block.add(editor, 6)
        parent.share(block, weight, if (parent.childCount == 0) 0 else 10)
        return editor
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = lastNonConfigurationInstance as? Session ?: Session(applicationContext)
        window.statusBarColor = cream
        window.navigationBarColor = paper
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        val frame = column().apply {
            setBackgroundColor(cream)
            isFocusableInTouchMode = true
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false)
                setOnApplyWindowInsetsListener { view, insets ->
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                    insets
                }
            }
        }
        val body = column().apply { setPadding(dp(17), dp(17), dp(17), dp(18)) }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(body, -1, -2)
        }
        frame.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(this@MainActivity).apply { setImageResource(R.drawable.logo) }, dp(43), dp(43))
            share(label(R.string.app_name, 21f, cocoa, true), gap = 11)
            addView(button(R.string.help, soft, burnt) { help() })
        }
        body.add(header)
        val card = column().apply {
            setPadding(dp(19), dp(18), dp(19), dp(17))
            background = paint(cocoa, 23)
        }
        release = label(R.string.latest, 22f, paper, true)
        source = label(R.string.release_hint, 14f, cream)
        download = button(R.string.download, honey, cocoa) { session.start(Action.DOWNLOAD) }
        card.add(release)
        card.add(source, 5)
        card.add(download, 14)
        body.add(card, 15)
        val target = column().apply {
            background = paint(paper, 23)
            setPadding(dp(17), dp(17), dp(17), dp(17))
        }
        target.add(label(R.string.target, 20f, cocoa, true))
        target.add(label(R.string.target_hint, 14f, subtle), 6)
        val address = LinearLayout(this)
        ip = field(address, R.string.ip, session.draftIp, 15, 2f, address = true)
        port = field(address, R.string.port, session.draftPort, 5, 1f)
        target.add(address, 15)
        toggle = button(R.string.open_pair, Color.TRANSPARENT, burnt) {
            session.expanded = !session.expanded
            pin.text.clear()
            render()
            if (session.expanded) pairing.post {
                scroll.smoothScrollTo(0, target.top + toggle.top - dp(20))
            }
        }
        target.add(toggle, 3)
        pairing = column()
        pairing.add(label(R.string.pair_hint, 14f, subtle))
        val codes = LinearLayout(this)
        pairPort = field(codes, R.string.pair_port, session.draftPairPort, 5, 1f)
        pin = field(codes, R.string.pair_pin, "", 6, 1f, secret = true)
        pairing.add(codes, 12)
        pair = button(R.string.pair, burnt, paper) { pairDevice() }
        pairing.add(pair, 12)
        pairing.setPadding(0, 0, 0, dp(11))
        target.add(pairing)
        inspect = button(R.string.inspect, soft, burnt) {
            endpoint(port)?.let { session.start(Action.CHECK, it) }
        }
        target.add(inspect, 3)
        detected = label(0, 14f, green, true)
        target.add(detected, 10)
        body.add(target, 13)
        buildFooter(frame)
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                session.forgetTv()
                render()
            }
        }
        ip.addTextChangedListener(watcher)
        port.addTextChangedListener(watcher)
        setContentView(frame)
        frame.requestFocus()
        scroll.post { scroll.scrollTo(0, session.scroll) }
    }

    private fun buildFooter(frame: LinearLayout) {
        val footer = column().apply {
            setBackgroundColor(paper)
            setPadding(dp(18), dp(10), dp(18), dp(13))
        }
        status = label(0, 14f, subtle, true).apply {
            gravity = Gravity.CENTER
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = ColorStateList.valueOf(burnt)
            indeterminateTintList = ColorStateList.valueOf(burnt)
            max = 100
        }
        install = button(R.string.install, burnt, paper) { confirm() }
        footer.add(status)
        footer.add(progress, 5)
        footer.add(install, 9)
        frame.add(footer)
    }

    override fun onRetainNonConfigurationInstance(): Any {
        session.draftIp = ip.text.toString()
        session.draftPort = port.text.toString()
        session.draftPairPort = pairPort.text.toString()
        session.scroll = scroll.scrollY
        return session
    }

    override fun onStart() {
        super.onStart()
        session.render = ::render
        session.showProgress = ::showProgress
        render()
    }

    override fun onPause() {
        pin.text.clear()
        super.onPause()
    }

    override fun onStop() {
        session.render = null
        session.showProgress = null
        dialog?.dismiss()
        super.onStop()
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) session.close()
        super.onDestroy()
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(ip.windowToken, 0)
    }

    private fun endpoint(field: EditText, showErrors: Boolean = true): Host? {
        val raw = ip.text.toString()
        if (!isLocalAddress(raw)) {
            if (showErrors) {
                ip.requestFocus()
                ip.error = getString(R.string.bad_ip)
            }
            return null
        }
        val value = field.text.toString().toIntOrNull()
        if (value == null || value !in 1024..65535) {
            if (showErrors) {
                field.requestFocus()
                field.error = getString(R.string.bad_port)
            }
            return null
        }
        return Host(raw, value)
    }

    private fun pairDevice() {
        val host = endpoint(pairPort) ?: return
        val digits = pin.text
        if (digits.length != 6 || digits.any { it !in '0'..'9' }) {
            pin.requestFocus()
            pin.error = getString(R.string.bad_pin)
            return
        }
        val code = ByteArray(6) { digits[it].code.toByte() }
        digits.clear()
        session.start(Action.PAIR, host, code)
    }

    private fun AlertDialog.showThemed(): AlertDialog {
        show()
        for (button in listOf(AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_POSITIVE,
                AlertDialog.BUTTON_NEUTRAL)) getButton(button)?.setTextColor(burnt)
        return this
    }

    private fun help() {
        dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle(R.string.help_title)
            .setMessage(R.string.instructions)
            .setNeutralButton(R.string.licenses) { _, _ ->
                val notices = assets.open("third-party.txt").bufferedReader().use { it.readText() }
                dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setTitle(R.string.licenses)
                    .setMessage(notices)
                    .setPositiveButton(android.R.string.ok, null).create().showThemed()
            }
            .setPositiveButton(android.R.string.ok, null).create().showThemed()
    }

    private fun confirm() {
        val host = endpoint(port) ?: return
        val apk = session.apk ?: return
        val tv = session.tv ?: return
        if (!session.canInstall(host)) return
        val verb = if (tv.versionCode == null) R.string.install else R.string.update
        dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle(getString(R.string.confirm_title, apk.version))
            .setMessage(getString(R.string.confirm_body, tv.model, host.toString(), current(tv)))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(verb) { _, _ ->
                if (host == endpoint(port, false) && tv === session.tv && apk === session.apk)
                    session.start(Action.INSTALL, host)
            }.create().showThemed()
    }

    private fun current(tv: Target): String = when {
        tv.versionCode == null -> getString(R.string.absent)
        !tv.version.isNullOrBlank() -> getString(R.string.version, tv.version)
        else -> getString(R.string.build_number, tv.versionCode)
    }

    private fun showProgress(value: Int) {
        progress.isIndeterminate = value <= 0
        if (value > 0) progress.progress = value
    }

    private fun render() {
        val action = session.busy
        val apk = session.apk
        val tv = session.tv
        val ready = session.canInstall(endpoint(port, false))
        for (item in listOf(ip, port, toggle, pairPort, pin, pair, inspect, download)) {
            item.isEnabled = action == null
        }
        toggle.setText(if (session.expanded) R.string.close_pair else R.string.open_pair)
        pairing.visibility = if (session.expanded) View.VISIBLE else View.GONE
        val secure = WindowManager.LayoutParams.FLAG_SECURE
        if (session.expanded != (window.attributes.flags and secure != 0)) {
            if (session.expanded) window.addFlags(secure) else window.clearFlags(secure)
        }
        release.text = if (apk == null) getString(R.string.latest) else getString(R.string.version, apk.version)
        source.text = if (apk == null) getString(R.string.release_hint)
            else getString(R.string.verified, Formatter.formatFileSize(this, apk.size))
        download.setText(if (apk == null) R.string.download else R.string.refresh)
        detected.visibility = if (tv == null) View.GONE else View.VISIBLE
        detected.text = tv?.let { getString(R.string.found, it.model, it.api, current(it)) }
        install.isEnabled = ready
        install.alpha = if (ready) 1f else .5f
        install.setText(if (tv?.versionCode != null) R.string.update else R.string.install)
        progress.visibility = if (action == null) View.GONE else View.VISIBLE
        showProgress(session.progress)
        status.setTextColor(when {
            session.error != null -> errorColor
            ready || session.completed == Action.INSTALL -> green
            else -> subtle
        })
        status.text = session.error ?: when (action) {
            Action.DOWNLOAD -> getString(R.string.downloading)
            Action.CHECK -> getString(R.string.checking)
            Action.PAIR -> getString(R.string.pairing)
            Action.INSTALL -> getString(R.string.installing)
            null -> when {
                session.completed == Action.PAIR -> getString(R.string.paired)
                session.completed == Action.INSTALL && tv != null -> getString(R.string.success, current(tv))
                ready -> getString(R.string.ready, apk!!.version, tv!!.model)
                tv != null && tv.api < 23 -> getString(R.string.unsupported)
                tv != null && apk != null -> getString(R.string.up_to_date)
                apk != null -> getString(R.string.need_connection)
                else -> getString(R.string.need_apk)
            }
        }
    }
}
