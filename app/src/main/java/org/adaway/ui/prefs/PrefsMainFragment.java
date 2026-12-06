package org.adaway.ui.prefs;

import android.content.Context;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;

import com.google.android.material.color.DynamicColors;
import androidx.preference.PreferenceFragmentCompat;

import org.adaway.R;
import org.adaway.helper.PreferenceHelper;
import org.adaway.model.adblocking.AdBlockMethod;
import org.adaway.util.log.SentryLog;

import static org.adaway.model.adblocking.AdBlockMethod.ROOT;
import static org.adaway.model.adblocking.AdBlockMethod.VPN;
import static org.adaway.ui.prefs.PrefsActivity.PREFERENCE_NOT_FOUND;
import static org.adaway.util.Constants.PREFS_NAME;

/**
 * This fragment is the preferences main fragment.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class PrefsMainFragment extends M3PreferenceFragment {
    private final androidx.activity.result.ActivityResultLauncher<android.content.Intent> prepareVpnLauncher =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (result.getResultCode() == android.app.Activity.RESULT_OK) {
                            switchMethod(VPN);
                        }
                    });
    /**
     * The dialog shown while switching the ad blocking method, {@code null} if not switching.
     */
    @Nullable
    private androidx.appcompat.app.AlertDialog switchingDialog;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        // Configure preferences
        getPreferenceManager().setSharedPreferencesName(PREFS_NAME);
        addPreferencesFromResource(R.xml.preferences_main);
        // Bind pref actions
        bindThemePrefAction();
        bindAdBlockMethod();
        bindAdBlockMethodChoice();
        bindTelemetryPrefAction();
        bindDiagnosticLog();
    }

    private void bindDiagnosticLog() {
        Preference enabledPref = findPreference(getString(R.string.pref_diagnostic_log_key));
        Preference sharePref = findPreference(getString(R.string.pref_diagnostic_log_share_key));
        assert enabledPref != null && sharePref != null : PREFERENCE_NOT_FOUND;
        android.content.Context context = requireContext().getApplicationContext();
        enabledPref.setOnPreferenceChangeListener((preference, newValue) -> {
            org.adaway.util.log.DiagnosticLog.setEnabled(context, (boolean) newValue);
            return true;
        });
        sharePref.setSummary(getString(R.string.pref_diagnostic_log_share_summary,
                android.text.format.Formatter.formatShortFileSize(context, org.adaway.util.log.DiagnosticLog.getSize(context))));
        sharePref.setOnPreferenceClickListener(preference -> {
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.pref_diagnostic_log_share)
                    .setMessage(R.string.pref_diagnostic_log_share_message)
                    .setPositiveButton(R.string.pref_diagnostic_log_share_button, (dialog, which) -> shareDiagnosticLog())
                    .setNeutralButton(R.string.pref_diagnostic_log_clear, (dialog, which) -> {
                        org.adaway.util.log.DiagnosticLog.clear(context);
                        sharePref.setSummary(getString(R.string.pref_diagnostic_log_share_summary,
                                android.text.format.Formatter.formatShortFileSize(context, 0)));
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return true;
        });
    }

    private void shareDiagnosticLog() {
        android.content.Context context = requireContext().getApplicationContext();
        org.adaway.util.AppExecutors.getInstance().diskIO().execute(() -> {
            android.content.Intent intent;
            try {
                intent = org.adaway.util.log.DiagnosticLog.createShareIntent(context);
            } catch (java.io.IOException e) {
                timber.log.Timber.w(e, "Failed to export the diagnostic log.");
                intent = null;
            }
            android.content.Intent share = intent;
            org.adaway.util.AppExecutors.getInstance().mainThread().execute(() -> {
                if (!isAdded()) {
                    return;
                }
                if (share == null) {
                    android.widget.Toast.makeText(context, R.string.pref_diagnostic_log_empty, android.widget.Toast.LENGTH_LONG).show();
                } else {
                    startActivity(share);
                }
            });
        });
    }

    /**
     * Let the user switch between the root and VPN ad blocking methods.
     */
    private void bindAdBlockMethodChoice() {
        androidx.preference.ListPreference methodPref = findPreference(getString(R.string.pref_ad_block_method_choice_key));
        assert methodPref != null : PREFERENCE_NOT_FOUND;
        methodPref.setEntries(new CharSequence[]{getString(R.string.home_method_root), getString(R.string.home_method_vpn)});
        AdBlockMethod current = PreferenceHelper.getAdBlockMethod(requireContext());
        if (current == ROOT || current == VPN) {
            methodPref.setValue(current.name());
        }
        methodPref.setSummaryProvider(androidx.preference.ListPreference.SimpleSummaryProvider.getInstance());
        methodPref.setOnPreferenceChangeListener((preference, newValue) -> {
            AdBlockMethod target = AdBlockMethod.valueOf((String) newValue);
            if (target == PreferenceHelper.getAdBlockMethod(requireContext())) {
                return false;
            }
            if (target == VPN) {
                android.content.Intent prepareIntent = android.net.VpnService.prepare(requireContext());
                if (prepareIntent != null) {
                    this.prepareVpnLauncher.launch(prepareIntent);
                    return false;
                }
                switchMethod(VPN);
            } else {
                // Root check may block (first root shell): run it in background and show progress
                showSwitchingDialog(ROOT);
                org.adaway.util.AppExecutors.getInstance().diskIO().execute(() -> {
                    com.topjohnwu.superuser.Shell.getShell();
                    boolean rooted = Boolean.TRUE.equals(com.topjohnwu.superuser.Shell.isAppGrantedRoot());
                    org.adaway.util.AppExecutors.getInstance().mainThread().execute(() -> {
                        if (!isAdded()) {
                            return;
                        }
                        if (rooted) {
                            switchMethod(ROOT);
                        } else {
                            dismissSwitchingDialog();
                            new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                                    .setTitle(R.string.welcome_root_missing_title)
                                    .setMessage(R.string.welcome_root_missile_description)
                                    .setPositiveButton(R.string.button_close, null)
                                    .show();
                        }
                    });
                });
            }
            // The value is set once the method is switched
            return false;
        });
    }

    /**
     * Switch the ad blocking method, keeping the ad blocking enabled if it was.
     *
     * @param target The ad blocking method to use.
     */
    private void switchMethod(AdBlockMethod target) {
        showSwitchingDialog(target);
        Context context = requireContext().getApplicationContext();
        org.adaway.AdAwayApplication application = (org.adaway.AdAwayApplication) context;
        org.adaway.util.AppExecutors.getInstance().diskIO().execute(() -> {
            org.adaway.model.adblocking.AdBlockModel previous = application.getAdBlockModel();
            boolean wasApplied = previous.isAppliedNow() || previous.isPaused();
            try {
                previous.resume();
                if (wasApplied) {
                    previous.revert();
                }
            } catch (org.adaway.model.error.HostErrorException e) {
                timber.log.Timber.w(e, "Failed to disable previous ad blocking method.");
            }
            if (previous.getMethod() == ROOT) {
                // Stop the root only services
                org.adaway.util.WebServerUtils.stopWebServer();
                previous.setRecordingLogs(false);
            }
            PreferenceHelper.setAbBlockMethod(context, target);
            org.adaway.model.adblocking.AdBlockModel next = application.getAdBlockModel();
            try {
                if (wasApplied) {
                    next.apply();
                }
            } catch (org.adaway.model.error.HostErrorException e) {
                timber.log.Timber.w(e, "Failed to enable new ad blocking method.");
            }
            org.adaway.util.AppExecutors.getInstance().mainThread().execute(() -> {
                android.widget.Toast.makeText(context, context.getString(R.string.pref_ad_block_method_switched,
                        context.getString(target == ROOT ? R.string.home_method_root : R.string.home_method_vpn)),
                        android.widget.Toast.LENGTH_SHORT).show();
                if (!isAdded()) {
                    return;
                }
                dismissSwitchingDialog();
                // Update the screen in place: recreating it would restore the previous choice
                // of the method preference (not persisted, so saved in the instance state)
                androidx.preference.ListPreference methodPref = findPreference(getString(R.string.pref_ad_block_method_choice_key));
                if (methodPref != null) {
                    methodPref.setValue(target.name());
                }
                bindAdBlockMethod();
            });
        });
    }

    /**
     * Show that the ad blocking method is being switched (it may take a few seconds to build the
     * hosts file or to get a root shell).
     */
    private void showSwitchingDialog(AdBlockMethod target) {
        if (this.switchingDialog != null && this.switchingDialog.isShowing()) {
            return;
        }
        android.view.View content = getLayoutInflater().inflate(R.layout.dialog_progress, null);
        android.widget.TextView textView = content.findViewById(R.id.progressTextView);
        textView.setText(getString(R.string.pref_ad_block_method_switching,
                getString(target == ROOT ? R.string.home_method_root : R.string.home_method_vpn)));
        this.switchingDialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setView(content)
                .setCancelable(false)
                .show();
    }

    private void dismissSwitchingDialog() {
        if (this.switchingDialog != null) {
            this.switchingDialog.dismiss();
            this.switchingDialog = null;
        }
    }

    @Override
    public void onDestroyView() {
        dismissSwitchingDialog();
        super.onDestroyView();
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        PrefsActivity.setAppBarTitle(this, R.string.pref_main_title);
    }

    @Override
    public void onResume() {
        super.onResume();
        PrefsActivity.setAppBarTitle(this, R.string.pref_main_title);
    }

    private void bindThemePrefAction() {
        Preference darkThemePref = findPreference(getString(R.string.pref_dark_theme_mode_key));
        assert darkThemePref != null : PREFERENCE_NOT_FOUND;
        darkThemePref.setOnPreferenceChangeListener((preference, newValue) -> {
            requireActivity().recreate();
            // Allow preference change
            return true;
        });
        Preference dynamicColorsPref = findPreference(getString(R.string.pref_dynamic_colors_key));
        assert dynamicColorsPref != null : PREFERENCE_NOT_FOUND;
        dynamicColorsPref.setVisible(DynamicColors.isDynamicColorAvailable());
        dynamicColorsPref.setOnPreferenceChangeListener((preference, newValue) -> {
            requireActivity().recreate();
            return true;
        });
        bindLanguagePref();
    }

    /**
     * Bind the per-app language, shared with the system App info "Language" setting.
     */
    private void bindLanguagePref() {
        Preference languagePref = findPreference(getString(R.string.pref_language_key));
        assert languagePref != null : PREFERENCE_NOT_FOUND;
        String[] tags = getResources().getStringArray(R.array.app_languages);
        androidx.core.os.LocaleListCompat current = androidx.appcompat.app.AppCompatDelegate.getApplicationLocales();
        String currentTag = current.isEmpty() ? null : current.get(0).toLanguageTag();
        String[] labels = new String[tags.length + 1];
        labels[0] = getString(R.string.pref_language_system);
        int checked = 0;
        for (int i = 0; i < tags.length; i++) {
            java.util.Locale locale = java.util.Locale.forLanguageTag(tags[i]);
            String name = locale.getDisplayName(locale);
            labels[i + 1] = name.isEmpty() ? tags[i] : Character.toUpperCase(name.charAt(0)) + name.substring(1);
            if (currentTag != null && (currentTag.equalsIgnoreCase(tags[i])
                    || (checked == 0 && locale.getLanguage().equals(java.util.Locale.forLanguageTag(currentTag).getLanguage())))) {
                checked = i + 1;
            }
        }
        languagePref.setSummary(labels[checked]);
        int selected = checked;
        languagePref.setOnPreferenceClickListener(preference -> {
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.pref_language)
                    .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                        dialog.dismiss();
                        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(which == 0 ?
                                androidx.core.os.LocaleListCompat.getEmptyLocaleList() :
                                androidx.core.os.LocaleListCompat.forLanguageTags(tags[which - 1]));
                    })
                    .setNegativeButton(R.string.button_cancel, null)
                    .show();
            return true;
        });
    }

    private void bindAdBlockMethod() {
        Preference rootPreference = findPreference(getString(R.string.pref_root_ad_block_method_key));
        assert rootPreference != null : PREFERENCE_NOT_FOUND;
        Preference vpnPreference = findPreference(getString(R.string.pref_vpn_ad_block_method_key));
        assert vpnPreference != null : PREFERENCE_NOT_FOUND;
        AdBlockMethod adBlockMethod = PreferenceHelper.getAdBlockMethod(requireContext());
        rootPreference.setEnabled(adBlockMethod == ROOT);
        vpnPreference.setEnabled(adBlockMethod == VPN);
    }

    private void bindTelemetryPrefAction() {
        Preference enableTelemetryPref = findPreference(getString(R.string.pref_enable_telemetry_key));
        assert enableTelemetryPref != null : PREFERENCE_NOT_FOUND;
        enableTelemetryPref.setOnPreferenceChangeListener((preference, newValue) -> {
            SentryLog.setEnabled(requireActivity().getApplication(), (boolean) newValue);
            return true;
        });
        if (SentryLog.isStub()) {
            enableTelemetryPref.setEnabled(false);
            enableTelemetryPref.setSummary(R.string.pref_enable_telemetry_disabled_summary);
        }
    }
}
