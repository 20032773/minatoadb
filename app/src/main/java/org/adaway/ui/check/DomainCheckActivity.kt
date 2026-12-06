package org.adaway.ui.check

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.adaway.AdAwayApplication
import org.adaway.R
import org.adaway.databinding.DomainCheckActivityBinding
import org.adaway.databinding.StatsItemBinding
import org.adaway.db.AppDatabase
import org.adaway.db.entity.HostEntry
import org.adaway.db.entity.HostListItem
import org.adaway.db.entity.HostRuleMatch
import org.adaway.db.entity.HostsSource.USER_SOURCE_ID
import org.adaway.db.entity.ListType
import org.adaway.helper.ThemeHelper
import org.adaway.model.vpn.VpnModel
import org.adaway.ui.adblocking.ApplyConfigurationSnackbar
import org.adaway.util.RegexUtils
import com.google.android.material.R as MaterialR

/**
 * This activity checks how a domain is handled: blocked, allowed or redirected, and by which
 * rules of which sources.
 */
class DomainCheckActivity : AppCompatActivity() {
    private lateinit var binding: DomainCheckActivityBinding
    private lateinit var applySnackbar: ApplyConfigurationSnackbar
    private val database by lazy { AppDatabase.getInstance(this) }
    private val adBlockModel by lazy { (application as AdAwayApplication).adBlockModel }

    /**
     * The result of a domain check.
     */
    private class Result(val host: String, val entry: HostEntry?, val rules: List<HostRuleMatch>)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeHelper.applyTheme(this)
        binding = DomainCheckActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySnackbar = ApplyConfigurationSnackbar(binding.domainCheckRoot, false, false)
        binding.domainCheckToolbar.setNavigationOnClickListener { finish() }
        binding.checkButton.setOnClickListener { check() }
        binding.domainEditText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                check()
                true
            } else {
                false
            }
        }
        val host = intent.getStringExtra(EXTRA_HOST)
        if (host != null && savedInstanceState == null) {
            binding.domainEditText.setText(host)
            check()
        }
    }

    private fun check() {
        val host = DomainNames.normalize(binding.domainEditText.text?.toString().orEmpty())
        if (!RegexUtils.isValidHostname(host)) {
            binding.domainInputLayout.error = getString(R.string.domain_check_invalid)
            return
        }
        binding.domainInputLayout.error = null
        hideKeyboard()
        lifecycleScope.launch {
            showResult(withContext(Dispatchers.IO) { lookUp(host) })
        }
    }

    private fun lookUp(host: String): Result {
        val rules = database.hostsListItemDao().findRules(DomainNames.candidates(host))
        val model = adBlockModel
        // The VPN also matches the subdomain wildcards, the root mode only the exact hosts
        val entry = if (model is VpnModel) model.checkHost(host) else database.hostEntryDao().getEntry(host)
        return Result(host, entry, rules)
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(binding.domainEditText.windowToken, 0)
    }

    private fun showResult(result: Result) {
        val host = result.host
        val entry = result.entry
        val type = entry?.type ?: ListType.ALLOWED
        val hasUserRule = result.rules.any { it.sourceId == USER_SOURCE_ID && it.host == host }
        val hasAnyActiveRule = result.rules.any { it.enabled && it.sourceEnabled }
        // Verdict
        val verdict = when (type) {
            ListType.BLOCKED -> Verdict(
                MaterialR.attr.colorErrorContainer, MaterialR.attr.colorOnErrorContainer,
                R.drawable.baseline_block_24, getString(R.string.domain_check_blocked),
                if (entry != null && entry.host != host) {
                    getString(R.string.domain_check_blocked_by_wildcard, entry.host)
                } else {
                    getString(R.string.domain_check_blocked_detail)
                })
            ListType.REDIRECTED -> Verdict(
                MaterialR.attr.colorSecondaryContainer, MaterialR.attr.colorOnSecondaryContainer,
                R.drawable.baseline_compare_arrows_24, getString(R.string.domain_check_redirected),
                getString(R.string.domain_check_redirected_detail, entry?.redirection))
            else -> Verdict(
                MaterialR.attr.colorTertiaryContainer, MaterialR.attr.colorOnTertiaryContainer,
                R.drawable.baseline_check_24, getString(R.string.domain_check_allowed),
                getString(if (hasAnyActiveRule) R.string.domain_check_allowed_detail else R.string.domain_check_not_listed))
        }
        val contentColor = color(verdict.content)
        with(binding) {
            verdictCardView.setCardBackgroundColor(color(verdict.container))
            verdictIconView.setImageResource(verdict.icon)
            verdictIconView.imageTintList = ColorStateList.valueOf(contentColor)
            verdictTitleTextView.text = verdict.title
            verdictHostTextView.text = host
            verdictDetailTextView.text = verdict.detail
            listOf(verdictTitleTextView, verdictHostTextView, verdictDetailTextView).forEach {
                it.setTextColor(contentColor)
            }
            // Actions
            val action = if (type == ListType.BLOCKED) ListType.ALLOWED else ListType.BLOCKED
            primaryActionButton.setText(
                if (action == ListType.ALLOWED) R.string.domain_check_allow else R.string.domain_check_block)
            primaryActionButton.setIconResource(
                if (action == ListType.ALLOWED) R.drawable.baseline_check_24 else R.drawable.baseline_block_24)
            primaryActionButton.setOnClickListener { addUserRule(host, action) }
            removeUserRuleButton.visibility = if (hasUserRule) View.VISIBLE else View.GONE
            removeUserRuleButton.setOnClickListener { removeUserRule(host) }
            verdictCardView.visibility = View.VISIBLE
        }
        bindRules(result.rules)
    }

    private class Verdict(
        @AttrRes val container: Int,
        @AttrRes val content: Int,
        @DrawableRes val icon: Int,
        val title: String,
        val detail: String,
    )

    private fun bindRules(rules: List<HostRuleMatch>) {
        binding.rulesContainer.removeAllViews()
        if (rules.isEmpty()) {
            binding.rulesCardView.visibility = View.GONE
            return
        }
        for (rule in rules) {
            val active = rule.enabled && rule.sourceEnabled
            StatsItemBinding.inflate(LayoutInflater.from(this), binding.rulesContainer, true).apply {
                root.isClickable = false
                root.alpha = if (active) 1f else 0.6f
                statsItemProgress.visibility = View.GONE
                statsItemTitleTextView.text = rule.sourceLabel
                statsItemTitleTextView.ellipsize = TextUtils.TruncateAt.END
                // The public "type" field is the stored value, getType() its list type
                val type = ListType.fromValue(rule.type)
                statsItemSubtitleTextView.text = buildString {
                    append(getString(type.label())).append(" · ").append(rule.host)
                    if (type == ListType.REDIRECTED && rule.redirection != null) {
                        append(" → ").append(rule.redirection)
                    }
                    if (!active) {
                        append(" · ").append(getString(R.string.domain_check_rule_disabled))
                    }
                }
                statsItemSubtitleTextView.visibility = View.VISIBLE
                statsItemIconView.setImageResource(type.icon())
                statsItemIconView.imageTintList = ColorStateList.valueOf(color(MaterialR.attr.colorOnSurfaceVariant))
                statsItemIconView.scaleType = ImageView.ScaleType.CENTER
                statsItemIconView.visibility = View.VISIBLE
            }
        }
        binding.rulesCardView.visibility = View.VISIBLE
    }

    private fun addUserRule(host: String, type: ListType) {
        val item = HostListItem().apply {
            this.type = type
            this.host = host
            isEnabled = true
            sourceId = USER_SOURCE_ID
        }
        updateUserRules {
            // Replace any previous user rule of the domain
            deleteUserFromHost(host)
            insert(item)
        }
    }

    private fun removeUserRule(host: String) {
        updateUserRules { deleteUserFromHost(host) }
    }

    private fun updateUserRules(update: org.adaway.db.dao.HostListItemDao.() -> Unit) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { database.hostsListItemDao().update() }
            // The rules apply once the configuration is applied
            applySnackbar.notifyUpdateAvailable()
            check()
        }
    }

    private fun color(@AttrRes attribute: Int): Int = MaterialColors.getColor(binding.root, attribute)

    companion object {
        /**
         * The intent extra of the domain to check.
         */
        const val EXTRA_HOST = "org.adaway.extra.HOST"

        @StringRes
        private fun ListType.label(): Int = when (this) {
            ListType.BLOCKED -> R.string.domain_check_rule_blocked
            ListType.REDIRECTED -> R.string.domain_check_rule_redirected
            else -> R.string.domain_check_rule_allowed
        }

        @DrawableRes
        private fun ListType.icon(): Int = when (this) {
            ListType.BLOCKED -> R.drawable.baseline_block_24
            ListType.REDIRECTED -> R.drawable.baseline_compare_arrows_24
            else -> R.drawable.baseline_check_24
        }
    }
}
