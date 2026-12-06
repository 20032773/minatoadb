package org.adaway.ui.stats

import android.content.Intent
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.AttrRes
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.adaway.AdAwayApplication
import org.adaway.R
import org.adaway.databinding.StatsActivityBinding
import org.adaway.databinding.StatsItemBinding
import org.adaway.helper.ThemeHelper
import org.adaway.model.vpn.AppKeys
import org.adaway.model.vpn.DnsStats
import org.adaway.ui.check.DomainCheckActivity
import java.text.NumberFormat
import java.util.Locale
import com.google.android.material.R as MaterialR

/**
 * This activity shows the DNS request statistics counted by the VPN.
 */
class StatsActivity : AppCompatActivity() {
    private lateinit var binding: StatsActivityBinding
    private val numberFormat: NumberFormat = NumberFormat.getIntegerInstance()

    /**
     * The statistics, `null` if the ad block method does not count requests (root mode).
     */
    private val stats: DnsStats? by lazy { (application as AdAwayApplication).adBlockModel.stats }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeHelper.applyTheme(this)
        binding = StatsActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.statsToolbar.setNavigationOnClickListener { finish() }
        binding.statsToolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.stats_reset) {
                confirmReset()
                true
            } else {
                false
            }
        }
        binding.statsToolbar.menu.findItem(R.id.stats_reset).isVisible = stats != null
        binding.statsUnavailableCardView.visibility = if (stats == null) View.VISIBLE else View.GONE
        binding.legendBlockedView.background = dot(androidx.appcompat.R.attr.colorPrimary)
        binding.legendTotalView.background = dot(MaterialR.attr.colorPrimaryContainer)
        // Refresh the counters while visible
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    refresh()
                    delay(REFRESH_DELAY_MS)
                }
            }
        }
    }

    private fun dot(@AttrRes colorAttribute: Int): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color(colorAttribute))
    }

    private fun color(@AttrRes attribute: Int): Int = MaterialColors.getColor(binding.root, attribute)

    private fun confirmReset() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.stats_reset)
            .setMessage(R.string.stats_reset_message)
            .setPositiveButton(R.string.stats_reset_confirm) { _, _ ->
                stats?.let {
                    it.reset()
                    refresh()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun refresh() {
        val snapshot = stats?.snapshot(DAY_COUNT, TOP_COUNT) ?: DnsStats.emptySnapshot(DAY_COUNT)
        val today = snapshot.today
        binding.todayBlockedTextView.text = numberFormat.format(today.blocked)
        binding.todaySummaryTextView.text = getString(R.string.stats_today_summary,
            numberFormat.format(today.total), percent(today.blocked, today.total))
        binding.periodSummaryTextView.text = getString(R.string.stats_period_summary,
            numberFormat.format(snapshot.blocked), numberFormat.format(snapshot.total),
            percent(snapshot.blocked, snapshot.total))
        binding.statsChartView.days = snapshot.days
        bindHosts(snapshot)
        bindApps(snapshot)
        binding.sinceTextView.text = getString(R.string.stats_since, DateUtils.formatDateTime(
            this, snapshot.since, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR))
    }

    private fun percent(part: Long, total: Long): String {
        val ratio = if (total == 0L) 0.0 else 100.0 * part / total
        return String.format(Locale.getDefault(), "%.1f%%", ratio)
    }

    private fun bindHosts(snapshot: DnsStats.Snapshot) {
        val container = binding.topHostsContainer
        container.removeAllViews()
        if (snapshot.topBlockedHosts.isEmpty()) {
            addEmptyRow(container)
            return
        }
        val max = snapshot.topBlockedHosts.first().blocked.coerceAtLeast(1)
        for (count in snapshot.topBlockedHosts) {
            addRow(container).apply {
                statsItemTitleTextView.text = count.name
                statsItemCountTextView.text = numberFormat.format(count.blocked)
                statsItemProgress.progress = (1000 * count.blocked / max).toInt()
                root.setOnClickListener {
                    startActivity(Intent(this@StatsActivity, DomainCheckActivity::class.java)
                        .putExtra(DomainCheckActivity.EXTRA_HOST, count.name))
                }
            }
        }
    }

    private fun bindApps(snapshot: DnsStats.Snapshot) {
        val container = binding.topAppsContainer
        container.removeAllViews()
        if (snapshot.topApps.isEmpty()) {
            addEmptyRow(container)
            return
        }
        val max = snapshot.topApps.maxOf { it.blocked }.coerceAtLeast(1)
        for (count in snapshot.topApps) {
            addRow(container).apply {
                statsItemTitleTextView.text = AppKeys.getLabel(this@StatsActivity, count.name)
                statsItemTitleTextView.ellipsize = TextUtils.TruncateAt.END
                AppKeys.getIcon(this@StatsActivity, count.name)?.let { icon ->
                    statsItemIconView.setImageDrawable(icon)
                    statsItemIconView.visibility = View.VISIBLE
                }
                statsItemSubtitleTextView.text = getString(R.string.stats_app_requests, numberFormat.format(count.total))
                statsItemSubtitleTextView.visibility = View.VISIBLE
                statsItemCountTextView.text = numberFormat.format(count.blocked)
                statsItemProgress.progress = (1000 * count.blocked / max).toInt()
                root.isClickable = false
            }
        }
    }

    private fun addRow(container: LinearLayout): StatsItemBinding =
        StatsItemBinding.inflate(LayoutInflater.from(this), container, true)

    private fun addEmptyRow(container: LinearLayout) {
        addRow(container).apply {
            statsItemTitleTextView.setText(R.string.stats_empty)
            statsItemTitleTextView.setTextColor(color(MaterialR.attr.colorOnSurfaceVariant))
            statsItemProgress.visibility = View.GONE
            root.isClickable = false
        }
    }

    private companion object {
        const val DAY_COUNT = 7
        const val TOP_COUNT = 10
        const val REFRESH_DELAY_MS = 3000L
    }
}
