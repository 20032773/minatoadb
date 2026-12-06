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
        // Always load the latest releases when opening the screen (not only at app startup)
        if (savedInstanceState == null) {
            this.updateViewModel.checkForUpdate();
        }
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
                this.downloading = false;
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
        this.binding.updateButton.setVisibility(INVISIBLE);
        this.binding.checkButton.setVisibility(GONE);
        this.binding.downloadProgressBar.setVisibility(VISIBLE);
        this.updateViewModel.update();
    }
}
