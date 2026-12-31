package org.cleantv.launcher

import android.graphics.*
import android.graphics.drawable.Drawable
import kotlin.math.max
import kotlin.math.roundToInt

internal class Palette(mode: Int, swatch: Int) {
    val light = mode == 1
    val oled = mode == 2
    private val tones = arrayOf(
        listOf("#7AF3D7", "#0A665D", "#064740", "#0B1A2C", "#215467", "#53C3BF"),
        listOf("#A1D4FF", "#164A87", "#0D3265", "#10172F", "#2B4477", "#7EB2DB"),
        listOf("#FFB0A3", "#9B302C", "#792437", "#211628", "#614057", "#E68373")
    )[swatch.coerceIn(0, 2)].map { Color.parseColor(it) }

    val accent = tones[if (light) 1 else 0]
    val onAccent = if (light) Color.WHITE else tones[2]
    val base = when {
        oled -> Color.BLACK
        light -> Color.rgb(237, 244, 249)
        else -> tones[3]
    }
    val text = if (light) Color.rgb(13, 30, 52) else Color.rgb(247, 252, 255)
    val quiet = mix(text, base, .24f)
    val surface = if (light) Color.WHITE else mix(base, tones[4], .35f)
    val picked = mix(surface, accent, .18f)
    val sky = if (light) mix(base, tones[5], .56f) else tones[4]
    val horizon = if (light) Color.WHITE else tones[5]
}

internal fun mix(a: Int, b: Int, fraction: Float): Int {
    fun lerp(x: Int, y: Int) = (x + (y - x) * fraction).roundToInt()
    return Color.rgb(lerp(Color.red(a), Color.red(b)), lerp(Color.green(a), Color.green(b)),
        lerp(Color.blue(a), Color.blue(b)))
}

/** Static vectors in a 960 × 540 design space. No timer or render loop. */
internal class Landscape(private val palette: Palette, private val photo: Bitmap? = null) : Drawable() {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private fun Canvas.fill(shader: Shader) {
        brush.shader = shader
        drawRect(0f, 0f, 960f, 540f, brush)
        brush.shader = null
    }

    private fun Canvas.mountains(colour: Int, vararg points: Int) {
        val path = Path().apply {
            moveTo(0f, 540f)
            for (i in points.indices step 2) lineTo(points[i].toFloat(), points[i + 1].toFloat())
            lineTo(960f, 540f)
            close()
        }
        brush.color = colour
        drawPath(path, brush)
    }

    override fun draw(canvas: Canvas) = with(canvas) {
        save()
        translate(bounds.left.toFloat(), bounds.top.toFloat())
        scale(bounds.width() / 960f, bounds.height() / 540f)
        val p = palette
        drawColor(p.base)
        val clamp = Shader.TileMode.CLAMP
        if (photo != null) {
            val scale = max(960f / photo.width, 540f / photo.height)
            val dx = (960f - scale * photo.width) / 2f
            val dy = (540f - scale * photo.height) / 2f
            drawBitmap(photo, null, RectF(dx, dy, 960f - dx, 540f - dy), brush)
            drawColor((p.base and 0xffffff) or 0x66000000)
        } else if (!p.oled) {
            fill(RadialGradient(745f, 215f, 450f, intArrayOf(p.horizon, p.sky, p.base),
                floatArrayOf(0f, .52f, 1f), clamp))
            if (!p.light) {
                for (i in 0..45) {
                    val x = 440f + (i * 319 % 520)
                    val y = 12f + (i * i * 131 % 144)
                    brush.color = mix(p.sky, p.text, (i % 5 + 2) / 12f)
                    drawCircle(x, y, if (i % 7 == 0) 1f else .55f, brush)
                }
            }
            brush.color = if (p.light) Color.WHITE else Color.rgb(255, 242, 205)
            drawCircle(739f, 148f, 40f, brush)
            mountains(mix(p.horizon, p.sky, .45f), 0,235, 280,212, 411,129, 457,143, 493,142,
                556,169, 625,143, 655,161, 712,181, 779,171, 854,143, 934,130, 960,130)
            mountains(mix(p.sky, p.horizon, .14f), 0,231, 426,171, 484,176, 562,146, 597,160,
                678,189, 728,198, 809,175, 873,137, 912,127, 960,101)
            mountains(mix(p.sky, p.base, .42f), 0,254, 403,193, 501,155, 537,168, 558,168,
                667,215, 723,216, 858,166, 889,165, 960,137)
            mountains(mix(p.sky, p.base, .75f), 0,252, 391,211, 474,183, 530,190, 583,209,
                709,234, 775,224, 875,185, 930,174, 960,165)
            mountains(p.base, 0,238, 385,213, 480,210, 609,233, 735,251, 809,230, 918,214, 960,192)
        }
        val transparent = p.base and 0xffffff
        if (!p.oled || photo != null) {
            fill(LinearGradient(255f, 0f, 630f, 0f, p.base, transparent, clamp))
            fill(LinearGradient(0f, 0f, 0f, 275f, intArrayOf(p.base, transparent, transparent, p.base),
                floatArrayOf(0f, .34f, .65f, 1f), clamp))
        }
        restore()
    }

    override fun setAlpha(alpha: Int) { brush.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { brush.colorFilter = filter }
    @Deprecated("Unused by Android")
    override fun getOpacity() = PixelFormat.OPAQUE
}
