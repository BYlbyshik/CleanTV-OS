package org.cleantv.launcher

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader

/** A quiet sunset for the home header, drawn at the display resolution. */
internal fun Canvas.drawCatValley(p: Palette, paint: Paint) {
    val ink = Color.rgb(77, 47, 36)
    val cream = Color.rgb(255, 248, 227)
    val sunset = if (p.light) Color.rgb(249, 197, 138) else Color.rgb(219, 136, 86)
    fun hill(color: Int, block: Path.() -> Unit) {
        paint.color = color
        drawPath(Path().apply {
            moveTo(230f, 275f)
            block()
            lineTo(960f, 280f)
            lineTo(230f, 280f)
            close()
        }, paint)
    }
    fun stroke(color: Int, size: Float, block: Path.() -> Unit) {
        paint.strokeWidth = size
        paint.strokeCap = Paint.Cap.ROUND
        paint.style = Paint.Style.STROKE
        paint.color = color
        drawPath(Path().apply(block), paint)
        paint.style = Paint.Style.FILL
    }
    paint.shader = RadialGradient(687f, 190f, 353f,
        intArrayOf(sunset, mix(sunset, p.base, .37f), p.base), floatArrayOf(0f, .52f, 1f),
        Shader.TileMode.CLAMP)
    drawRect(300f, 0f, 960f, 280f, paint)
    paint.shader = null
    paint.color = cream
    drawCircle(681f, 139f, 45f, paint)
    val birds = listOf(570f to 126f, 596f to 111f, 554f to 106f)
    for ((x,y) in birds) {
        stroke(mix(ink, p.base, .25f), 1.65f) {
            moveTo(x-7, y-2)
            quadTo(x-2, y-2, x, y+1.5f)
            quadTo(x+2, y-3, x+7, y-4)
        }
    }
    hill(mix(sunset, Color.rgb(196, 124, 80), .41f)) {
        cubicTo(427f, 194f, 484f, 95f, 590f, 152f)
        cubicTo(696f, 210f, 701f, 155f, 842f, 118f)
        quadTo(900f, 102f, 960f, 124f)
    }
    hill(Color.rgb(211, 144, 99)) {
        cubicTo(463f, 276f, 547f, 130f, 657f, 172f)
        cubicTo(759f, 207f, 847f, 118f, 960f, 133f)
    }
    hill(mix(ink, sunset, .57f)) {
        cubicTo(439f, 118f, 492f, 135f, 601f, 184f)
        cubicTo(763f, 249f, 872f, 119f, 960f, 162f)
    }
    hill(mix(ink, sunset, .31f)) {
        cubicTo(413f, 145f, 511f, 185f, 643f, 215f)
        cubicTo(774f, 247f, 873f, 167f, 960f, 179f)
    }
    hill(mix(ink, sunset, .13f)) {
        cubicTo(538f, 265f, 709f, 210f, 796f, 205f)
        quadTo(890f, 206f, 960f, 180f)
    }
    // A seated cat seen from behind. Its curled tail overlaps the low ridge.
    save()
    translate(794f, 206f)
    paint.color = ink
    drawPath(Path().apply {
        moveTo(-18f, 2f)
        cubicTo(-24f,-12f, -10f,-24f, -10f,-36f)
        cubicTo(-22f,-41f, -23f,-47f, -19f,-53f)
        lineTo(-20f,-68f)
        quadTo(-19f,-70f,-9f,-60f)
        quadTo(-3f,-62f,4f,-60f)
        lineTo(13f,-69f)
        quadTo(15f,-70f,14f,-54f)
        cubicTo(20f,-45f, 16f,-41f, 9f,-36f)
        cubicTo(10f,-25f, 27f,-14f, 19f,1f)
        quadTo(4f,5f,-18f,2f)
        close()
    }, paint)
    stroke(ink, 7f) {
        moveTo(14f,-3f)
        cubicTo(30f,6f,55f,1f,47f,-13f)
        cubicTo(43f,-20f,36f,-16f,38f,-11f)
    }
    stroke(ink, 1.1f) {
        moveTo(-18f,-45f); lineTo(-26f,-46f)
        moveTo(-17f,-43f); lineTo(-25f,-42f)
        moveTo(12f,-44f); lineTo(21f,-45f)
        moveTo(12f,-42f); lineTo(21f,-40f)
    }
    stroke(Color.rgb(249, 178, 98), 2f) {
        moveTo(-10f,-35f)
        quadTo(1f,-32f,9f,-36f)
    }
    restore()
    // Reeds along the edge, with rounded seeds.
    for (i in 0..15) {
        val x = if (i < 9) 865f + i * 10f else 505f + (i - 9) * 11f
        val y = if (i < 9) 207f - (x - 865f) * .17f else 224f
        val dx = (i * 13 % 21) - 10f
        val h = 12f + i * 19 % 28
        val color = mix(ink, sunset, .22f)
        stroke(color, 1.2f) {
            moveTo(x,y)
            quadTo(x+dx*.2f, y-h*.6f, x+dx,y-h)
        }
        stroke(color, 3f) {
            moveTo(x+dx,y-h)
            lineTo(x+dx*1.22f,y-h-5f)
        }
    }
}
