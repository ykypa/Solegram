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

    /**
     * The shape for a user's avatar: the shape they chose for their own profile (shared through Solegram's cloud) wins
     * over the app's setting; else {@link #forContext}. Places that must stay round ({@link SolegramUi#SHAPE_CIRCLE}) stay.
     */
    public static int forPeer(int context, long userId) {
        if (userId > 0 && context != SolegramUi.SHAPE_CIRCLE) {
            if (isOwn(userId)) {
                // the own avatar has its OWN shape, apart from the app's shape for everyone (none = the usual one)
                final int own = SolegramConfig.ownAvatarShape;
                return own >= 0 && SolegramStickerShapes.known(own) ? own : -1;
            }
            final int theirs = personal(userId);
            if (theirs >= 0) {
                return theirs;
            }
        }
        return forContext(context);
    }

    /** The shape a user chose for their own avatar (the own accounts: this phone's setting), or -1. */
    public static int personal(long userId) {
        if (userId <= 0) {
            return -1;
        }
        if (isOwn(userId)) {
            final int own = SolegramConfig.ownAvatarShape;
            return own >= 0 && SolegramStickerShapes.known(own) ? own : -1;
        }
        final int shape = SolegramNameEmojiShare.shapeOf(userId); // lock-free: this runs on every avatar draw
        return shape >= 0 && SolegramStickerShapes.known(shape) ? shape : -1;
    }

    // the own accounts' ids, re-read at most every 2 s (draw-time calls stay cheap)
    private static volatile long[] ownIds = new long[0];
    private static volatile long ownIdsAt;

    private static boolean isOwn(long userId) {
        final long now = android.os.SystemClock.uptimeMillis();
        if (now - ownIdsAt > 2000) {
            final long[] ids = new long[org.telegram.messenger.UserConfig.MAX_ACCOUNT_COUNT];
            int n = 0;
            for (int a = 0; a < ids.length; a++) {
                final org.telegram.messenger.UserConfig uc = org.telegram.messenger.UserConfig.getInstance(a);
                if (uc.isClientActivated()) {
                    ids[n++] = uc.getClientUserId();
                }
            }
            ownIds = java.util.Arrays.copyOf(ids, n);
            ownIdsAt = now;
        }
        for (long id : ownIds) {
            if (id == userId) {
                return true;
            }
        }
        return false;
    }

    private static final android.util.SparseArray<Float> corners = new android.util.SparseArray<>();

    /**
     * The tightest corner radius (a share of the side, 0–0.5) of a rounded square that still holds the whole shape:
     * what a rounded outline round the avatar (the chat header's pill) takes to hug it. A star or a flower gives ~0.5 (a
     * circle), a squircle-ish shape much less. Measured once per shape on its unit outline.
     */
    public static float cornerFraction(int shape) {
        synchronized (corners) {
            final Float cached = corners.get(shape);
            if (cached != null) {
                return cached;
            }
        }
        float result = 0.5f;
        try {
            final Path p = new Path();
            fill(shape, UNIT_RECT, new Matrix(), p);
            final android.graphics.PathMeasure pm = new android.graphics.PathMeasure(p, true);
            final java.util.ArrayList<float[]> pts = new java.util.ArrayList<>();
            final float[] pos = new float[2];
            do {
                final float len = pm.getLength();
                final int steps = Math.max(64, (int) (len * 400));
                for (int i = 0; i < steps; i++) {
                    if (pm.getPosTan(len * i / steps, pos, null)) {
                        pts.add(new float[]{pos[0], pos[1]});
                    }
                }
            } while (pm.nextContour());
            float lo = 0f, hi = 0.5f;
            for (int it = 0; it < 24; it++) {
                final float r = (lo + hi) / 2f;
                if (holds(pts, r)) {
                    lo = r;
                } else {
                    hi = r;
                }
            }
            result = lo;
        } catch (Throwable ignore) {
        }
        synchronized (corners) {
            corners.put(shape, result);
        }
        return result;
    }

    /** Whether a unit rounded square with corner radius r holds every point (each corner checked in its own quarter). */
    private static boolean holds(java.util.ArrayList<float[]> pts, float r) {
        final float eps = 0.004f;
        for (float[] q : pts) {
            final float x = q[0], y = q[1];
            final float cx = x < r ? r : x > 1 - r ? 1 - r : x;
            final float cy = y < r ? r : y > 1 - r ? 1 - r : y;
            if (cx != x && cy != y) {
                final float dx = x - cx, dy = y - cy;
                if (dx * dx + dy * dy > (r + eps) * (r + eps)) {
                    return false;
                }
            }
        }
        return true;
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
