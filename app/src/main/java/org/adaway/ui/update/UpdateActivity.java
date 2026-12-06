package org.adaway.ui.update;

import static android.view.View.GONE;
import static android.view.View.INVISIBLE;
import static android.view.View.VISIBLE;
import static org.adaway.ui.support.SupportActivity.SPONSORSHIP_LINK;
import static org.adaway.ui.support.SupportActivity.SUPPORT_LINK;
import static org.adaway.ui.support.SupportActivity.bindLink;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;

import org.adaway.R;
import org.adaway.databinding.UpdateActityBinding;
import org.adaway.databinding.UpdateVersionItemBinding;
import org.adaway.helper.ThemeHelper;
import org.adaway.model.update.Manifest;

/**
 * This class is the application main activity.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class UpdateActivity extends AppCompatActivity {
    private UpdateActityBinding binding;
    private UpdateViewModel updateViewModel;
    private org.adaway.ui.home.MorphShapeDrawable statusShape;
    private String currentVersion;
    private android.animation.ObjectAnimator checkingAnimator;
    private boolean downloading;
    /**
     * Whether the update download is in progress (the installers can not be changed meanwhile).
     */
    private boolean downloadInProgress;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ThemeHelper.applyTheme(this);
        this.binding = UpdateActityBinding.inflate(getLayoutInflater());
        setContentView(this.binding.getRoot());

        this.updateViewModel = new ViewModelProvider(this).get(UpdateViewModel.class);
        this.binding.updateToolbar.setNavigationOnClickListener(v -> finish());
        this.currentVersion = ((org.adaway.AdAwayApplication) getApplication()).getUpdateModel().getVersionName();
        this.binding.updateVersionTextView.setText(getString(R.string.update_current_version, this.currentVersion));
        this.binding.changelogTextView.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        this.statusShape = new org.adaway.ui.home.MorphShapeDrawable(
                org.adaway.ui.ExpressiveShapes.COOKIE_9, themeColor(androidx.appcompat.R.attr.colorPrimary));
        this.binding.updateShapeView.setImageDrawable(this.statusShape);
        bindListeners();
        bindManifest();
        bindChecking();
        bindProgress();
        bindVersions();
        // Always load the latest releases when opening the screen (not only at app startup)
        if (savedInstanceState == null) {
            this.updateViewModel.checkForUpdate();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Installers may have been installed or purged meanwhile
        this.updateViewModel.refreshDownloads();
    }

    @Override
    protected void onDestroy() {
        if (this.checkingAnimator != null) {
            this.checkingAnimator.cancel();
        }
        super.onDestroy();
    }

    private void bindListeners() {
        this.binding.updateButton.setOnClickListener(this::startUpdate);
        this.binding.checkButton.setOnClickListener(v -> this.updateViewModel.checkForUpdate());
        this.binding.deleteAllInstallersButton.setOnClickListener(v -> deleteInstallers());
        bindLink(this, this.binding.updateDonateButton, SUPPORT_LINK);
        bindLink(this, this.binding.updateSponsorButton, SPONSORSHIP_LINK);
    }

    private void bindManifest() {
        this.updateViewModel.getAppManifest().observe(this, manifest -> render());
    }

    private void bindChecking() {
        this.updateViewModel.isChecking().observe(this, checking -> render());
        this.updateViewModel.hasCheckFailed().observe(this, failed -> {
            if (Boolean.TRUE.equals(failed)) {
                com.google.android.material.snackbar.Snackbar.make(this.binding.getRoot(),
                        R.string.update_check_failed, com.google.android.material.snackbar.Snackbar.LENGTH_LONG).show();
            }
            render();
        });
    }

    private void bindVersions() {
        this.updateViewModel.getReleases().observe(this, releases -> renderVersions());
        this.updateViewModel.getDownloads().observe(this, downloads -> renderVersions());
    }

    /**
     * List the releases and the installers left on the device, by version.
     */
    private void renderVersions() {
        java.util.List<Manifest.Release> releases = this.updateViewModel.getReleases().getValue();
        java.util.List<org.adaway.model.update.ApkDownloads.Download> downloads = this.updateViewModel.getDownloads().getValue();
        if (releases == null) {
            releases = java.util.Collections.emptyList();
        }
        if (downloads == null) {
            downloads = java.util.Collections.emptyList();
        }
        int currentCode = ((org.adaway.AdAwayApplication) getApplication()).getUpdateModel().getVersionCode();
        int latestCode = releases.isEmpty() ? 0 : releases.get(0).versionCode;
        // Group by version, newest first: the releases, the current version and the installers
        java.util.TreeMap<Integer, VersionRow> rows = new java.util.TreeMap<>(java.util.Collections.reverseOrder());
        for (Manifest.Release release : releases) {
            VersionRow row = rows.computeIfAbsent(release.versionCode, code -> new VersionRow(release.version));
            row.release = release;
        }
        rows.computeIfAbsent(currentCode, code -> new VersionRow(this.currentVersion));
        long totalSize = 0;
        for (org.adaway.model.update.ApkDownloads.Download download : downloads) {
            VersionRow row = rows.computeIfAbsent(download.versionCode, code -> new VersionRow(download.version));
            row.downloads.add(download);
            totalSize += download.size;
        }
        // Build the rows
        android.view.ViewGroup container = this.binding.versionsContainer;
        container.removeAllViews();
        for (java.util.Map.Entry<Integer, VersionRow> entry : rows.entrySet()) {
            int code = entry.getKey();
            VersionRow row = entry.getValue();
            UpdateVersionItemBinding item = UpdateVersionItemBinding.inflate(getLayoutInflater(), container, true);
            item.versionNameTextView.setText(row.version);
            java.util.List<String> details = new java.util.ArrayList<>();
            if (code == currentCode) {
                details.add(getString(R.string.update_version_current));
            }
            if (code == latestCode) {
                details.add(getString(R.string.update_version_latest));
            }
            if (row.release != null && row.release.publishedAt > 0) {
                details.add(android.text.format.DateFormat.getMediumDateFormat(this).format(new java.util.Date(row.release.publishedAt)));
            } else if (row.release == null && code != currentCode && !releases.isEmpty()) {
                details.add(getString(R.string.update_version_removed));
            }
            long size = 0;
            java.io.File[] files = new java.io.File[row.downloads.size()];
            for (int i = 0; i < files.length; i++) {
                files[i] = row.downloads.get(i).file;
                size += row.downloads.get(i).size;
            }
            if (files.length > 0) {
                details.add(getString(R.string.update_version_installer, android.text.format.Formatter.formatShortFileSize(this, size)));
                item.versionDeleteButton.setVisibility(VISIBLE);
                item.versionDeleteButton.setOnClickListener(v -> deleteInstallers(files));
                androidx.appcompat.widget.TooltipCompat.setTooltipText(item.versionDeleteButton, getString(R.string.update_version_delete));
                // Only a newer version can be installed over the current one
                item.versionDeleteButton.setEnabled(!this.downloadInProgress);
                if (code > currentCode && !this.downloadInProgress) {
                    java.io.File installer = files[0];
                    item.versionInstallButton.setVisibility(VISIBLE);
                    item.versionInstallButton.setOnClickListener(v -> this.updateViewModel.installDownload(installer));
                }
            }
            item.versionDetailTextView.setText(android.text.TextUtils.join(" · ", details));
        }
        // Summary and delete all action
        if (downloads.isEmpty()) {
            this.binding.versionsSummaryTextView.setText(getString(R.string.update_versions_summary) + "\n" +
                    getString(R.string.update_versions_no_installer));
            this.binding.deleteAllInstallersButton.setVisibility(GONE);
        } else {
            this.binding.versionsSummaryTextView.setText(R.string.update_versions_summary);
            this.binding.deleteAllInstallersButton.setVisibility(this.downloadInProgress ? GONE : VISIBLE);
            this.binding.deleteAllInstallersButton.setText(getString(R.string.update_versions_delete_all,
                    android.text.format.Formatter.formatShortFileSize(this, totalSize)));
        }
    }

    private void deleteInstallers(java.io.File... files) {
        this.updateViewModel.deleteDownloads(files);
        com.google.android.material.snackbar.Snackbar.make(this.binding.getRoot(),
                R.string.update_versions_deleted, com.google.android.material.snackbar.Snackbar.LENGTH_SHORT).show();
    }

    /**
     * A version shown in the versions card.
     */
    private static class VersionRow {
        final String version;
        Manifest.Release release;
        final java.util.List<org.adaway.model.update.ApkDownloads.Download> downloads = new java.util.ArrayList<>();

        VersionRow(String version) {
            this.version = version;
        }
    }

    /**
     * Show the state of the screen: checking, check failed, update available or up to date.
     */
    private void render() {
        Manifest manifest = this.updateViewModel.getAppManifest().getValue();
        boolean checking = Boolean.TRUE.equals(this.updateViewModel.isChecking().getValue());
        boolean failed = Boolean.TRUE.equals(this.updateViewModel.hasCheckFailed().getValue());
        // Re-check button
        this.binding.checkButton.setVisibility(this.downloading ? GONE : VISIBLE);
        this.binding.checkButton.setEnabled(!checking);
        this.binding.checkButton.setText(checking ? R.string.update_checking_button : R.string.update_check_button);
        setCheckingAnimation(checking);
        if (this.downloading) {
            return;
        }
        if (checking) {
            this.binding.headerTextView.setText(R.string.update_checking_header);
            this.binding.updateVersionTextView.setText(getString(R.string.update_current_version, this.currentVersion));
            this.binding.updateButton.setVisibility(GONE);
        } else if (manifest != null && manifest.updateAvailable) {
            // A known update stays installable even if the last check failed
            showUpdate(manifest);
        } else if (failed || manifest == null) {
            // Do not claim to be up to date without a successful check
            this.binding.headerTextView.setText(failed ? R.string.update_check_failed_header : R.string.update_up_to_date_header);
            this.binding.updateVersionTextView.setText(getString(R.string.update_current_version, this.currentVersion));
            this.binding.updateButton.setVisibility(GONE);
        } else {
            markUpToDate(manifest);
        }
    }

    /**
     * Slowly spin the status shape while checking.
     */
    private void setCheckingAnimation(boolean checking) {
        View shape = this.binding.updateShapeView;
        if (checking) {
            if (this.checkingAnimator == null) {
                this.checkingAnimator = android.animation.ObjectAnimator.ofFloat(shape, View.ROTATION, 0f, 360f);
                this.checkingAnimator.setDuration(1600);
                this.checkingAnimator.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                this.checkingAnimator.setInterpolator(new android.view.animation.LinearInterpolator());
            }
            if (!this.checkingAnimator.isStarted()) {
                this.checkingAnimator.start();
            }
        } else if (this.checkingAnimator != null && this.checkingAnimator.isStarted()) {
            this.checkingAnimator.cancel();
            shape.animate().rotation(0).setDuration(300).start();
        }
    }

    private void bindProgress() {
        this.updateViewModel.getDownloadProgress().observe(this, progress -> {
            if (progress == null) {
                // Download failed: allow to retry
                if (this.downloading) {
                    com.google.android.material.snackbar.Snackbar.make(this.binding.getRoot(),
                            R.string.update_download_failed, com.google.android.material.snackbar.Snackbar.LENGTH_LONG).show();
                }
                this.downloading = false;
                this.downloadInProgress = false;
                this.binding.downloadProgressBar.setVisibility(GONE);
                this.binding.progressTextView.setText(null);
                render();
                return;
            }
            this.binding.updateButton.setVisibility(INVISIBLE);
            this.binding.checkButton.setVisibility(GONE);
            this.binding.downloadProgressBar.setVisibility(VISIBLE);
            this.binding.downloadProgressBar.setProgress(progress.getProgress(), true);
            this.binding.progressTextView.setText(progress.format(this));
            if (progress instanceof CompleteDownloadStatus) {
                this.downloadInProgress = false;
                this.updateViewModel.refreshDownloads();
            }
        });
    }

    private void markUpToDate(Manifest manifest) {
        this.binding.headerTextView.setText(R.string.update_up_to_date_header);
        this.binding.updateVersionTextView.setText(getString(R.string.update_current_version, this.currentVersion));
        this.binding.updateButton.setVisibility(GONE);
        this.binding.changelogTextView.setText(MarkdownText.render(manifest.changelog));
        this.statusShape.morphTo(org.adaway.ui.ExpressiveShapes.COOKIE_9,
                themeColor(androidx.appcompat.R.attr.colorPrimary));
    }

    private void showUpdate(Manifest manifest) {
        this.binding.headerTextView.setText(R.string.update_update_available_header);
        this.binding.updateVersionTextView.setText(getString(R.string.update_new_version, manifest.version, this.currentVersion));
        this.binding.updateButton.setVisibility(VISIBLE);
        this.binding.changelogTextView.setText(MarkdownText.render(manifest.changelog));
        this.statusShape.morphTo(org.adaway.ui.ExpressiveShapes.SOFT_BURST,
                themeColor(com.google.android.material.R.attr.colorTertiary));
    }

    private int themeColor(int attr) {
        return com.google.android.material.color.MaterialColors.getColor(this.binding.getRoot(), attr);
    }

    private void startUpdate(View view) {
        this.downloading = true;
        this.downloadInProgress = true;
        renderVersions();
        this.binding.updateButton.setVisibility(INVISIBLE);
        this.binding.checkButton.setVisibility(GONE);
        this.binding.downloadProgressBar.setVisibility(VISIBLE);
        this.updateViewModel.update();
    }
}
