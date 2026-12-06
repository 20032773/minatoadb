package org.adaway.ui.check;

import static org.adaway.db.entity.HostsSource.USER_SOURCE_ID;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.AttrRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.color.MaterialColors;

import org.adaway.AdAwayApplication;
import org.adaway.R;
import org.adaway.databinding.DomainCheckActivityBinding;
import org.adaway.databinding.StatsItemBinding;
import org.adaway.db.AppDatabase;
import org.adaway.db.dao.HostEntryDao;
import org.adaway.db.dao.HostListItemDao;
import org.adaway.db.entity.HostEntry;
import org.adaway.db.entity.HostListItem;
import org.adaway.db.entity.HostRuleMatch;
import org.adaway.db.entity.ListType;
import org.adaway.helper.ThemeHelper;
import org.adaway.model.adblocking.AdBlockModel;
import org.adaway.model.vpn.VpnModel;
import org.adaway.ui.adblocking.ApplyConfigurationSnackbar;
import org.adaway.util.AppExecutors;
import org.adaway.util.RegexUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * This activity checks how a domain is handled: blocked, allowed or redirected, and by which
 * rules of which sources.
 */
public class DomainCheckActivity extends AppCompatActivity {
    /**
     * The intent extra of the domain to check.
     */
    public static final String EXTRA_HOST = "org.adaway.extra.HOST";

    private DomainCheckActivityBinding binding;
    private HostListItemDao hostListItemDao;
    private HostEntryDao hostEntryDao;
    private AdBlockModel adBlockModel;
    private ApplyConfigurationSnackbar applySnackbar;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ThemeHelper.applyTheme(this);
        this.binding = DomainCheckActivityBinding.inflate(getLayoutInflater());
        setContentView(this.binding.getRoot());
        AppDatabase database = AppDatabase.getInstance(this);
        this.hostListItemDao = database.hostsListItemDao();
        this.hostEntryDao = database.hostEntryDao();
        this.adBlockModel = ((AdAwayApplication) getApplication()).getAdBlockModel();
        this.applySnackbar = new ApplyConfigurationSnackbar(this.binding.domainCheckRoot, false, false);
        this.binding.domainCheckToolbar.setNavigationOnClickListener(v -> finish());
        this.binding.checkButton.setOnClickListener(v -> check());
        this.binding.domainEditText.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                check();
                return true;
            }
            return false;
        });
        String host = getIntent().getStringExtra(EXTRA_HOST);
        if (host != null && savedInstanceState == null) {
            this.binding.domainEditText.setText(host);
            check();
        }
    }

    /**
     * Normalize a typed domain: lower case, without scheme, path, port or wildcard, with the full
     * width characters of CJK input methods turned to ASCII and internationalized names to punycode
     * (as in the hosts sources).
     *
     * @param input The typed domain or URL.
     * @return The domain, an empty string if it is not a valid domain.
     */
    static String normalize(String input) {
        String host = java.text.Normalizer.normalize(input, java.text.Normalizer.Form.NFKC)
                .replace('。', '.')
                .trim()
                .toLowerCase(Locale.ROOT);
        int scheme = host.indexOf("://");
        if (scheme != -1) {
            host = host.substring(scheme + 3);
        }
        for (char separator : new char[]{'/', '?', '#'}) {
            int index = host.indexOf(separator);
            if (index != -1) {
                host = host.substring(0, index);
            }
        }
        int userInfo = host.lastIndexOf('@');
        if (userInfo != -1) {
            host = host.substring(userInfo + 1);
        }
        int port = host.lastIndexOf(':');
        if (port != -1 && host.indexOf(':') == port) {
            host = host.substring(0, port);
        }
        if (host.startsWith("*.")) {
            host = host.substring(2);
        }
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        try {
            host = java.net.IDN.toASCII(host, java.net.IDN.ALLOW_UNASSIGNED).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return "";
        }
        // Only keep host names made of letters, digits, hyphens, underscores and dots
        return host.matches("[a-z0-9_.-]+") ? host : "";
    }

    /**
     * Get the list item hosts that can match a domain: itself and its parent subdomain wildcards.
     *
     * @param host The domain.
     * @return The list item hosts to look for.
     */
    static List<String> getCandidates(String host) {
        List<String> candidates = new ArrayList<>();
        candidates.add(host);
        int dot = host.indexOf('.');
        while (dot != -1) {
            String parent = host.substring(dot + 1);
            if (parent.indexOf('.') == -1) {
                break; // Never match a whole top level domain
            }
            candidates.add("*." + parent);
            dot = host.indexOf('.', dot + 1);
        }
        return candidates;
    }

    private void check() {
        String host = normalize(String.valueOf(this.binding.domainEditText.getText()));
        if (!RegexUtils.isValidHostname(host)) {
            this.binding.domainInputLayout.setError(getString(R.string.domain_check_invalid));
            return;
        }
        this.binding.domainInputLayout.setError(null);
        hideKeyboard();
        AppExecutors.getInstance().diskIO().execute(() -> {
            List<HostRuleMatch> rules = this.hostListItemDao.findRules(getCandidates(host));
            HostEntry entry = this.adBlockModel instanceof VpnModel ?
                    ((VpnModel) this.adBlockModel).checkHost(host) :
                    this.hostEntryDao.getEntry(host);
            AppExecutors.getInstance().mainThread().execute(() -> showResult(host, entry, rules));
        });
    }

    private void hideKeyboard() {
        InputMethodManager inputMethodManager = getSystemService(InputMethodManager.class);
        if (inputMethodManager != null) {
            inputMethodManager.hideSoftInputFromWindow(this.binding.domainEditText.getWindowToken(), 0);
        }
    }

    private void showResult(String host, @Nullable HostEntry entry, List<HostRuleMatch> rules) {
        if (isFinishing()) {
            return;
        }
        ListType type = entry == null ? ListType.ALLOWED : entry.getType();
        boolean hasUserRule = false;
        boolean hasAnyActiveRule = false;
        for (HostRuleMatch rule : rules) {
            if (rule.sourceId == USER_SOURCE_ID && host.equals(rule.host)) {
                hasUserRule = true;
            }
            if (rule.enabled && rule.sourceEnabled) {
                hasAnyActiveRule = true;
            }
        }
        // Verdict
        int container;
        int content;
        int icon;
        String title;
        String detail;
        switch (type) {
            case BLOCKED:
                container = com.google.android.material.R.attr.colorErrorContainer;
                content = com.google.android.material.R.attr.colorOnErrorContainer;
                icon = R.drawable.baseline_block_24;
                title = getString(R.string.domain_check_blocked);
                detail = entry != null && !host.equals(entry.getHost()) ?
                        getString(R.string.domain_check_blocked_by_wildcard, entry.getHost()) :
                        getString(R.string.domain_check_blocked_detail);
                break;
            case REDIRECTED:
                container = com.google.android.material.R.attr.colorSecondaryContainer;
                content = com.google.android.material.R.attr.colorOnSecondaryContainer;
                icon = R.drawable.baseline_compare_arrows_24;
                title = getString(R.string.domain_check_redirected);
                detail = getString(R.string.domain_check_redirected_detail, entry.getRedirection());
                break;
            default:
                container = com.google.android.material.R.attr.colorTertiaryContainer;
                content = com.google.android.material.R.attr.colorOnTertiaryContainer;
                icon = R.drawable.baseline_check_24;
                title = getString(R.string.domain_check_allowed);
                detail = getString(hasAnyActiveRule ? R.string.domain_check_allowed_detail :
                        R.string.domain_check_not_listed);
                break;
        }
        int contentColor = color(content);
        this.binding.verdictCardView.setCardBackgroundColor(color(container));
        this.binding.verdictIconView.setImageResource(icon);
        this.binding.verdictIconView.setImageTintList(ColorStateList.valueOf(contentColor));
        this.binding.verdictTitleTextView.setText(title);
        this.binding.verdictTitleTextView.setTextColor(contentColor);
        this.binding.verdictHostTextView.setText(host);
        this.binding.verdictHostTextView.setTextColor(contentColor);
        this.binding.verdictDetailTextView.setText(detail);
        this.binding.verdictDetailTextView.setTextColor(contentColor);
        // Actions
        ListType action = type == ListType.BLOCKED ? ListType.ALLOWED : ListType.BLOCKED;
        this.binding.primaryActionButton.setText(action == ListType.ALLOWED ?
                R.string.domain_check_allow : R.string.domain_check_block);
        this.binding.primaryActionButton.setIconResource(action == ListType.ALLOWED ?
                R.drawable.baseline_check_24 : R.drawable.baseline_block_24);
        this.binding.primaryActionButton.setOnClickListener(v -> addUserRule(host, action));
        this.binding.removeUserRuleButton.setVisibility(hasUserRule ? View.VISIBLE : View.GONE);
        this.binding.removeUserRuleButton.setOnClickListener(v -> removeUserRule(host));
        this.binding.verdictCardView.setVisibility(View.VISIBLE);
        // Rules
        bindRules(rules);
    }

    private void bindRules(List<HostRuleMatch> rules) {
        this.binding.rulesContainer.removeAllViews();
        if (rules.isEmpty()) {
            this.binding.rulesCardView.setVisibility(View.GONE);
            return;
        }
        for (HostRuleMatch rule : rules) {
            StatsItemBinding item = StatsItemBinding.inflate(LayoutInflater.from(this), this.binding.rulesContainer, true);
            item.getRoot().setClickable(false);
            item.statsItemProgress.setVisibility(View.GONE);
            item.statsItemTitleTextView.setText(rule.sourceLabel);
            item.statsItemTitleTextView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            ListType type = rule.getType();
            StringBuilder subtitle = new StringBuilder(getString(typeLabel(type)))
                    .append(" · ").append(rule.host);
            if (type == ListType.REDIRECTED && rule.redirection != null) {
                subtitle.append(" → ").append(rule.redirection);
            }
            if (!rule.enabled || !rule.sourceEnabled) {
                subtitle.append(" · ").append(getString(R.string.domain_check_rule_disabled));
            }
            item.statsItemSubtitleTextView.setText(subtitle);
            item.statsItemSubtitleTextView.setVisibility(View.VISIBLE);
            item.statsItemIconView.setImageResource(typeIcon(type));
            item.statsItemIconView.setImageTintList(ColorStateList.valueOf(
                    color(com.google.android.material.R.attr.colorOnSurfaceVariant)));
            item.statsItemIconView.setScaleType(android.widget.ImageView.ScaleType.CENTER);
            item.statsItemIconView.setVisibility(View.VISIBLE);
            item.getRoot().setAlpha(rule.enabled && rule.sourceEnabled ? 1F : 0.6F);
        }
        this.binding.rulesCardView.setVisibility(View.VISIBLE);
    }

    private static int typeLabel(ListType type) {
        switch (type) {
            case BLOCKED:
                return R.string.domain_check_rule_blocked;
            case REDIRECTED:
                return R.string.domain_check_rule_redirected;
            default:
                return R.string.domain_check_rule_allowed;
        }
    }

    @DrawableRes
    private static int typeIcon(ListType type) {
        switch (type) {
            case BLOCKED:
                return R.drawable.baseline_block_24;
            case REDIRECTED:
                return R.drawable.baseline_compare_arrows_24;
            default:
                return R.drawable.baseline_check_24;
        }
    }

    private void addUserRule(String host, ListType type) {
        HostListItem item = new HostListItem();
        item.setType(type);
        item.setHost(host);
        item.setEnabled(true);
        item.setSourceId(USER_SOURCE_ID);
        AppExecutors.getInstance().diskIO().execute(() -> {
            // Replace any previous user rule of the domain
            this.hostListItemDao.deleteUserFromHost(host);
            this.hostListItemDao.insert(item);
            AppExecutors.getInstance().mainThread().execute(this::onUserRulesChanged);
        });
    }

    private void removeUserRule(String host) {
        AppExecutors.getInstance().diskIO().execute(() -> {
            this.hostListItemDao.deleteUserFromHost(host);
            AppExecutors.getInstance().mainThread().execute(this::onUserRulesChanged);
        });
    }

    private void onUserRulesChanged() {
        // The rules apply once the configuration is applied
        this.applySnackbar.notifyUpdateAvailable();
        check();
    }

    private int color(@AttrRes int attribute) {
        return MaterialColors.getColor(this.binding.getRoot(), attribute);
    }
}
