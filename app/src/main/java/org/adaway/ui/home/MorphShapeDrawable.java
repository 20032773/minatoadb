package org.adaway.ui.home;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.animation.PathInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.graphics.shapes.Morph;
import androidx.graphics.shapes.RoundedPolygon;
import androidx.graphics.shapes.Shapes_androidKt;


/**
 * This class is a drawable of a Material 3 Expressive shape that morphs into another shape.
 */
public class MorphShapeDrawable extends Drawable {
    private static final long MORPH_DURATION_MS = 500;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Matrix matrix = new Matrix();
    private RoundedPolygon shape;
    @Nullable
    private Morph morph;
    private float progress = 1F;
    @Nullable
    private ValueAnimator animator;

    /**
     * Constructor.
     *
     * @param shape The initial shape (normalized, from {@link org.adaway.ui.ExpressiveShapes}).
     * @param color The initial color.
     */
    public MorphShapeDrawable(RoundedPolygon shape, int color) {
        this.shape = shape;
        this.paint.setColor(color);
    }

    /**
     * Morph to another shape and color.
     *
     * @param target The target shape (normalized, from {@link org.adaway.ui.ExpressiveShapes}).
     * @param color  The target color.
     */
    public void morphTo(RoundedPolygon target, int color) {
        RoundedPolygon normalizedTarget = target;
        if (this.animator != null) {
            this.animator.cancel();
        }
        int startColor = this.paint.getColor();
        this.morph = new Morph(this.shape, normalizedTarget);
        this.shape = normalizedTarget;
        ArgbEvaluator colorEvaluator = new ArgbEvaluator();
        this.animator = ValueAnimator.ofFloat(0F, 1F);
        this.animator.setDuration(MORPH_DURATION_MS);
        // Material 3 emphasized easing
        this.animator.setInterpolator(new PathInterpolator(0.2F, 0F, 0F, 1F));
        this.animator.addUpdateListener(animation -> {
            this.progress = (float) animation.getAnimatedValue();
            this.paint.setColor((int) colorEvaluator.evaluate(this.progress, startColor, color));
            invalidateSelf();
        });
        this.animator.start();
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        this.path.rewind();
        if (this.morph != null && this.progress < 1F) {
            Shapes_androidKt.toPath(this.morph, this.progress, this.path);
        } else {
            Shapes_androidKt.toPath(this.shape, this.path);
        }
        this.matrix.setScale(bounds.width(), bounds.height());
        this.matrix.postTranslate(bounds.left, bounds.top);
        this.path.transform(this.matrix);
        canvas.drawPath(this.path, this.paint);
    }

    @Override
    public void setAlpha(int alpha) {
        this.paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        this.paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    @SuppressWarnings("deprecation") // Still abstract in Drawable
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
