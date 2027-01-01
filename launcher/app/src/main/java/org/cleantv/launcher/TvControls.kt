@file:Suppress("DEPRECATION")

package org.cleantv.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import android.widget.Toast

internal enum class ControlPage { MAIN, INPUTS, AUDIO, SETTINGS, EXTRAS }

internal data class ControlView(
    val title: String, val hint: String, val rows: List<SheetRow>,
    val selected: Int = 0, val back: (() -> Unit)? = null
)

internal fun Context.canOpenPublicActivity(info: ActivityInfo?, requireSystem: Boolean): Boolean {
    if (info == null) return false
    val app = info.applicationInfo ?: return false
    val systemFlags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
    return canOpenControl(
        enabled = info.enabled && app.enabled,
        exported = info.exported,
        allowed = info.permission.isNullOrEmpty() || checkSelfPermission(info.permission) == PackageManager.PERMISSION_GRANTED,
        system = (app.flags and systemFlags) != 0, requireSystem = requireSystem
    )
}

/** Snapshot for one visit only. No polling, persistent device identifiers or background playback. */
internal class TvControls(
    private val host: MainActivity,
    private val display: (ControlView) -> Unit,
    private val open: (Intent) -> Unit,
    private val refresh: (ControlPage) -> Unit,
    private val personalise: () -> Unit,
    private val launchTool: (Intent, Int) -> Unit
) {
    private val screens = linkedMapOf<Int, Intent>()
    private var sources = emptyList<Entry>()
    private var outputs = emptyList<Output>()

    private fun text(id: Int) = host.getString(id)

    // Use only enabled system handlers. Bind explicitly so a third-party handler cannot mimic Settings.
    private fun resolve(label: Int, vararg actions: String) {
        for (action in actions) {
            val request = Intent(action)
            val info = runCatching {
                host.packageManager.queryIntentActivities(request, PackageManager.MATCH_DEFAULT_ONLY)
                    .map { it.activityInfo }.firstOrNull { host.canOpenPublicActivity(it, requireSystem = true)
                        && HomeShortcutPolicy.screen(it.name, it.targetActivity) }
            }.getOrNull() ?: continue
            screens[label] = request.setClassName(info.packageName, info.name)
            return
        }
    }

    /** Called on the launcher's existing serial worker, never on a frame callback. */
    fun read() {
        sources = runCatching { host.inputs() }.getOrDefault(emptyList())
        val audio = runCatching { host.getSystemService(AudioManager::class.java)
            ?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
        outputs = audio.orEmpty().mapNotNull { device ->
            runCatching { if (device.isSink) describe(device) else null }.getOrNull()
        }
        resolve(R.string.ctl_all_settings, Settings.ACTION_SETTINGS)
        resolve(R.string.ctl_sound_settings, Settings.ACTION_SOUND_SETTINGS)
        if (Build.VERSION.SDK_INT >= 29) resolve(R.string.ctl_volume, Settings.Panel.ACTION_VOLUME)
        resolve(R.string.ctl_picture, Settings.ACTION_DISPLAY_SETTINGS)
        resolve(R.string.ctl_wireless, Settings.ACTION_WIRELESS_SETTINGS)
        resolve(R.string.wifi, Settings.ACTION_WIFI_SETTINGS)
        resolve(R.string.ctl_bt, Settings.ACTION_BLUETOOTH_SETTINGS)
        resolve(R.string.ctl_cast, Settings.ACTION_CAST_SETTINGS)
        resolve(R.string.applications, Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS, Settings.ACTION_APPLICATION_SETTINGS)
        resolve(R.string.ctl_time, Settings.ACTION_DATE_SETTINGS)
        resolve(R.string.extra_saver, Settings.ACTION_DREAM_SETTINGS)
        resolve(R.string.extra_captions, Settings.ACTION_CAPTIONING_SETTINGS)
        resolve(R.string.extra_access, Settings.ACTION_ACCESSIBILITY_SETTINGS)
        resolve(R.string.extra_keyboard, Settings.ACTION_INPUT_METHOD_SETTINGS)
        resolve(R.string.extra_storage, Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
        resolve(R.string.extra_info, Settings.ACTION_DEVICE_INFO_SETTINGS)
        resolve(R.string.as_dev, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        // The exported AOSP TvSettings activity has no implicit intent filter.
        val inputs = ComponentName("com.android.tv.settings", "com.android.tv.settings.system.InputsActivity")
        val activity = runCatching { host.packageManager.getActivityInfo(inputs, 0) }.getOrNull()
        if (host.canOpenPublicActivity(activity, requireSystem = true)) {
            screens[R.string.ctl_inputs_setup] = Intent().setComponent(inputs)
        }
    }

    fun show(page: ControlPage = ControlPage.MAIN, selected: Int = 0) {
        when (page) {
            ControlPage.INPUTS -> inputs()
            ControlPage.AUDIO -> audio(selected)
            ControlPage.SETTINGS -> settings()
            ControlPage.EXTRAS -> extras(selected)
            ControlPage.MAIN -> main(selected)
        }
    }

    private fun MutableList<SheetRow>.setting(label: Int, icon: Int, hint: Int? = null) {
        val intent = screens[label] ?: return
        add(SheetRow(text(label), icon = icon, summary = hint?.let { text(it) }) { open(intent) })
    }

    private fun reload(page: ControlPage) = SheetRow(text(R.string.ctl_refresh), icon = R.drawable.ctl_refresh) {
        refresh(page)
    }

    private fun main(position: Int) {
        val rows = mutableListOf<SheetRow>()
        fun route(label: Int, icon: Int, help: Int, size: Int?, action: () -> Unit) {
            val count = size?.takeIf { it > 0 }?.let { host.getString(R.string.ctl_available, it) }
            rows += SheetRow(text(label), count, icon, summary = text(help), open = action)
        }
        route(R.string.ctl_sources, R.drawable.ctl_hdmi, R.string.ctl_input_summary, sources.size) { inputs() }
        route(R.string.ctl_sound, R.drawable.ctl_speaker, R.string.ctl_audio_summary, outputs.size) { audio() }
        if (settingsAvailable) {
            route(R.string.ctl_settings, R.drawable.settings, R.string.ctl_system_help, null) { settings() }
        }
        rows += SheetRow(text(R.string.ctl_privacy),
            if (PrivacyShield.state.active) text(R.string.ctl_active) else null, R.drawable.ctl_shield) {
            open(Intent(host, PrivacyActivity::class.java))
        }
        rows += SheetRow(text(R.string.extra_title), icon = R.drawable.home_magic,
            summary = text(R.string.extra_hint)) { extras() }
        rows += SheetRow(text(R.string.tune), icon = R.drawable.tune,
            summary = text(R.string.ctl_profile_hint)) { personalise() }
        rows.setting(R.string.ctl_all_settings, R.drawable.home_place)
        display(ControlView(text(R.string.ctl_title), text(R.string.ctl_intro), rows, position))
    }

    private fun inputs() {
        val rows = mutableListOf<SheetRow>()
        for (entry in sources) {
            val intent = entry.intent ?: continue
            rows += SheetRow(entry.title, entry.connectionLabel?.let { text(it) }, entry.symbol) { open(intent) }
        }
        rows.setting(R.string.ctl_inputs_setup, R.drawable.ctl_hdmi, R.string.ctl_hdmi_hint)
        if (R.string.ctl_inputs_setup !in screens) {
            rows.setting(R.string.ctl_all_settings, R.drawable.settings, R.string.ctl_hdmi_hint)
        }
        rows += reload(ControlPage.INPUTS)
        val help = if (sources.isEmpty()) R.string.ctl_no_sources else R.string.ctl_sources_help
        display(ControlView(text(R.string.ctl_sources), text(help), rows) { main(0) })
    }

    private val settingsAvailable get() = listOf(
        R.string.ctl_all_settings, R.string.ctl_picture, R.string.ctl_sound_settings,
        R.string.ctl_inputs_setup, R.string.ctl_wireless, R.string.wifi, R.string.ctl_bt,
        R.string.ctl_cast, R.string.applications, R.string.ctl_time, R.string.ctl_volume
    ).any { it in screens }

    private fun extras(position: Int = 0) {
        val rows = mutableListOf<SheetRow>()
        fun tool(id: Int, icon: Int, activity: Class<*>, hint: Int? = null) {
            val index = rows.size
            rows += SheetRow(text(id), icon = icon, summary = hint?.let { text(it) }) {
                launchTool(Intent(host, activity), index)
            }
        }
        tool(R.string.remote_test, R.drawable.input, RemoteTestActivity::class.java)
        tool(R.string.panel_title, R.drawable.home_look, PanelTestActivity::class.java, R.string.panel_hint)
        tool(R.string.video_info, R.drawable.tv, VideoInfoActivity::class.java)
        tool(R.string.diag_title, R.drawable.ctl_refresh, DiagnosticsActivity::class.java)
        rows.setting(R.string.extra_saver, R.drawable.home_clock)
        rows.setting(R.string.extra_captions, R.drawable.tv)
        rows.setting(R.string.extra_access, R.drawable.tune)
        rows.setting(R.string.extra_keyboard, R.drawable.input)
        rows.setting(R.string.extra_storage, R.drawable.grid)
        rows.setting(R.string.extra_info, R.drawable.settings)
        rows.setting(R.string.as_dev, R.drawable.settings)
        display(ControlView(text(R.string.extra_title), text(R.string.extra_intro), rows, position) {
            main(if (settingsAvailable) 4 else 3)
        })
    }

    private fun settings() {
        val rows = mutableListOf<SheetRow>()
        rows.setting(R.string.ctl_all_settings, R.drawable.settings)
        rows.setting(R.string.ctl_picture, R.drawable.tv)
        rows.setting(R.string.ctl_sound_settings, R.drawable.ctl_speaker)
        rows.setting(R.string.ctl_inputs_setup, R.drawable.ctl_hdmi, R.string.ctl_hdmi_hint)
        rows.setting(R.string.ctl_wireless, R.drawable.ethernet)
        rows.setting(R.string.wifi, R.drawable.wifi)
        rows.setting(R.string.ctl_bt, R.drawable.ctl_bluetooth)
        rows.setting(R.string.ctl_cast, R.drawable.ctl_route)
        rows.setting(R.string.applications, R.drawable.grid)
        rows.setting(R.string.ctl_time, R.drawable.home_clock)
        rows.setting(R.string.ctl_volume, R.drawable.ctl_speaker)
        display(ControlView(text(R.string.ctl_settings), text(R.string.ctl_settings_help), rows) { main(2) })
    }

    private fun changeOutput() {
        if (Build.VERSION.SDK_INT >= 34 && runCatching {
                MediaRouter2.getInstance(host).showSystemOutputSwitcher()
            }.getOrDefault(false)) return
        Toast.makeText(host, R.string.ctl_route_failure, Toast.LENGTH_SHORT).show()
        val fallback = screens[R.string.ctl_sound_settings] ?: screens[R.string.ctl_all_settings]
        if (fallback != null) open(fallback) else audio()
    }

    private fun soundActions(): MutableList<SheetRow> {
        val rows = mutableListOf<SheetRow>()
        if (Build.VERSION.SDK_INT >= 34) {
            rows += SheetRow(text(R.string.ctl_route), icon = R.drawable.ctl_route) { changeOutput() }
        }
        rows.setting(R.string.ctl_sound_settings, R.drawable.ctl_speaker)
        if (R.string.ctl_sound_settings !in screens) rows.setting(R.string.ctl_all_settings, R.drawable.settings)
        rows.setting(R.string.ctl_bt, R.drawable.ctl_bluetooth)
        rows.setting(R.string.ctl_volume, R.drawable.tune)
        return rows
    }

    private fun audio(position: Int = 0) {
        val rows = soundActions()
        outputs.forEach { output ->
            val selected = rows.size
            rows += SheetRow(output.label, icon = output.icon,
                summary = output.product ?: output.specs.ifBlank { text(R.string.ctl_read_more) }) {
                val actions = soundActions()
                actions += reload(ControlPage.AUDIO)
                val details = listOfNotNull(output.product, output.specs.takeIf { it.isNotBlank() })
                    .joinToString("\n").ifBlank { text(R.string.ctl_audio_detail) }
                display(ControlView(output.label, details, actions) { audio(selected) })
            }
        }
        rows += reload(ControlPage.AUDIO)
        val help = if (outputs.isEmpty()) R.string.ctl_audio_none else R.string.ctl_audio_help
        display(ControlView(text(R.string.ctl_sound), text(help), rows, position) { main(1) })
    }

    private data class Output(val label: String, val icon: Int, val product: String?, val specs: String)

    private fun describe(device: AudioDeviceInfo): Output {
        val (label, icon) = when (device.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE ->
                text(R.string.ctl_speaker) to R.drawable.ctl_speaker
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> text(R.string.ctl_earpiece) to R.drawable.ctl_phones
            AudioDeviceInfo.TYPE_HDMI -> "HDMI" to R.drawable.ctl_hdmi
            AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI ARC" to R.drawable.ctl_hdmi
            AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI eARC" to R.drawable.ctl_hdmi
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST -> text(R.string.ctl_wireless_audio) to R.drawable.ctl_bluetooth
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_USB_DEVICE ->
                text(R.string.ctl_usb) to R.drawable.input
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> text(R.string.ctl_headset) to R.drawable.ctl_phones
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> text(R.string.ctl_phones) to R.drawable.ctl_phones
            AudioDeviceInfo.TYPE_LINE_DIGITAL -> text(R.string.ctl_digital) to R.drawable.ctl_speaker
            AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_AUX_LINE ->
                text(R.string.ctl_analog) to R.drawable.ctl_speaker
            AudioDeviceInfo.TYPE_HEARING_AID -> text(R.string.ctl_hearing) to R.drawable.ctl_phones
            AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_DOCK_ANALOG -> text(R.string.ctl_dock) to R.drawable.input
            AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> text(R.string.ctl_remote) to R.drawable.ctl_route
            else -> text(R.string.ctl_audio_device) to R.drawable.ctl_speaker
        }
        val channels = audioCapabilities(device.channelCounts)?.let { host.getString(R.string.ctl_channels, it) }
        val rates = audioCapabilities(device.sampleRates)?.let { host.getString(R.string.ctl_rates, it) }
        val specs = listOfNotNull(channels, rates).joinToString("   •   ")
        return Output(label, icon, audioName(device.productName?.toString(), label), specs)
    }
}
