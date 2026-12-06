package org.adaway.ui.home;

import static org.adaway.model.adblocking.AdBlockMethod.UNDEFINED;
import static org.adaway.model.adblocking.AdBlockMethod.VPN;
import static org.adaway.ui.Animations.removeView;
import static org.adaway.ui.Animations.showView;
import static org.adaway.ui.lists.ListsActivity.ALLOWED_HOSTS_TAB;
import static org.adaway.ui.lists.ListsActivity.BLOCKED_HOSTS_TAB;
import static org.adaway.ui.lists.ListsActivity.REDIRECTED_HOSTS_TAB;
import static org.adaway.ui.lists.ListsActivity.TAB;

import android.content.Intent;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.graphics.Typeface;
import android.net.Uri;
import android.net.VpnService;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult;
import androidx.annotation.IdRes;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Transformations;
import androidx.lifecycle.ViewModelProvider;

import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import android.provider.Settings;
import org.adaway.util.PrivateDnsUtils;

import org.adaway.R;
import org.adaway.databinding.HomeActivityBinding;
import org.adaway.databinding.HomeContentBinding;
import org.adaway.helper.NotificationHelper;
import org.adaway.helper.PreferenceHelper;
import org.adaway.helper.ThemeHelper;
import org.adaway.model.adblocking.AdBlockMethod;
import org.adaway.model.error.HostError;
import org.adaway.ui.help.HelpActivity;
import org.adaway.ui.hosts.HostsSourcesActivity;
import org.adaway.ui.lists.ListsActivity;
import org.adaway.ui.log.LogActivity;
import org.adaway.ui.prefs.PrefsActivity;
import org.adaway.ui.support.SupportActivity;
import org.adaway.ui.update.UpdateActivity;
import org.adaway.ui.welcome.WelcomeActivity;

import java.util.Date;

import androidx.graphics.shapes.RoundedPolygon;
import kotlin.jvm.functions.Function1;
import timber.log.Timber;

/**
 * This class is the application main activity.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class HomeActivity extends AppCompatActivity {
    /**
     * The project link.
     */
    private static final String PROJECT_LINK = "https://github.com/20032773/adaway-a17";

    private HomeActivityBinding binding;
    private OnBackPressedCallback onBackPressedCallback;
    private boolean privateDnsWarned;
    private final Handler statusHandler = new Handler(Looper.getMainLooper());
    /**
     * The task refreshing the status subtitle every second (pause countdown or VPN running time),
     * {@code null} if none. It only runs while the screen is visible.
     */
    @Nullable
    private Runnable statusTicker;
    private MorphShapeDrawable statusShape;
    private boolean dynamicColors;
    private AdBlockMethod adBlockMethod;
    private HomeViewModel homeViewModel;
    private ActivityResultLauncher<Intent> prepareVpnLauncher;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ThemeHelper.applyTheme(this);
        NotificationHelper.clearUpdateNotifications(this);
        Timber.i("Starting main activity");
        this.dynamicColors = PreferenceHelper.getDynamicColors(this);
        this.adBlockMethod = PreferenceHelper.getAdBlockMethod(this);
        this.binding = HomeActivityBinding.inflate(getLayoutInflater());
        setContentView(this.binding.getRoot());

        this.homeViewModel = new ViewModelProvider(this).get(HomeViewModel.class);
        this.homeViewModel.isAdBlocked().observe(this, adBlocked -> updateStatus());
        this.homeViewModel.getPausedUntil().observe(this, pausedUntil -> updateStatus());
        this.homeViewModel.getError().observe(this, this::notifyError);

        applyActionBar();
        bindAppVersion();
        bindHostCounter();
        bindSourceCounter();
        bindPending();
        bindState();
        bindClickListeners();
        setUpBottomDrawer();
        bindFab();

        this.binding.navigationView.setNavigationItemSelectedListener(item -> {
            this.binding.drawerLayout.closeDrawer(GravityCompat.START);
            showFragment(item.getItemId());
            // Home stays the selected destination
            return false;
        });

        this.prepareVpnLauncher = registerForActivityResult(new StartActivityForResult(), result -> {

        });

        if (savedInstanceState == null) {
            checkUpdateAtStartup();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Apply a color scheme change made in the preferences
        if (this.dynamicColors != PreferenceHelper.getDynamicColors(this)) {
            recreate();
            return;
        }
        // The ad blocking method changed: restart with a new view model bound to the new model
        if (this.adBlockMethod != UNDEFINED && this.adBlockMethod != PreferenceHelper.getAdBlockMethod(this)) {
            finish();
            startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION));
            return;
        }
        checkFirstStep();
        checkPrivateDns();
    }

    /**
     * Warn once per screen when strict Private DNS bypasses the VPN based ad blocker.
     */
    private void checkPrivateDns() {
        if (this.privateDnsWarned || PreferenceHelper.getAdBlockMethod(this) != AdBlockMethod.VPN) {
            return;
        }
        String server = PrivateDnsUtils.getStrictModeServer(this);
        if (server == null) {
            return;
        }
        this.privateDnsWarned = true;
        new MaterialAlertDialogBuilder(this)
                .setIcon(android.R.drawable.ic_dialog_alert)
                .setTitle(R.string.private_dns_warning_title)
                .setMessage(getString(R.string.private_dns_warning_message, server))
                .setPositiveButton(R.string.private_dns_warning_open_settings, (dialog, id) -> {
                    dialog.dismiss();
                    startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
                })
                .setNegativeButton(R.string.button_close, (dialog, id) -> dialog.dismiss())
                .create()
                .show();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        return showFragment(item.getItemId());
    }

    private void checkFirstStep() {
        AdBlockMethod adBlockMethod = PreferenceHelper.getAdBlockMethod(this);
        Intent prepareIntent;
        if (adBlockMethod == UNDEFINED) {
            // Start welcome activity
            startActivity(new Intent(this, WelcomeActivity.class));
            finish();
        } else if (adBlockMethod == VPN && (prepareIntent = VpnService.prepare(this)) != null) {
            // Prepare VPN
            this.prepareVpnLauncher.launch(prepareIntent);
        }
    }

    private void checkUpdateAtStartup() {
        boolean checkAppUpdateAtStartup = PreferenceHelper.getUpdateCheckAppStartup(this);
        if (checkAppUpdateAtStartup) {
            this.homeViewModel.checkForAppUpdate();
        }
        boolean checkUpdateAtStartup = PreferenceHelper.getUpdateCheck(this);
        if (checkUpdateAtStartup) {
            this.homeViewModel.update();
        }
    }

    private void applyActionBar() {
        // The toolbar handles its own menu (update hosts, show DNS log)
        this.binding.bar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_update) {
                this.homeViewModel.sync();
                return true;
            } else if (item.getItemId() == R.id.action_show_log) {
                startDnsLogActivity(this.binding.bar);
                return true;
            }
            return false;
        });
    }

    private void bindAppVersion() {
        TextView versionTextView = this.binding.content.versionTextView;
        versionTextView.setText(this.homeViewModel.getVersionName());
        versionTextView.setOnClickListener(this::showUpdate);

        this.homeViewModel.getAppManifest().observe(
                this,
                manifest -> {
                    if (manifest.updateAvailable) {
                        versionTextView.setTypeface(versionTextView.getTypeface(), Typeface.BOLD);
                        versionTextView.setText(R.string.update_available);
                    }
                }
        );
    }

    private void bindHostCounter() {
        Function1<Integer, CharSequence> stringMapper = count -> Integer.toString(count);

        TextView blockedHostCountTextView = this.binding.content.blockedHostCounterTextView;
        LiveData<Integer> blockedHostCount = this.homeViewModel.getBlockedHostCount();
        Transformations.map(blockedHostCount, stringMapper).observe(this, blockedHostCountTextView::setText);

        TextView allowedHostCountTextView = this.binding.content.allowedHostCounterTextView;
        LiveData<Integer> allowedHostCount = this.homeViewModel.getAllowedHostCount();
        Transformations.map(allowedHostCount, stringMapper).observe(this, allowedHostCountTextView::setText);

        TextView redirectHostCountTextView = this.binding.content.redirectHostCounterTextView;
        LiveData<Integer> redirectHostCount = this.homeViewModel.getRedirectHostCount();
        Transformations.map(redirectHostCount, stringMapper).observe(this, redirectHostCountTextView::setText);
    }

    private void bindSourceCounter() {
        Resources resources = getResources();

        TextView upToDateSourcesTextView = this.binding.content.upToDateSourcesTextView;
        LiveData<Integer> upToDateSourceCount = this.homeViewModel.getUpToDateSourceCount();
        upToDateSourceCount.observe(this, count ->
                upToDateSourcesTextView.setText(resources.getQuantityString(R.plurals.up_to_date_source_label, count, count))
        );

        TextView outdatedSourcesTextView = this.binding.content.outdatedSourcesTextView;
        LiveData<Integer> outdatedSourceCount = this.homeViewModel.getOutdatedSourceCount();
        outdatedSourceCount.observe(this, count ->
                outdatedSourcesTextView.setText(resources.getQuantityString(R.plurals.outdated_source_label, count, count))
        );
    }

    private void bindPending() {
        this.homeViewModel.getPending().observe(this, pending -> {
            if (pending) {
                showView(this.binding.content.sourcesProgressBar);
                showView(this.binding.content.stateTextView);
            } else {
                removeView(this.binding.content.sourcesProgressBar);
            }
        });
    }

    private void bindState() {
        this.homeViewModel.getState().observe(this, text -> {
            this.binding.content.stateTextView.setText(text);
            if (text.isEmpty()) {
                removeView(this.binding.content.stateTextView);
            } else {
                showView(this.binding.content.stateTextView);
            }
        });
    }

    private void bindClickListeners() {
        this.binding.content.blockedHostCardView.setOnClickListener(v -> startHostListActivity(BLOCKED_HOSTS_TAB));
        this.binding.content.allowedHostCardView.setOnClickListener(v -> startHostListActivity(ALLOWED_HOSTS_TAB));
        this.binding.content.redirectHostCardView.setOnClickListener(v -> startHostListActivity(REDIRECTED_HOSTS_TAB));
        this.binding.content.sourcesCardView.setOnClickListener(this::startHostsSourcesActivity);
        this.binding.content.checkForUpdateImageView.setOnClickListener(v -> this.homeViewModel.update());
        this.binding.content.updateImageView.setOnClickListener(v -> this.homeViewModel.sync());
        this.binding.content.logCardView.setOnClickListener(this::startDnsLogActivity);
        this.binding.content.helpCardView.setOnClickListener(this::startHelpActivity);
        this.binding.content.supportCardView.setOnClickListener(this::showSupportActivity);
    }

    private void setUpBottomDrawer() {
        DrawerLayout drawerLayout = this.binding.drawerLayout;
        // Close the navigation drawer on back
        this.onBackPressedCallback = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                drawerLayout.closeDrawer(GravityCompat.START);
            }
        };
        getOnBackPressedDispatcher().addCallback(this.onBackPressedCallback);
        drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerOpened(View drawerView) {
                HomeActivity.this.onBackPressedCallback.setEnabled(true);
            }

            @Override
            public void onDrawerClosed(View drawerView) {
                HomeActivity.this.onBackPressedCallback.setEnabled(false);
            }
        });
        this.binding.bar.setNavigationOnClickListener(v -> drawerLayout.openDrawer(GravityCompat.START));
        // Drawer header: expressive badge and version
        View header = this.binding.navigationView.getHeaderView(0);
        android.widget.ImageView headerShape = header.findViewById(R.id.drawerShapeView);
        headerShape.setImageDrawable(new MorphShapeDrawable(org.adaway.ui.ExpressiveShapes.COOKIE_9,
                MaterialColors.getColor(headerShape, androidx.appcompat.R.attr.colorPrimary)));
        TextView headerVersion = header.findViewById(R.id.drawerVersionTextView);
        headerVersion.setText(this.homeViewModel.getVersionName());
    }

    private void bindFab() {
        this.binding.content.toggleButton.setOnClickListener(v -> this.homeViewModel.toggleAdBlocking());
        this.binding.content.pauseButton.setOnClickListener(v -> this.homeViewModel.togglePause());
    }

    @Override
    protected void onStart() {
        super.onStart();
        // The VPN may have been killed with the process by a battery manager, without any callback
        if (PreferenceHelper.getAdBlockMethod(this) == VPN) {
            org.adaway.vpn.VpnServiceControls.restartIfKilled(this);
        }
        if (this.statusTicker != null) {
            this.statusHandler.removeCallbacks(this.statusTicker);
            this.statusHandler.post(this.statusTicker);
        }
    }

    @Override
    protected void onStop() {
        // Do not refresh the status while not visible
        this.statusHandler.removeCallbacksAndMessages(null);
        super.onStop();
    }

    private boolean showFragment(@IdRes int actionId) {
        if (actionId == R.id.drawer_home) {
            return true;
        } else if (actionId == R.id.drawer_hosts_sources) {
            startHostsSourcesActivity(this.binding.navigationView);
        } else if (actionId == R.id.drawer_lists) {
            startHostListActivity(BLOCKED_HOSTS_TAB);
        } else if (actionId == R.id.drawer_dns_log) {
            startDnsLogActivity(this.binding.navigationView);
        } else if (actionId == R.id.drawer_stats) {
            startActivity(new Intent(this, org.adaway.ui.stats.StatsActivity.class));
        } else if (actionId == R.id.drawer_domain_check) {
            startActivity(new Intent(this, org.adaway.ui.check.DomainCheckActivity.class));
        } else if (actionId == R.id.drawer_preferences) {
            startPrefsActivity();
        } else if (actionId == R.id.drawer_update) {
            showUpdate(this.binding.navigationView);
        } else if (actionId == R.id.drawer_help) {
            startHelpActivity(this.binding.navigationView);
        } else if (actionId == R.id.drawer_support) {
            showSupportActivity(this.binding.navigationView);
        } else if (actionId == R.id.drawer_github_project) {
            showProjectPage();
        } else {
            return false;
        }
        return true;
    }

    /**
     * Start hosts lists activity.
     *
     * @param tab The tab to show.
     */
    private void startHostListActivity(int tab) {
        Intent intent = new Intent(this, ListsActivity.class);
        intent.putExtra(TAB, tab);
        startActivity(intent);
    }

    /**
     * Start hosts source activity.
     *
     * @param view The event source view.
     */
    private void startHostsSourcesActivity(View view) {
        startActivity(new Intent(this, HostsSourcesActivity.class));
    }

    /**
     * Start help activity.
     *
     * @param view The source event view.
     */
    private void startHelpActivity(View view) {
        startActivity(new Intent(this, HelpActivity.class));
    }

    /**
     * Show development project page.
     */
    private void showProjectPage() {
        // Show development page
        Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(PROJECT_LINK));
        startActivity(browserIntent);
    }

    /**
     * Show support activity.
     *
     * @param view The source event view.
     */
    private void showSupportActivity(View view) {
        startActivity(new Intent(this, SupportActivity.class));
    }

    /**
     * Start preferences activity.
     */
    private void startPrefsActivity() {
        startActivity(new Intent(this, PrefsActivity.class));
    }

    /**
     * Start DNS log activity.
     *
     * @param view The source event view.
     */
    private void startDnsLogActivity(View view) {
        startActivity(new Intent(this, LogActivity.class));
    }

    /**
     * Update the hero status card from the ad blocking and pause states.
     */
    private void updateStatus() {
        boolean adBlocked = Boolean.TRUE.equals(this.homeViewModel.isAdBlocked().getValue());
        Long pausedUntilValue = this.homeViewModel.getPausedUntil().getValue();
        long pausedUntil = pausedUntilValue == null ? 0 : pausedUntilValue;
        boolean paused = pausedUntil > System.currentTimeMillis();
        HomeContentBinding content = this.binding.content;
        // Pick the tones and the expressive shape of the state
        int containerAttr;
        int onContainerAttr;
        RoundedPolygon shape;
        String title;
        if (paused) {
            containerAttr = com.google.android.material.R.attr.colorTertiaryContainer;
            onContainerAttr = com.google.android.material.R.attr.colorOnTertiaryContainer;
            shape = org.adaway.ui.ExpressiveShapes.SOFT_BURST;
            title = getString(R.string.home_status_paused_title);
        } else if (adBlocked) {
            containerAttr = com.google.android.material.R.attr.colorPrimaryContainer;
            onContainerAttr = com.google.android.material.R.attr.colorOnPrimaryContainer;
            shape = org.adaway.ui.ExpressiveShapes.COOKIE_9;
            title = getString(R.string.home_status_on);
        } else {
            containerAttr = com.google.android.material.R.attr.colorSurfaceContainerHighest;
            onContainerAttr = com.google.android.material.R.attr.colorOnSurface;
            shape = org.adaway.ui.ExpressiveShapes.CIRCLE;
            title = getString(R.string.home_status_off);
        }
        int containerColor = MaterialColors.getColor(content.statusCardView, containerAttr);
        int onContainerColor = MaterialColors.getColor(content.statusCardView, onContainerAttr);
        int shapeColor = MaterialColors.getColor(content.statusCardView, paused ?
                com.google.android.material.R.attr.colorTertiary :
                adBlocked ? androidx.appcompat.R.attr.colorPrimary : com.google.android.material.R.attr.colorOutline);
        content.statusCardView.setCardBackgroundColor(containerColor);
        content.statusTitleTextView.setText(title);
        content.statusTitleTextView.setTextColor(onContainerColor);
        content.statusSubtitleTextView.setTextColor(onContainerColor);
        content.statusSubtitleTextView.setText(getMethodLabel());
        // Pause countdown or VPN running time, refreshed every second while visible
        this.statusHandler.removeCallbacksAndMessages(null);
        this.statusTicker = null;
        long vpnStartedAt = PreferenceHelper.getAdBlockMethod(this) == VPN ?
                PreferenceHelper.getVpnStartedAt(this) : 0;
        if (paused) {
            content.pauseProgressIndicator.setVisibility(View.VISIBLE);
            this.statusTicker = new Runnable() {
                @Override
                public void run() {
                    long remaining = pausedUntil - System.currentTimeMillis();
                    if (remaining <= 0) {
                        updateStatus();
                        return;
                    }
                    long seconds = (remaining + 999) / 1000;
                    String countdown = String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
                    content.statusSubtitleTextView.setText(getString(R.string.home_status_paused_remaining,
                            countdown, DateFormat.getTimeFormat(HomeActivity.this).format(new Date(pausedUntil))));
                    content.pauseProgressIndicator.setProgressCompat(
                            (int) (1000 * remaining / org.adaway.model.adblocking.AdBlockModel.PAUSE_DURATION_MS), false);
                    HomeActivity.this.statusHandler.postDelayed(this, remaining % 1000 + 10);
                }
            };
        } else {
            content.pauseProgressIndicator.setVisibility(View.GONE);
            if (adBlocked && vpnStartedAt > 0) {
                String method = getMethodLabel();
                this.statusTicker = new Runnable() {
                    @Override
                    public void run() {
                        long elapsed = Math.max(0, System.currentTimeMillis() - vpnStartedAt);
                        content.statusSubtitleTextView.setText(getString(R.string.home_status_running_for,
                                method, android.text.format.DateUtils.formatElapsedTime(elapsed / 1000)));
                        HomeActivity.this.statusHandler.postDelayed(this, 1000 - elapsed % 1000 + 10);
                    }
                };
            }
        }
        if (this.statusTicker != null && getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
            this.statusHandler.post(this.statusTicker);
        }
        // Morph the badge into the shape of the new state, with a small spring-like spin
        if (this.statusShape == null) {
            this.statusShape = new MorphShapeDrawable(shape, shapeColor);
            content.statusShapeView.setImageDrawable(this.statusShape);
        } else {
            this.statusShape.morphTo(shape, shapeColor);
            content.statusShapeView.animate().cancel();
            content.statusShapeView.setRotation(-45);
            content.statusShapeView.animate()
                    .rotation(0)
                    .setDuration(600)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.5f))
                    .start();
        }
        content.logoImageView.setColorFilter(MaterialColors.getColor(content.statusCardView,
                paused ? com.google.android.material.R.attr.colorOnTertiary :
                        adBlocked ? com.google.android.material.R.attr.colorOnPrimary :
                                com.google.android.material.R.attr.colorSurface));
        // Buttons
        content.toggleButton.setText(adBlocked || paused ? R.string.home_button_disable : R.string.home_button_enable);
        content.toggleButton.setIconResource(R.drawable.ic_power_24dp);
        content.pauseButton.setText(paused ? R.string.home_button_resume : R.string.home_button_pause);
        content.pauseButton.setEnabled(adBlocked || paused);
    }

    private String getMethodLabel() {
        AdBlockMethod method = PreferenceHelper.getAdBlockMethod(this);
        if (method == VPN) {
            return getString(R.string.home_method_vpn);
        } else if (method == AdBlockMethod.ROOT) {
            return getString(R.string.home_method_root);
        }
        return getString(R.string.home_method_none);
    }

    private void notifyError(HostError error) {
        removeView(this.binding.content.stateTextView);
        if (error == null) {
            return;
        }

        String message = getString(error.getDetailsKey()) + "\n\n" + getString(R.string.error_dialog_help);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setIcon(android.R.drawable.ic_dialog_alert)
                .setTitle(error.getMessageKey())
                .setMessage(message)
                .setNegativeButton(R.string.button_help, (dialog, id) -> {
                    dialog.dismiss();
                    startActivity(new Intent(this, HelpActivity.class));
                });
        if (error == HostError.DOWNLOAD_FAILED || error == HostError.NO_CONNECTION) {
            // A source download often only timed out: offer to try again right from the dialog
            builder.setPositiveButton(R.string.welcome_sync_retry_logo, (dialog, id) -> {
                dialog.dismiss();
                this.homeViewModel.sync();
            }).setNeutralButton(R.string.button_close, (dialog, id) -> dialog.dismiss());
        } else {
            builder.setPositiveButton(R.string.button_close, (dialog, id) -> dialog.dismiss());
        }
        builder.create().show();
    }

    private void showUpdate(View view) {
        Intent intent = new Intent(this, UpdateActivity.class);
        startActivity(intent);
    }
}
