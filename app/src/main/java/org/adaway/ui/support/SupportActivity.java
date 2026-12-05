package org.adaway.ui.support;

import static android.content.Intent.ACTION_VIEW;
import static android.net.Uri.parse;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import org.adaway.R;

/**
 * This class is an activity for users to show their supports to the project.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class SupportActivity extends AppCompatActivity {
    /**
     * The support link.
     */
    public static final Uri SUPPORT_LINK = parse("https://paypal.me/BruceBUJON");
    /**
     * The sponsorship link.
     */
    public static final Uri SPONSORSHIP_LINK = parse("https://github.com/sponsors/PerfectSlayer");
    /**
     * The page of this fork.
     */
    public static final Uri FORK_LINK = parse("https://github.com/20032773/adaway-a17");

    public static void animateHeart(ImageView heartImageView) {
        PropertyValuesHolder growScaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 1F, 1.2F);
        PropertyValuesHolder growScaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 1F, 1.2F);
        Animator growAnimator = ObjectAnimator.ofPropertyValuesHolder(heartImageView, growScaleX, growScaleY);
        growAnimator.setDuration(200);
        growAnimator.setStartDelay(2000);

        PropertyValuesHolder shrinkScaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 1.2F, 1F);
        PropertyValuesHolder shrinkScaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.2F, 1F);
        Animator shrinkAnimator = ObjectAnimator.ofPropertyValuesHolder(heartImageView, shrinkScaleX, shrinkScaleY);
        growAnimator.setDuration(400);

        AnimatorSet animationSet = new AnimatorSet();
        animationSet.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                animationSet.start();
            }
        });
        animationSet.playSequentially(growAnimator, shrinkAnimator);
        animationSet.start();
    }

    public static void bindLink(Context context, View view, Uri uri) {
        view.setOnClickListener(v -> {
            Intent browserIntent = new Intent(ACTION_VIEW, uri);
            context.startActivity(browserIntent);
        });
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.support_activity);
        com.google.android.material.appbar.MaterialToolbar toolbar = findViewById(R.id.supportToolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        ImageView heartImageView = findViewById(R.id.headerImageView);
        animateHeart(heartImageView);
        animateShape(findViewById(R.id.supportShapeView));
        bindPaypal();
        bindSponsorShip();
        bindLink(this, findViewById(R.id.forkButton), FORK_LINK);
    }

    /**
     * Morph the badge between an expressive cookie and a heart, with the heart beat.
     *
     * @param shapeView The view to draw the shape in.
     */
    private void animateShape(ImageView shapeView) {
        int color = com.google.android.material.color.MaterialColors.getColor(shapeView,
                com.google.android.material.R.attr.colorTertiaryContainer);
        org.adaway.ui.home.MorphShapeDrawable shape = new org.adaway.ui.home.MorphShapeDrawable(
                com.google.android.material.shape.MaterialShapes.COOKIE_12, color);
        shapeView.setImageDrawable(shape);
        android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable morph = new Runnable() {
            private boolean heart;

            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                this.heart = !this.heart;
                shape.morphTo(this.heart ?
                        com.google.android.material.shape.MaterialShapes.HEART :
                        com.google.android.material.shape.MaterialShapes.COOKIE_12, color);
                handler.postDelayed(this, 2200);
            }
        };
        handler.postDelayed(morph, 800);
    }

    private void bindPaypal() {
        bindLink(this, findViewById(R.id.headerImageView), SUPPORT_LINK);
        bindLink(this, findViewById(R.id.paypalCardView), SUPPORT_LINK);
    }

    private void bindSponsorShip() {
        bindLink(this, findViewById(R.id.sponsorshipCardView), SPONSORSHIP_LINK);
    }
}
