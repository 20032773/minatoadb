package org.adaway.ui.stats;

import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.adaway.AdAwayApplication;
import org.adaway.R;
import org.adaway.databinding.StatsActivityBinding;
import org.adaway.databinding.StatsItemBinding;
import org.adaway.helper.ThemeHelper;
import org.adaway.model.vpn.AppKeys;
import org.adaway.model.vpn.DnsStats;
import org.adaway.ui.check.DomainCheckActivity;

import java.text.NumberFormat;

/**
 * This activity shows the DNS request statistics counted by the VPN.
 */
public class StatsActivity extends AppCompatActivity {
    private static final int DAY_COUNT = 7;
    private static final int TOP_COUNT = 10;
    private static final long REFRESH_DELAY_MS = 3000;

    private StatsActivityBinding binding;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, REFRESH_DELAY_MS);
        }
    };
    private final NumberFormat numberFormat = NumberFormat.getIntegerInstance();
    @Nullable
    private DnsStats stats;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ThemeHelper.applyTheme(this);
        this.binding = StatsActivityBinding.inflate(getLayoutInflater());
        setContentView(this.binding.getRoot());
        this.binding.statsToolbar.setNavigationOnClickListener(v -> finish());
        this.binding.statsToolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.stats_reset) {
                confirmReset();
                return true;
            }
            return false;
        });
        this.binding.legendBlockedView.setBackground(dot(androidx.appcompat.R.attr.colorPrimary));
        this.binding.legendTotalView.setBackground(dot(com.google.android.material.R.attr.colorPrimaryContainer));
        this.stats = ((AdAwayApplication) getApplication()).getAdBlockModel().getStats();
        this.binding.statsUnavailableCardView.setVisibility(this.stats == null ? View.VISIBLE : View.GONE);
        this.binding.statsToolbar.getMenu().findItem(R.id.stats_reset).setVisible(this.stats != null);
    }

    @Override
    protected void onStart() {
        super.onStart();
        this.handler.post(this.refreshTask);
    }

    @Override
    protected void onStop() {
        this.handler.removeCallbacks(this.refreshTask);
        super.onStop();
    }

    private Drawable dot(int colorAttribute) {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(MaterialColors.getColor(this.binding.getRoot(), colorAttribute));
        return dot;
    }

    private void confirmReset() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.stats_reset)
                .setMessage(R.string.stats_reset_message)
                .setPositiveButton(R.string.stats_reset_confirm, (dialog, which) -> {
                    if (this.stats != null) {
                        this.stats.reset();
                        refresh();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void refresh() {
        DnsStats.Snapshot snapshot = this.stats == null ?
                DnsStats.emptySnapshot(DAY_COUNT) :
                this.stats.snapshot(DAY_COUNT, TOP_COUNT);
        DnsStats.Day today = snapshot.getToday();
        this.binding.todayBlockedTextView.setText(this.numberFormat.format(today.blocked));
        this.binding.todaySummaryTextView.setText(getString(R.string.stats_today_summary,
                this.numberFormat.format(today.total), percent(today.blocked, today.total)));
        this.binding.periodSummaryTextView.setText(getString(R.string.stats_period_summary,
                this.numberFormat.format(snapshot.blocked), this.numberFormat.format(snapshot.total),
                percent(snapshot.blocked, snapshot.total)));
        this.binding.statsChartView.setDays(snapshot.days);
        bindHosts(snapshot);
        bindApps(snapshot);
        this.binding.sinceTextView.setText(getString(R.string.stats_since,
                DateUtils.formatDateTime(this, snapshot.since, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_YEAR)));
    }

    private String percent(long part, long total) {
        double ratio = total == 0 ? 0 : 100D * part / total;
        return String.format(java.util.Locale.getDefault(), "%.1f%%", ratio);
    }

    private void bindHosts(DnsStats.Snapshot snapshot) {
        LinearLayout container = this.binding.topHostsContainer;
        container.removeAllViews();
        if (snapshot.topBlockedHosts.isEmpty()) {
            addEmptyRow(container);
            return;
        }
        long max = snapshot.topBlockedHosts.get(0).blocked;
        for (DnsStats.Count count : snapshot.topBlockedHosts) {
            StatsItemBinding item = StatsItemBinding.inflate(LayoutInflater.from(this), container, true);
            item.statsItemTitleTextView.setText(count.name);
            item.statsItemCountTextView.setText(this.numberFormat.format(count.blocked));
            item.statsItemProgress.setProgress((int) (1000 * count.blocked / Math.max(1, max)));
            item.getRoot().setOnClickListener(v -> startActivity(new Intent(this, DomainCheckActivity.class)
                    .putExtra(DomainCheckActivity.EXTRA_HOST, count.name)));
        }
    }

    private void bindApps(DnsStats.Snapshot snapshot) {
        LinearLayout container = this.binding.topAppsContainer;
        container.removeAllViews();
        if (snapshot.topApps.isEmpty()) {
            addEmptyRow(container);
            return;
        }
        long max = 1;
        for (DnsStats.Count count : snapshot.topApps) {
            max = Math.max(max, count.blocked);
        }
        for (DnsStats.Count count : snapshot.topApps) {
            StatsItemBinding item = StatsItemBinding.inflate(LayoutInflater.from(this), container, true);
            item.statsItemTitleTextView.setText(AppKeys.getLabel(this, count.name));
            item.statsItemTitleTextView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            Drawable icon = AppKeys.getIcon(this, count.name);
            if (icon != null) {
                item.statsItemIconView.setImageDrawable(icon);
                item.statsItemIconView.setVisibility(View.VISIBLE);
            }
            item.statsItemSubtitleTextView.setText(getString(R.string.stats_app_requests,
                    this.numberFormat.format(count.total)));
            item.statsItemSubtitleTextView.setVisibility(View.VISIBLE);
            item.statsItemCountTextView.setText(this.numberFormat.format(count.blocked));
            item.statsItemProgress.setProgress((int) (1000 * count.blocked / max));
            item.getRoot().setClickable(false);
        }
    }

    private void addEmptyRow(LinearLayout container) {
        StatsItemBinding item = StatsItemBinding.inflate(LayoutInflater.from(this), container, true);
        item.statsItemTitleTextView.setText(R.string.stats_empty);
        item.statsItemTitleTextView.setTextColor(MaterialColors.getColor(item.getRoot(),
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        item.statsItemProgress.setVisibility(View.GONE);
        item.getRoot().setClickable(false);
    }
}
