package com.aiphotostudio.pro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.min

class CompareView(context: Context) : View(context) {
    var before: android.graphics.Bitmap? = null
        set(value) { field = value; invalidate() }
    var after: android.graphics.Bitmap? = null
        set(value) { field = value; invalidate() }
    var split: Float = 0.5f
        set(value) { field = value.coerceIn(0.02f, 0.98f); invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB79AFF.toInt()
        strokeWidth = 5f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val original = before ?: return
        val enhanced = after ?: return
        val scale = min(width.toFloat() / original.width, height.toFloat() / original.height)
        val w = original.width * scale
        val h = original.height * scale
        val left = (width - w) / 2f
        val top = (height - h) / 2f
        val dst = RectF(left, top, left + w, top + h)
        canvas.drawBitmap(enhanced, null, dst, paint)
        val dividerX = left + w * split
        val save = canvas.save()
        canvas.clipRect(left, top, dividerX, top + h)
        canvas.drawBitmap(original, null, dst, paint)
        canvas.restoreToCount(save)
        canvas.drawLine(dividerX, top, dividerX, top + h, linePaint)
        canvas.drawCircle(dividerX, top + h / 2f, 18f, linePaint)
    }
}
