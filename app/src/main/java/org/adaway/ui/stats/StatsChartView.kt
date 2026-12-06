package org.adaway.ui.stats

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import com.google.android.material.color.MaterialColors
import org.adaway.model.vpn.DnsStats
import java.time.format.TextStyle
import java.util.Locale
import com.google.android.material.R as MaterialR

/**
 * This view draws the DNS requests of the last days as rounded bars: the requests in a tonal
 * color, the blocked ones over them in the primary color.
 */
class StatsChartView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val totalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MaterialColors.getColor(this@StatsChartView, MaterialR.attr.colorPrimaryContainer)
    }
    private val blockedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MaterialColors.getColor(this@StatsChartView, androidx.appcompat.R.attr.colorPrimary)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MaterialColors.getColor(this@StatsChartView, MaterialR.attr.colorOnSurfaceVariant)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
        textAlign = Paint.Align.CENTER
    }
    private val todayLabelPaint = Paint(labelPaint).apply {
        color = MaterialColors.getColor(this@StatsChartView, MaterialR.attr.colorOnSurface)
        isFakeBoldText = true
    }
    private val bar = RectF()
    private val labelHeight = 24 * resources.displayMetrics.density

    /**
     * The days to draw, the last one being today.
     */
    var days: List<DnsStats.Day> = emptyList()
        set(value) {
            field = value
            contentDescription = value.joinToString(" ") { day ->
                "${day.date.dayLabel()} ${day.blocked}/${day.total}."
            }
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (days.isEmpty()) {
            return
        }
        val max = days.maxOf { it.total }.coerceAtLeast(1)
        val width = (width - paddingLeft - paddingRight).toFloat()
        val chartHeight = height - paddingTop - paddingBottom - labelHeight
        val slot = width / days.size
        val barWidth = minOf(slot * 0.56f, 40 * resources.displayMetrics.density)
        val radius = barWidth / 2
        val bottom = paddingTop + chartHeight
        days.forEachIndexed { index, day ->
            val center = paddingLeft + slot * index + slot / 2
            val left = center - barWidth / 2
            val right = center + barWidth / 2
            // Always draw a small bar so empty days are visible
            val totalHeight = maxOf(barWidth, chartHeight * day.total / max)
            bar.set(left, bottom - totalHeight, right, bottom)
            canvas.drawRoundRect(bar, radius, radius, totalPaint)
            if (day.blocked > 0) {
                val blockedHeight = maxOf(barWidth, chartHeight * day.blocked / max)
                bar.set(left, bottom - blockedHeight, right, bottom)
                canvas.drawRoundRect(bar, radius, radius, blockedPaint)
            }
            val paint = if (index == days.lastIndex) todayLabelPaint else labelPaint
            canvas.drawText(day.date.dayLabel(), center, bottom + labelHeight * 0.8f, paint)
        }
    }

    private fun java.time.LocalDate.dayLabel(): String =
        dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
}
