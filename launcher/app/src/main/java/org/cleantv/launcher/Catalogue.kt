package org.cleantv.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.net.Uri
import android.util.AtomicFile
import android.util.LruCache
import java.io.File
import java.text.Collator

internal data class Entry(
    val title: String,
    val intent: Intent?,
    val app: ResolveInfo? = null,
    val symbol: Int = R.drawable.tv,
    val connectionLabel: Int? = null
) {
    val id: String? get() = app?.activityInfo?.packageName
}

internal fun Context.applications(): Map<String, Entry> {
    val apps = linkedMapOf<String, Entry>()
    for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
        val query = Intent(Intent.ACTION_MAIN).addCategory(category)
        @Suppress("DEPRECATION")
        val results = packageManager.queryIntentActivities(query, 0)
        for (result in results) {
            val info = result.activityInfo
            val id = info.packageName
            if (id == packageName || id in apps || !info.exported || !info.enabled) continue
            val intent = Intent(query).setClassName(id, info.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            val label = runCatching { result.loadLabel(packageManager).toString() }.getOrDefault(id)
            apps[id] = Entry(label, intent, result, R.drawable.grid)
        }
    }
    val collator = Collator.getInstance()
    return apps.entries.sortedWith { a,b -> collator.compare(a.value.title, b.value.title) }
        .associate { it.key to it.value }
}

internal fun Context.inputs(): List<Entry> {
    val sources = mutableListOf<Entry>()
    val tv = getSystemService(TvInputManager::class.java) ?: return emptyList()
    var tuner = false
    val available = runCatching { tv.tvInputList }.getOrNull().orEmpty()
    for (input in available) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 24 && input.isHidden(this)) continue
            if (!input.isPassthroughInput) {
                tuner = true
                continue
            }
            val custom = if (android.os.Build.VERSION.SDK_INT >= 24) runCatching {
                input.loadCustomLabel(this)?.toString()
            }.getOrNull() else null
            val label = inputLabel(custom, runCatching { input.loadLabel(this)?.toString() }.getOrNull(), input.id)
            val state = when (runCatching { tv.getInputState(input.id) }.getOrNull()) {
                TvInputManager.INPUT_STATE_CONNECTED -> R.string.ctl_connected
                TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> R.string.ctl_standby
                TvInputManager.INPUT_STATE_DISCONNECTED -> R.string.ctl_disconnected
                else -> null
            }
            val uri = TvContract.buildChannelUriForPassthroughInput(input.id)
            val intent = Intent(Intent.ACTION_VIEW, uri)
            if (canViewSource(intent)) {
                val icon = if (input.type == android.media.tv.TvInputInfo.TYPE_HDMI)
                    R.drawable.ctl_hdmi else R.drawable.input
                sources.add(Entry(label, intent, symbol = icon, connectionLabel = state))
            }
        } catch (_: RuntimeException) {
            // OEMs can restrict access to individual TIF services.
        }
    }
    val watch = Intent(Intent.ACTION_VIEW, TvContract.Channels.CONTENT_URI)
    if (tuner && canViewSource(watch)) {
        sources.add(0, Entry(getString(R.string.live), watch))
    }
    return sources
}

@Suppress("DEPRECATION")
private fun Context.canViewSource(intent: Intent): Boolean = runCatching {
    packageManager.queryIntentActivities(intent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY).any {
        canOpenPublicActivity(it.activityInfo, requireSystem = false)
    }
}.getOrDefault(false)

internal data class Artwork(val image: Bitmap, val wide: Boolean)

internal class ArtCache(private val context: Context) {
    private val cache = object : LruCache<String, Artwork>(3 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Artwork) = value.image.allocationByteCount
    }

    operator fun get(id: String): Artwork? = cache.get(id)
    fun clear() = cache.evictAll()

    /** Called on a single worker. Avoid retaining unbounded OEM drawables. */
    fun load(info: ResolveInfo): Artwork? {
        val id = info.activityInfo.packageName
        cache.get(id)?.let { return it }
        return try {
            val pm = context.packageManager
            val banner = runCatching { info.activityInfo.loadBanner(pm) }.getOrNull()
            val art = banner ?: info.loadIcon(pm) ?: return null
            val dimension = if (banner != null) 180 else 112
            val image = Bitmap.createBitmap(if (banner != null) 320 else dimension, dimension, Bitmap.Config.ARGB_8888)
            art.setBounds(0, 0, image.width, image.height)
            art.draw(Canvas(image))
            Artwork(image, banner != null).also { cache.put(id, it) }
        } catch (_: RuntimeException) {
            null
        }
    }
}

internal class Wallpaper(private val context: Context) {
    private val source = AtomicFile(File(context.filesDir, "wall.jpg"))

    fun load(): Bitmap? = if (!source.baseFile.exists()) null else {
        source.openRead().use { BitmapFactory.decodeStream(it) }
    }
    fun clear() = source.delete()

    /** Store a bounded local copy. No persistent document grant is required. */
    fun import(uri: Uri): Bitmap {
        require(uri.scheme == "content")
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
        options.inSampleSize = sampleSize(options.outWidth, options.outHeight)
        options.inJustDecodeBounds = false
        val picture = context.contentResolver.openInputStream(uri).use {
            requireNotNull(BitmapFactory.decodeStream(it, null, options))
        }
        val stream = source.startWrite()
        try {
            check(picture.compress(Bitmap.CompressFormat.JPEG, 90, stream))
            source.finishWrite(stream)
        } catch (e: Exception) {
            source.failWrite(stream)
            throw e
        }
        return picture
    }
}
