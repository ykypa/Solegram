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
                final int own = SolegramOwnProfile.ofUser(userId).avatarShape; // that account's own
                return own >= 0 && SolegramStickerShapes.known(own) ? own : -1;
            }
            final int theirs = personal(userId);
            if (theirs >= 0) {
                return theirs;
            }
        }
        return forContext(context);
    }

    /** The shape a user chose for their own avatar (the own accounts: each one's setting on this phone), or -1. */
    public static int personal(long userId) {
        if (userId <= 0) {
            return -1;
        }
        if (isOwn(userId)) {
            final int own = SolegramOwnProfile.ofUser(userId).avatarShape; // that account's own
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

    // region Morph: a shape flowing into a (rounded) rectangle

    private static final int MORPH_N = 240;
    private static final float[] MORPH_COS = new float[MORPH_N], MORPH_SIN = new float[MORPH_N];

    static {
        for (int i = 0; i < MORPH_N; i++) {
            final double a = 2 * Math.PI * i / MORPH_N;
            MORPH_COS[i] = (float) Math.cos(a);
            MORPH_SIN[i] = (float) Math.sin(a);
        }
    }

    private static final SparseArray<float[]> radial = new SparseArray<>();

    /** The shape's outer distance from the centre of the unit square along MORPH_N directions (measured once). */
    private static float[] radial(int shape) {
        synchronized (radial) {
            final float[] cached = radial.get(shape);
            if (cached != null) {
                return cached;
            }
        }
        final float[] d = new float[MORPH_N];
        java.util.Arrays.fill(d, -1f);
        try {
            final Path p = new Path();
            fill(shape, UNIT_RECT, new Matrix(), p);
            final android.graphics.PathMeasure pm = new android.graphics.PathMeasure(p, true);
            final float[] pos = new float[2];
            do {
                final float len = pm.getLength();
                final int steps = Math.max(256, (int) (len * 2400));
                for (int i = 0; i < steps; i++) {
                    if (!pm.getPosTan(len * i / steps, pos, null)) {
                        continue;
                    }
                    final float x = pos[0] - 0.5f, y = pos[1] - 0.5f;
                    double a = Math.atan2(y, x);
                    if (a < 0) {
                        a += 2 * Math.PI;
                    }
                    final int bin = (int) Math.round(a / (2 * Math.PI) * MORPH_N) % MORPH_N;
                    d[bin] = Math.max(d[bin], (float) Math.hypot(x, y));
                }
            } while (pm.nextContour());
        } catch (Throwable ignore) {
        }
        // bins no sample fell into take their neighbours' values (a circle when nothing was measured)
        boolean any = false;
        for (float v : d) {
            any |= v > 0;
        }
        for (int i = 0; i < MORPH_N; i++) {
            if (d[i] > 0) {
                continue;
            }
            if (!any) {
                d[i] = 0.5f;
                continue;
            }
            int a = i, b = i;
            int steps = 0;
            while (d[(a + MORPH_N) % MORPH_N] <= 0 && steps++ < MORPH_N) {
                a--;
            }
            steps = 0;
            while (d[b % MORPH_N] <= 0 && steps++ < MORPH_N) {
                b++;
            }
            final float va = d[(a + MORPH_N) % MORPH_N], vb = d[b % MORPH_N];
            final float f = b == a ? 0f : (i - a) / (float) (b - a);
            d[i] = va + (vb - va) * f;
        }
        synchronized (radial) {
            radial.put(shape, d);
        }
        return d;
    }

    /** Distance from the centre to a rounded square (half side 0.5, corner rho) along (c, s). */
    private static float roundedDist(float c, float s, float rho) {
        float ac = Math.abs(c), as = Math.abs(s);
        if (as > ac) {
            final float t = ac;
            ac = as;
            as = t;
        }
        if (ac < 1e-6f) {
            return 0.5f;
        }
        final float d = 0.5f / ac;
        if (rho <= 0f || d * as <= 0.5f - rho) {
            return d;
        }
        final float k = 0.5f - rho;
        final float sum = ac + as;
        final float disc = k * k * sum * sum - 2 * k * k + rho * rho;
        return (float) (k * sum + Math.sqrt(Math.max(0f, disc)));
    }

    /**
     * The outline between {@code shape} (t = 0) and a rectangle with corner radius {@code cornerPx} (t = 1), filling
     * {@code r}: every direction from the centre moves from the shape's edge to the rectangle's.
     */
    public static void morph(int shape, RectF r, float cornerPx, float t, Path out) {
        out.rewind();
        t = Math.max(0f, Math.min(1f, t));
        final float w = r.width(), h = r.height();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (t >= 0.999f) {
            out.addRoundRect(r, cornerPx, cornerPx, Path.Direction.CW);
            return;
        }
        final float[] d = radial(shape);
        final float rho = Math.max(0f, Math.min(0.5f, cornerPx / Math.min(w, h)));
        final float cx = r.centerX(), cy = r.centerY();
        for (int i = 0; i < MORPH_N; i++) {
            final float c = MORPH_COS[i], s = MORPH_SIN[i];
            final float dist = d[i] + (roundedDist(c, s, rho) - d[i]) * t;
            final float x = cx + c * dist * w, y = cy + s * dist * h;
            if (i == 0) {
                out.moveTo(x, y);
            } else {
                out.lineTo(x, y);
            }
        }
        out.close();
    }
    // endregion

    /**
     * Like {@link #morph}, but t = 1 is exactly {@code addRoundRect(r, cornerPx)} also in a non-square rect (circular
     * corners in pixels, not stretched with the rect), so a caller can switch to the plain rounded rect with no jump.
     */
    public static void morphPx(int shape, RectF r, float cornerPx, float t, Path out) {
        out.rewind();
        t = Math.max(0f, Math.min(1f, t));
        final float w = r.width(), h = r.height();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (t >= 0.999f) {
            out.addRoundRect(r, cornerPx, cornerPx, Path.Direction.CW);
            return;
        }
        final float[] d = radial(shape);
        final float hw = w / 2f, hh = h / 2f, rad = Math.max(0f, Math.min(cornerPx, Math.min(hw, hh)));
        final float cx = r.centerX(), cy = r.centerY();
        for (int i = 0; i < MORPH_N; i++) {
            final float c = MORPH_COS[i], s = MORPH_SIN[i];
            final float dist = d[i] + (roundedRay(Math.abs(c) * w, Math.abs(s) * h, hw, hh, rad) - d[i]) * t;
            final float x = cx + c * dist * w, y = cy + s * dist * h;
            if (i == 0) {
                out.moveTo(x, y);
            } else {
                out.lineTo(x, y);
            }
        }
        out.close();
    }

    /** k such that k·(dx, dy) (dx, dy ≥ 0) lies on a rounded rect of half sizes hw×hh and corner radius rad. */
    private static float roundedRay(float dx, float dy, float hw, float hh, float rad) {
        final float kx = dx > 1e-6f ? hw / dx : Float.MAX_VALUE, ky = dy > 1e-6f ? hh / dy : Float.MAX_VALUE;
        final float k0 = Math.min(kx, ky);
        final float px = k0 * dx, py = k0 * dy, ccx = hw - rad, ccy = hh - rad;
        if (rad <= 0 || px <= ccx || py <= ccy) {
            return k0;
        }
        // the corner arc: |k·d − C| = rad
        final float dd = dx * dx + dy * dy, dc = dx * ccx + dy * ccy, cc = ccx * ccx + ccy * ccy - rad * rad;
        final float disc = dc * dc - dd * cc;
        return disc <= 0 ? k0 : (float) ((dc + Math.sqrt(disc)) / dd);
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
