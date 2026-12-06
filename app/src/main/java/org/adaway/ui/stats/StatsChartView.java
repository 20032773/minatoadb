package org.adaway.ui.stats;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;

import org.adaway.model.vpn.DnsStats;

import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * This view draws the DNS requests of the last days as rounded bars: the requests in a tonal
 * color, the blocked ones over them in the primary color.
 */
public class StatsChartView extends View {
    private final Paint totalPaint;
    private final Paint blockedPaint;
    private final Paint labelPaint;
    private final Paint todayLabelPaint;
    private final RectF bar;
    private final float labelHeight;
    private List<DnsStats.Day> days;

    public StatsChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        float density = getResources().getDisplayMetrics().density;
        this.totalPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.totalPaint.setColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimaryContainer));
        this.blockedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.blockedPaint.setColor(MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary));
        this.labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.labelPaint.setColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant));
        this.labelPaint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 12,
                getResources().getDisplayMetrics()));
        this.labelPaint.setTextAlign(Paint.Align.CENTER);
        this.todayLabelPaint = new Paint(this.labelPaint);
        this.todayLabelPaint.setColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface));
        this.todayLabelPaint.setFakeBoldText(true);
        this.bar = new RectF();
        this.labelHeight = 24 * density;
        this.days = new ArrayList<>();
    }

    /**
     * Set the days to draw.
     *
     * @param days The days, the last one being today.
     */
    public void setDays(@NonNull List<DnsStats.Day> days) {
        this.days = days;
        StringBuilder description = new StringBuilder();
        for (DnsStats.Day day : days) {
            description.append(day.date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.getDefault()))
                    .append(' ').append(day.blocked).append('/').append(day.total).append(". ");
        }
        setContentDescription(description);
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int count = this.days.size();
        if (count == 0) {
            return;
        }
        long max = 1;
        for (DnsStats.Day day : this.days) {
            max = Math.max(max, day.total);
        }
        float width = getWidth() - getPaddingLeft() - getPaddingRight();
        float chartHeight = getHeight() - getPaddingTop() - getPaddingBottom() - this.labelHeight;
        float slot = width / count;
        float barWidth = Math.min(slot * 0.56f, 40 * getResources().getDisplayMetrics().density);
        float radius = barWidth / 2;
        float bottom = getPaddingTop() + chartHeight;
        for (int i = 0; i < count; i++) {
            DnsStats.Day day = this.days.get(i);
            float center = getPaddingLeft() + slot * i + slot / 2;
            float left = center - barWidth / 2;
            float right = center + barWidth / 2;
            // Always draw a small bar so empty days are visible
            float totalHeight = Math.max(barWidth, chartHeight * day.total / max);
            this.bar.set(left, bottom - totalHeight, right, bottom);
            canvas.drawRoundRect(this.bar, radius, radius, this.totalPaint);
            if (day.blocked > 0) {
                float blockedHeight = Math.max(barWidth, chartHeight * day.blocked / max);
                this.bar.set(left, bottom - blockedHeight, right, bottom);
                canvas.drawRoundRect(this.bar, radius, radius, this.blockedPaint);
            }
            String label = day.date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.getDefault());
            canvas.drawText(label, center, bottom + this.labelHeight * 0.8f,
                    i == count - 1 ? this.todayLabelPaint : this.labelPaint);
        }
    }
}
