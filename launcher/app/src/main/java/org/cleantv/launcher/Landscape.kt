package org.cleantv.launcher

import android.graphics.*
import android.graphics.drawable.Drawable
import kotlin.math.max
import kotlin.math.roundToInt

internal class Palette(mode: Int, swatch: Int) {
    val beige = mode == 3
    val light = mode == 1 || beige
    val oled = mode == 2
    private val tones = arrayOf(
        listOf("#7AF3D7", "#0A665D", "#064740", "#0B1A2C", "#215467", "#53C3BF"),
        listOf("#A1D4FF", "#164A87", "#0D3265", "#10172F", "#2B4477", "#7EB2DB"),
        listOf("#FFB0A3", "#9B302C", "#792437", "#211628", "#614057", "#E68373"),
        listOf("#D3BAFF", "#6F35AD", "#311456", "#171526", "#443B70", "#9574D0"),
        listOf("#FFCF79", "#874603", "#4A230B", "#211B1A", "#714731", "#E39751"),
        listOf("#CCF585", "#416C14", "#22420C", "#111D20", "#385C48", "#8EC866"),
        listOf("#F8CE97", "#945027", "#402512", "#251C1A", "#7E5142", "#EBAC72"),
        listOf("#E7BFA6", "#694532", "#3A271C", "#221916", "#754C35", "#CA9674"),
        listOf("#FFBCA6", "#A14932", "#451D15", "#281B19", "#834839", "#E49378"),
        listOf("#CADDB4", "#4F643D", "#273421", "#1A211D", "#4D6752", "#A4BF98")
    )[swatch.coerceIn(0, 9)].map { Color.parseColor(it) }

    val accent = tones[if (light) 1 else 0]
    val onAccent = if (beige) Color.rgb(255,251,242) else if (light) Color.WHITE else tones[2]
    val base = when {
        oled -> Color.BLACK
        beige -> Color.rgb(246, 235, 217)
        light -> Color.rgb(237, 244, 249)
        else -> tones[3]
    }
    val text = if (beige) Color.rgb(58, 38, 29) else if (light) Color.rgb(13, 30, 52) else Color.rgb(247, 252, 255)
    val quiet = mix(text, base, .24f)
    val surface = if (beige) Color.rgb(255, 249, 238) else if (light) Color.WHITE else mix(base, tones[4], .35f)
    val picked = if (beige) mix(base, accent, .14f) else mix(surface, accent, .18f)
    val sky = if (light) mix(base, tones[5], .56f) else tones[4]
    val horizon = if (light) Color.WHITE else tones[5]
}

internal fun mix(a: Int, b: Int, fraction: Float): Int {
    fun lerp(x: Int, y: Int) = (x + (y - x) * fraction).roundToInt()
    return Color.rgb(lerp(Color.red(a), Color.red(b)), lerp(Color.green(a), Color.green(b)),
        lerp(Color.blue(a), Color.blue(b)))
}

/** Static vectors in a 960 × 540 design space. No timer or render loop. */
internal class Landscape(private val palette: Palette, private val photo: Bitmap? = null,
                         private val scene: Int = 0) : Drawable() {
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
        } else if (!p.oled && scene == 5) {
            drawCatValley(p, brush)
        } else if (!p.oled && scene in 1..3) {
            val (bright, dark) = when (scene) {
                1 -> mix(p.horizon, Color.rgb(81, 249, 196), .6f) to Color.rgb(54, 74, 145)
                2 -> Color.rgb(255, 190, 113) to Color.rgb(157, 71, 133)
                else -> Color.rgb(92, 206, 245) to Color.rgb(33, 72, 152)
            }
            val shade = mix(dark, p.base, if (p.light) .65f else .24f)
            fill(RadialGradient(764f, 160f, 365f, intArrayOf(bright, shade, p.base),
                floatArrayOf(0f, .5f, 1f), clamp))
            if (scene == 2) {
                brush.color = Color.rgb(255, 243, 212)
                drawCircle(750f, 147f, 45f, brush)
            }
            for (i in 0..3) {
                val y = if (scene == 1) 110f + i * 19f else 185f + i * 15f
                val wave = Path().apply {
                    moveTo(0f, y)
                    cubicTo(245f, y - 116f, 525f, y + 90f, 705f, y - 4f * i)
                    cubicTo(818f, y - 10f - i * 4f, 879f, y - 95f + i * 15f, 960f, y - 72f + i * 12f)
                    lineTo(960f, 540f)
                    lineTo(0f, 540f)
                    close()
                }
                val top = if (scene == 1) mix(bright, shade, i * .15f) else mix(shade, p.base, i * .2f)
                brush.shader = LinearGradient(740f, y - 25f, 756f, y + 85f, top, p.base, clamp)
                brush.alpha = if (scene == 1) 106 else 184
                drawPath(wave, brush)
                brush.shader = null
                brush.alpha = 255
            }
        } else if (!p.oled && scene == 0) {
            fill(RadialGradient(745f, 215f, 450f, intArrayOf(p.horizon, p.sky, p.base),
                floatArrayOf(0f, .52f, 1f), clamp))
            if (!p.light) {
                for (i in 0..45) {
                    val x = 440f + (i * 327 % 521)
                    val y = 12f + (i * i * 133 % 141)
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
            // Reflected light in the lake and pine silhouettes at the water's edge.
            brush.shader = LinearGradient(0f, 222f, 0f, 273f, p.horizon, p.base, clamp)
            drawRect(470f, 222f, 960f, 280f, brush)
            brush.shader = null
            for (i in 0..12) {
                val left = 699f + (i * 47 % 65)
                brush.color = mix(p.text, p.horizon, .3f)
                drawRect(left, 225f + 3f*i, left + 6f + (i * 17 % 36), 226f + 3f*i, brush)
            }
            for (i in 0..72) {
                val x = (if (i < 38) 473f + i * 4.5f else 809f + (i - 38) * 4.6f)
                val y = 235f - kotlin.math.abs(x - 728f) * .17f
                val h = 8f + (i * 47 % 26)
                brush.color = mix(p.base, p.sky, .13f)
                drawPath(Path().apply {
                    moveTo(x, y - h)
                    lineTo(x + h * .22f, y)
                    lineTo(x - h * .22f, y)
                    close()
                }, brush)
            }
            mountains(mix(p.base, p.sky, .13f), 0,231, 400,190, 480,188, 640,215, 675,226,
                535,231, 706,257, 735,272, 887,237, 788,226, 875,208, 960,190)
            mountains(p.base, 0,238, 385,213, 480,210, 609,241, 735,290, 809,254, 918,227, 960,201)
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
