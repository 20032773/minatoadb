package org.adaway.ui;

import androidx.graphics.shapes.CornerRounding;
import androidx.graphics.shapes.RoundedPolygon;
import androidx.graphics.shapes.RoundedPolygonKt;
import androidx.graphics.shapes.ShapesKt;

import java.util.Arrays;

/**
 * This class provides Material 3 Expressive like shapes built with the public AndroidX graphics
 * shapes API (the Material Components shapes are restricted to the library).
 * <p>
 * All shapes are normalized to the unit square, ready to be scaled to a drawable bounds.
 */
public final class ExpressiveShapes {
    /**
     * A circle.
     */
    public static final RoundedPolygon CIRCLE = ShapesKt.circle(RoundedPolygon.Companion, 12, 1F, 0F, 0F).normalized();
    /**
     * A cookie with 9 rounded bumps.
     */
    public static final RoundedPolygon COOKIE_9 = star(9, 0.8F, 0.5F);
    /**
     * A cookie with 12 rounded bumps.
     */
    public static final RoundedPolygon COOKIE_12 = star(12, 0.82F, 0.45F);
    /**
     * A soft burst with 10 slightly rounded rays.
     */
    public static final RoundedPolygon SOFT_BURST = star(10, 0.68F, 0.12F);
    /**
     * A heart.
     */
    public static final RoundedPolygon HEART = heart();

    private ExpressiveShapes() {
    }

    private static RoundedPolygon star(int vertices, float innerRadius, float rounding) {
        CornerRounding cornerRounding = new CornerRounding(rounding, 0F);
        return ShapesKt.star(RoundedPolygon.Companion, vertices, 1F, innerRadius,
                cornerRounding, cornerRounding, null, 0F, 0F).normalized();
    }

    private static RoundedPolygon heart() {
        // Vertices in y-down coordinates, clockwise from the top dip
        float[] vertices = {
                0F, -0.38F,      // top dip
                0.42F, -0.92F,   // right lobe top
                0.98F, -0.6F,    // right lobe side
                0.9F, 0.08F,     // right flank
                0F, 0.92F,       // bottom tip
                -0.9F, 0.08F,    // left flank
                -0.98F, -0.6F,   // left lobe side
                -0.42F, -0.92F,  // left lobe top
        };
        CornerRounding dip = new CornerRounding(0.12F, 0F);
        CornerRounding lobe = new CornerRounding(0.42F, 0F);
        CornerRounding flank = new CornerRounding(0.6F, 0F);
        CornerRounding tip = new CornerRounding(0.12F, 0F);
        return RoundedPolygonKt.RoundedPolygon(vertices, CornerRounding.Unrounded,
                Arrays.asList(dip, lobe, lobe, flank, tip, flank, lobe, lobe), 0F, 0F).normalized();
    }
}
