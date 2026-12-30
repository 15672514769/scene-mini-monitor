package com.omarea.ui.fw

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import java.util.concurrent.LinkedBlockingQueue

/**
 * 复刻自 Scene N1 2026.12 的 com.omarea.ui.CpuChartBarView。
 * 数据：数组每项为 0..100 的负载百分比，画成并排圆角柱（柱高 = 负载，满柱在 5px 宽下即圆点）。
 */
class CpuChartBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var paint: Paint? = null
    private var mHeight: Float = 0f
    private var barWidth: Float = 0f

    private var maxCount: Int = 5
    private var minAlpha: Int = 35
    private var maxAlpha: Int = 255
    private var accentColor: Int = Color.parseColor("#87D3FF")
    private val colorHigh: Int = Color.parseColor("#FC8A1B")
    private val colorVeryHigh: Int = Color.parseColor("#F9592F")

    private val queue = LinkedBlockingQueue<Int>()

    init {
        for (i in 0 until maxCount) {
            queue.add(0)
        }
    }

    fun setAccentColor(color: Int) {
        accentColor = color
        invalidate()
    }

    fun setMinAlpha(alpha: Int) {
        minAlpha = alpha
    }

    fun setMaxAlpha(alpha: Int) {
        maxAlpha = alpha
    }

    fun setMaxHistory(count: Int) {
        if (count <= 0) return
        maxCount = count
        while (queue.size < count) queue.add(0)
        while (queue.size > count) queue.poll()
        barWidth = if (maxCount > 0) width.toFloat() / maxCount else 0f
        invalidate()
    }

    /** 每个核心一个负载值（0..100） */
    fun setData(data: IntArray) {
        if (data.isEmpty()) return
        maxCount = data.size
        queue.clear()
        for (v in data) queue.add(v.coerceIn(0, 100))
        barWidth = width.toFloat() / maxCount
        invalidate()
    }

    /** 单值历史（如 GPU 负载）：push 一个值，队列保留最近 maxCount 个 */
    fun pushLoad(load: Int) {
        queue.add(load.coerceIn(0, 100))
        if (queue.size > maxCount) queue.poll()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        mHeight = h.toFloat()
        barWidth = if (maxCount > 0) w.toFloat() / maxCount else 0f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (paint == null) {
            paint = Paint()
            paint!!.isAntiAlias = true
            paint!!.style = Paint.Style.FILL
            paint!!.strokeWidth = 0f
        }
        val p = paint ?: return
        if (barWidth <= 0f && maxCount > 0) {
            barWidth = width.toFloat() / maxCount
        }
        var index = 0
        for (v in queue) {
            val ratio = v
            p.color = when {
                ratio > 85 -> colorVeryHigh
                ratio > 65 -> colorHigh
                else -> accentColor
            }
            p.alpha = Math.min(minAlpha + ((ratio / 100.0f / 2f) * 255).toInt(), maxAlpha)

            val top: Float = when {
                ratio <= 5 -> mHeight - (mHeight / 20f)
                ratio >= 98 -> 0f
                else -> (100 - ratio) * mHeight / 100f
            }
            val left = index * barWidth + barWidth * 0.05f
            val right = index * barWidth + barWidth * 0.95f
            canvas.drawRoundRect(left, top, right, mHeight, 5f, 5f, p)
            index++
        }
    }
}
