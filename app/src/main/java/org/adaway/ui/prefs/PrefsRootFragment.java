package org.adaway.ui.prefs;

import static android.widget.Toast.LENGTH_SHORT;
import static org.adaway.ui.prefs.PrefsActivity.PREFERENCE_NOT_FOUND;
import static org.adaway.util.Constants.ANDROID_SYSTEM_ETC_HOSTS;
import static org.adaway.util.Constants.PREFS_NAME;

import android.content.Context;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.preference.Preference;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.net.InetAddresses;
import com.topjohnwu.superuser.Shell;

import org.adaway.R;
import org.adaway.helper.PreferenceHelper;
import org.adaway.util.AppExecutors;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;

/**
 * This fragment is the preferences fragment for root ad blocker.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class PrefsRootFragment extends M3PreferenceFragment {
    /**
     * The number of lines shown by the hosts file viewer.
     */
    private static final int HOSTS_PREVIEW_LINES = 500;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        // Configure preferences
        getPreferenceManager().setSharedPreferencesName(PREFS_NAME);
        addPreferencesFromResource(R.xml.preferences_root);
        // Bind pref actions
        bindOpenHostsFile();
        bindRedirection();
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        PrefsActivity.setAppBarTitle(this, R.string.pref_root_title);
    }

    private void bindOpenHostsFile() {
        Preference openHostsFilePreference = findPreference(getString(R.string.pref_open_hosts_key));
        assert openHostsFilePreference != null : PREFERENCE_NOT_FOUND;
        openHostsFilePreference.setOnPreferenceClickListener(this::openHostsFile);
    }

    /**
     * Show the hosts file used by the system, read with the root shell from the global mount
     * namespace (where systemless hosts modules are mounted). Nothing is remounted.
     */
    private boolean openHostsFile(Preference preference) {
        Context context = requireContext();
        AppExecutors executors = AppExecutors.getInstance();
        executors.diskIO().execute(() -> {
            Shell.Result lines = Shell.cmd("wc -l < " + ANDROID_SYSTEM_ETC_HOSTS).exec();
            Shell.Result head = Shell.cmd("head -n " + HOSTS_PREVIEW_LINES + " " + ANDROID_SYSTEM_ETC_HOSTS).exec();
            String count = lines.isSuccess() && !lines.getOut().isEmpty() ? lines.getOut().get(0).trim() : "?";
            String content = String.join("\n", head.getOut());
            executors.mainThread().execute(() -> {
                if (!isAdded()) {
                    return;
                }
                android.widget.TextView textView = new android.widget.TextView(context);
                textView.setText(content);
                textView.setTypeface(android.graphics.Typeface.MONOSPACE);
                textView.setTextIsSelectable(true);
                textView.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
                int padding = (int) (24 * getResources().getDisplayMetrics().density);
                textView.setPadding(padding, padding / 3, padding, 0);
                // Limit the content height so the dialog buttons stay visible
                android.widget.ScrollView scrollView = new android.widget.ScrollView(context);
                scrollView.addView(textView);
                scrollView.setLayoutParams(new android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        (int) (getResources().getDisplayMetrics().heightPixels * 0.5F)));
                android.widget.FrameLayout container = new android.widget.FrameLayout(context);
                container.addView(scrollView);
                new MaterialAlertDialogBuilder(context)
                        .setTitle(ANDROID_SYSTEM_ETC_HOSTS)
                        .setMessage(getString(R.string.pref_root_hosts_lines, count))
                        .setView(container)
                        .setPositiveButton(R.string.button_close, null)
                        .show();
            });
        });
        return true;
    }

    private void bindRedirection() {
        Context context = requireContext();
        boolean ipv6Enabled = PreferenceHelper.getEnableIpv6(context);
        Preference ipv4RedirectionPreference = findPreference(getString(R.string.pref_redirection_ipv4_key));
        assert ipv4RedirectionPreference != null : PREFERENCE_NOT_FOUND;
        ipv4RedirectionPreference.setOnPreferenceChangeListener(
                (preference, newValue) -> validateRedirection(Inet4Address.class, (String) newValue)
        );
        Preference ipv6RedirectionPreference = findPreference(getString(R.string.pref_redirection_ipv6_key));
        assert ipv6RedirectionPreference != null : PREFERENCE_NOT_FOUND;
        ipv6RedirectionPreference.setEnabled(ipv6Enabled);
        ipv6RedirectionPreference.setOnPreferenceChangeListener(
                (preference, newValue) -> validateRedirection(Inet6Address.class, (String) newValue)
        );
    }

    private boolean validateRedirection(Class<? extends InetAddress> addressType, String redirection) {
        boolean valid;
        try {
            InetAddress inetAddress = InetAddresses.forString(redirection);
            valid = addressType.isAssignableFrom(inetAddress.getClass());
        } catch (IllegalArgumentException exception) {
            valid = false;
        }
        if (!valid) {
            Toast.makeText(requireContext(), R.string.pref_redirection_invalid, LENGTH_SHORT).show();
        }
        return valid;
    }
}
