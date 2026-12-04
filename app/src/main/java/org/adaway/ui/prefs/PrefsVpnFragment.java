package org.adaway.ui.prefs;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult;
import androidx.annotation.NonNull;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import org.adaway.R;
import org.adaway.ui.prefs.exclusion.PrefsVpnExcludedAppsActivity;
import org.adaway.vpn.VpnServiceControls;
import org.adaway.vpn.dns.DnsServerMapper;
import org.adaway.vpn.dns.DohClient;

import static org.adaway.ui.prefs.PrefsActivity.PREFERENCE_NOT_FOUND;
import static org.adaway.util.Constants.PREFS_NAME;

/**
 * This fragment is the preferences fragment for VPN ad blocker.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class PrefsVpnFragment extends PreferenceFragmentCompat {
    private ActivityResultLauncher<Intent> startActivityLauncher;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        // Configure preferences
        getPreferenceManager().setSharedPreferencesName(PREFS_NAME);
        addPreferencesFromResource(R.xml.preferences_vpn);
        // Register for activity
        registerForStartActivity();
        // Bind pref actions
        bindExcludedSystemApps();
        bindExcludedUserApps();
        bindUpstreamDns();
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        PrefsActivity.setAppBarTitle(this, R.string.pref_vpn_title);
    }

    private void registerForStartActivity() {
        this.startActivityLauncher = registerForActivityResult(
                new StartActivityForResult(),
                result -> restartVpn()
        );
    }

    private void bindExcludedSystemApps() {
        ListPreference excludeUserAppsPreferences = findPreference(getString(R.string.pref_vpn_excluded_system_apps_key));
        assert excludeUserAppsPreferences != null : PREFERENCE_NOT_FOUND;
        excludeUserAppsPreferences.setOnPreferenceChangeListener((preference, newValue) -> {
            restartVpn();
            return true;
        });
    }

    private void bindExcludedUserApps() {
        Context context = requireContext();
        Preference excludeUserAppsPreferences = findPreference(getString(R.string.pref_vpn_excluded_user_apps_key));
        assert excludeUserAppsPreferences != null : PREFERENCE_NOT_FOUND;
        excludeUserAppsPreferences.setOnPreferenceClickListener(preference -> {
            Intent intent = new Intent(context, PrefsVpnExcludedAppsActivity.class);
            this.startActivityLauncher.launch(intent);
            return true;
        });
    }

    private void bindUpstreamDns() {
        ListPreference modePreference = findPreference(getString(R.string.pref_vpn_dns_mode_key));
        EditTextPreference customDnsPreference = findPreference(getString(R.string.pref_vpn_custom_dns_key));
        EditTextPreference dohUrlPreference = findPreference(getString(R.string.pref_vpn_doh_url_key));
        assert modePreference != null && customDnsPreference != null && dohUrlPreference != null : PREFERENCE_NOT_FOUND;
        updateUpstreamDnsVisibility(modePreference.getValue(), customDnsPreference, dohUrlPreference);
        modePreference.setOnPreferenceChangeListener((preference, newValue) -> {
            updateUpstreamDnsVisibility((String) newValue, customDnsPreference, dohUrlPreference);
            postRestartVpn();
            return true;
        });
        customDnsPreference.setOnPreferenceChangeListener((preference, newValue) -> {
            try {
                if (DnsServerMapper.parseDnsServers((String) newValue).isEmpty()) {
                    throw new IllegalArgumentException((String) newValue);
                }
            } catch (IllegalArgumentException e) {
                showError(getString(R.string.pref_vpn_custom_dns_invalid, e.getMessage()));
                return false;
            }
            postRestartVpn();
            return true;
        });
        dohUrlPreference.setOnPreferenceChangeListener((preference, newValue) -> {
            if (DohClient.parseUrl((String) newValue) == null) {
                showError(getString(R.string.pref_vpn_doh_url_invalid));
                return false;
            }
            postRestartVpn();
            return true;
        });
    }

    private static void updateUpstreamDnsVisibility(String mode, Preference customDns, Preference dohUrl) {
        customDns.setVisible("custom".equals(mode));
        dohUrl.setVisible("doh".equals(mode));
    }

    private void showError(String message) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
    }

    /**
     * Restart the VPN once the changed preference is saved.
     */
    private void postRestartVpn() {
        Context context = requireContext().getApplicationContext();
        new Handler(Looper.getMainLooper()).post(() -> VpnServiceControls.restart(context));
    }

    private void restartVpn() {
        postRestartVpn();
    }
}
