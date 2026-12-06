package com.awisogera.votingpostermaker

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

/** A small vector brand mark drawn in Kotlin; no bitmap asset is used. */
internal class PremiumBrandMark(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val unit = minOf(width, height).toFloat().coerceAtLeast(1f)
        val save = canvas.save()
        canvas.translate((width - unit) / 2f, (height - unit) / 2f)
        canvas.scale(unit / 72f, unit / 72f)

        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(4f, 4f, 68f, 68f,
            intArrayOf(0xff182fae.toInt(), 0xff4520cf.toInt(), 0xff8a20dc.toInt()),
            null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(4f, 5f, 68f, 68f, 20f, 20f, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = 0xffffdc75.toInt()
        canvas.drawRoundRect(4f, 5f, 68f, 68f, 20f, 20f, paint)

        // Stylised golden laurel branches around the ballot box.
        paint.strokeWidth = 1.8f
        paint.style = Paint.Style.STROKE
        path.reset()
        path.moveTo(15f, 56f)
        path.cubicTo(3f, 42f, 8f, 20f, 25f, 13f)
        canvas.drawPath(path, paint)
        path.reset()
        path.moveTo(57f, 56f)
        path.cubicTo(69f, 42f, 64f, 20f, 47f, 13f)
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        for (i in 0..3) {
            val y = 23f + i * 8f
            canvas.drawOval(8f + i * 1.5f, y, 15f + i * 1.5f, y + 4f, paint)
            canvas.drawOval(57f - i * 1.5f, y, 64f - i * 1.5f, y + 4f, paint)
        }

        // Ballot box.
        paint.shader = LinearGradient(23f, 31f, 50f, 59f,
            0xff16c7ff.toInt(), 0xff1450dc.toInt(), Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(17f, 34f)
        path.lineTo(36f, 25f)
        path.lineTo(56f, 34f)
        path.lineTo(36f, 44f)
        path.close()
        canvas.drawPath(path, paint)
        paint.shader = null
        paint.color = 0xff1752d4.toInt()
        path.reset()
        path.moveTo(17f, 34f)
        path.lineTo(36f, 44f)
        path.lineTo(36f, 61f)
        path.lineTo(17f, 50f)
        path.close()
        canvas.drawPath(path, paint)
        paint.color = 0xff6532e8.toInt()
        path.reset()
        path.moveTo(36f, 44f)
        path.lineTo(56f, 34f)
        path.lineTo(56f, 50f)
        path.lineTo(36f, 61f)
        path.close()
        canvas.drawPath(path, paint)

        // White ballot card and check mark.
        paint.color = Color.WHITE
        canvas.drawRoundRect(27f, 15f, 45f, 38f, 3f, 3f, paint)
        paint.color = 0xff6a22d4.toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3.2f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        path.reset()
        path.moveTo(31f, 27f)
        path.lineTo(35f, 31f)
        path.lineTo(42f, 22f)
        canvas.drawPath(path, paint)

        // Crown.
        paint.style = Paint.Style.FILL
        paint.color = 0xffffd45e.toInt()
        path.reset()
        path.moveTo(26f, 12f)
        path.lineTo(23f, 4f)
        path.lineTo(32f, 9f)
        path.lineTo(36f, 1f)
        path.lineTo(40f, 9f)
        path.lineTo(49f, 4f)
        path.lineTo(46f, 12f)
        path.close()
        canvas.drawPath(path, paint)
        canvas.restoreToCount(save)
    }
}

/** White save glyph used inside the gradient Save control. */
internal class PremiumSaveGlyph(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        canvas.scale(width / 32f, height / 32f)
        paint.color = Color.WHITE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawRoundRect(4f, 3f, 28f, 29f, 3f, 3f, paint)
        canvas.drawRect(9f, 4f, 23f, 13f, paint)
        canvas.drawRoundRect(9f, 18f, 23f, 26f, 1.5f, 1.5f, paint)
        canvas.restoreToCount(save)
    }
}
