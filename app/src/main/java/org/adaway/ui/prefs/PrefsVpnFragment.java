package org.adaway.ui.prefs;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.Set;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions;
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission;
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult;
import androidx.annotation.NonNull;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.SwitchPreferenceCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.adaway.R;
import org.adaway.helper.BatteryOptimizationHelper;
import org.adaway.vpn.WifiPauseTracker;
import org.adaway.ui.prefs.exclusion.PrefsVpnExcludedAppsActivity;
import org.adaway.vpn.VpnServiceControls;
import org.adaway.vpn.dns.DnsServerMapper;
import org.adaway.vpn.dns.DohClient;

import static android.Manifest.permission.ACCESS_BACKGROUND_LOCATION;
import static android.Manifest.permission.ACCESS_COARSE_LOCATION;
import static android.Manifest.permission.ACCESS_FINE_LOCATION;
import static org.adaway.ui.prefs.PrefsActivity.PREFERENCE_NOT_FOUND;
import static org.adaway.util.Constants.PREFS_NAME;

/**
 * This fragment is the preferences fragment for VPN ad blocker.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class PrefsVpnFragment extends M3PreferenceFragment {
    private ActivityResultLauncher<Intent> startActivityLauncher;
    private ActivityResultLauncher<String[]> locationPermissionLauncher;
    private ActivityResultLauncher<String> backgroundLocationPermissionLauncher;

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
        bindBackground();
        bindWifiPause();
    }

    @Override
    public void onResume() {
        super.onResume();
        // The user may have changed the battery or location settings meanwhile
        updateBatterySummary();
        updateWifiPauseSummary();
    }

    private void bindBackground() {
        Preference batteryPreference = findPreference(getString(R.string.pref_battery_optimization_key));
        Preference restrictionsPreference = findPreference(getString(R.string.pref_background_restrictions_key));
        assert batteryPreference != null && restrictionsPreference != null : PREFERENCE_NOT_FOUND;
        batteryPreference.setOnPreferenceClickListener(preference -> {
            if (BatteryOptimizationHelper.isIgnoringBatteryOptimizations(requireContext())) {
                BatteryOptimizationHelper.openAppDetails(requireContext());
            } else {
                BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(requireContext());
            }
            return true;
        });
        restrictionsPreference.setOnPreferenceClickListener(preference -> {
            BatteryOptimizationHelper.openAppDetails(requireContext());
            return true;
        });
    }

    private void updateBatterySummary() {
        Preference batteryPreference = findPreference(getString(R.string.pref_battery_optimization_key));
        if (batteryPreference != null) {
            batteryPreference.setSummary(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(requireContext()) ?
                    R.string.pref_battery_optimization_off : R.string.pref_battery_optimization_on);
        }
    }

    private void bindWifiPause() {
        this.locationPermissionLauncher = registerForActivityResult(new RequestMultiplePermissions(), result -> {
            if (WifiPauseTracker.hasPermission(requireContext()) && needsBackgroundLocation()) {
                askBackgroundLocation();
            }
            updateWifiPauseSummary();
            postRestartVpn();
        });
        this.backgroundLocationPermissionLauncher = registerForActivityResult(new RequestPermission(), granted -> {
            updateWifiPauseSummary();
            postRestartVpn();
        });
        SwitchPreferenceCompat enabledPreference = findPreference(getString(R.string.pref_vpn_wifi_pause_key));
        EditTextPreference ssidsPreference = findPreference(getString(R.string.pref_vpn_wifi_pause_ssids_key));
        Preference addPreference = findPreference(getString(R.string.pref_vpn_wifi_pause_add_key));
        assert enabledPreference != null && ssidsPreference != null && addPreference != null : PREFERENCE_NOT_FOUND;
        enabledPreference.setOnPreferenceChangeListener((preference, newValue) -> {
            if ((boolean) newValue) {
                requestLocationIfNeeded();
            }
            new Handler(Looper.getMainLooper()).post(this::updateWifiPauseSummary);
            postRestartVpn();
            return true;
        });
        ssidsPreference.setSummaryProvider(preference -> {
            Set<String> ssids = WifiPauseTracker.parseSsids(((EditTextPreference) preference).getText());
            return ssids.isEmpty() ? getString(R.string.pref_vpn_wifi_pause_ssids_none) : String.join(", ", ssids);
        });
        ssidsPreference.setOnPreferenceChangeListener((preference, newValue) -> {
            postRestartVpn();
            return true;
        });
        addPreference.setOnPreferenceClickListener(preference -> {
            if (!WifiPauseTracker.hasPermission(requireContext())) {
                requestLocationIfNeeded();
                return true;
            }
            String ssid = WifiPauseTracker.getCurrentSsid(requireContext());
            if (ssid == null) {
                showError(getString(R.string.pref_vpn_wifi_pause_add_failed));
                return true;
            }
            Set<String> ssids = WifiPauseTracker.parseSsids(ssidsPreference.getText());
            ssids.add(ssid);
            ssidsPreference.setText(String.join(", ", ssids));
            Toast.makeText(requireContext(), getString(R.string.pref_vpn_wifi_pause_added, ssid), Toast.LENGTH_SHORT).show();
            postRestartVpn();
            return true;
        });
    }

    private boolean needsBackgroundLocation() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && requireContext()
                .checkSelfPermission(ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED;
    }

    private void requestLocationIfNeeded() {
        if (!WifiPauseTracker.hasPermission(requireContext())) {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.pref_vpn_wifi_pause_permission_title)
                    .setMessage(R.string.pref_vpn_wifi_pause_permission_message)
                    .setPositiveButton(R.string.pref_vpn_wifi_pause_permission_continue, (dialog, which) ->
                            this.locationPermissionLauncher.launch(new String[]{ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION}))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        } else if (needsBackgroundLocation()) {
            askBackgroundLocation();
        }
    }

    private void askBackgroundLocation() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.pref_vpn_wifi_pause_background_title)
                .setMessage(R.string.pref_vpn_wifi_pause_background_message)
                .setPositiveButton(R.string.pref_vpn_wifi_pause_permission_continue, (dialog, which) ->
                        this.backgroundLocationPermissionLauncher.launch(ACCESS_BACKGROUND_LOCATION))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void updateWifiPauseSummary() {
        SwitchPreferenceCompat enabledPreference = findPreference(getString(R.string.pref_vpn_wifi_pause_key));
        if (enabledPreference == null) {
            return;
        }
        Context context = requireContext();
        int summary;
        if (!enabledPreference.isChecked()) {
            summary = R.string.pref_vpn_wifi_pause_summary;
        } else if (!WifiPauseTracker.hasPermission(context)) {
            summary = R.string.pref_vpn_wifi_pause_missing_permission;
        } else if (needsBackgroundLocation()) {
            summary = R.string.pref_vpn_wifi_pause_missing_background;
        } else if (!isLocationEnabled(context)) {
            summary = R.string.pref_vpn_wifi_pause_location_off;
        } else {
            summary = R.string.pref_vpn_wifi_pause_summary;
        }
        enabledPreference.setSummary(summary);
    }

    private static boolean isLocationEnabled(Context context) {
        LocationManager locationManager = context.getSystemService(LocationManager.class);
        return locationManager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P || locationManager.isLocationEnabled();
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
