package com.solegram.messenger;

import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.SparseArray;

import com.solegram.messenger.ui.SolegramStickerShapes;

/**
 * «Форма аватарок»: avatars drawn in a shape (Material You shapes, heart, star, squircle…) instead of a circle or a
 * rounded square. Each shape's outline is built once in a unit square and only transformed to an avatar's rect when
 * it is drawn, so drawing it costs about as much as a rounded rect.
 */
public final class SolegramAvatarShape {

    private static final SparseArray<Path> unit = new SparseArray<>();
    private static final RectF UNIT_RECT = new RectF(0, 0, 1, 1);

    private SolegramAvatarShape() {
    }

    /** The shape for an avatar drawn in this context ({@link SolegramUi#SHAPE_DEFAULT}…), or -1 for none. */
    public static int forContext(int context) {
        final int shape = SolegramConfig.avatarShape;
        if (shape < 0 || context == SolegramUi.SHAPE_CIRCLE || context == SolegramUi.SHAPE_CHAT && !SolegramConfig.avatarShapeInChats) {
            return -1;
        }
        return SolegramStickerShapes.known(shape) ? shape : -1;
    }

    public static boolean active() {
        return forContext(SolegramUi.SHAPE_DEFAULT) >= 0;
    }

    /** The outline of {@code shape} filling {@code r}, written into {@code out} (its own matrix, so it can be reused). */
    public static void fill(int shape, RectF r, Matrix matrix, Path out) {
        Path p;
        synchronized (unit) {
            p = unit.get(shape);
            if (p == null) {
                p = new Path();
                SolegramStickerShapes.path(shape, UNIT_RECT, 0.25f, p);
                unit.put(shape, p);
            }
        }
        matrix.setScale(r.width(), r.height());
        matrix.postTranslate(r.left, r.top);
        p.transform(matrix, out);
    }
}
