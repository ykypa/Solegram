/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

import com.solegram.messenger.SolegramTree;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.MediaDataController;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.AnimatedEmojiDrawable;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * The New Year tree drawn in the soft, glossy way of the emoji Telegram uses: three rounded tiers with light from the
 * top left and shade at the hems, a golden star, a trunk in a little pot — no decorations: people hang their own.
 * Drawn in a 100 × 120 box scaled to the given rectangle. Plus the ornaments (emoji, stickers, photos as baubles).
 */
public final class SolegramTreeArt {

    /** The tree's box: width : height. */
    public static final float ASPECT = 1.2f;

    private static final Path[] tiers = new Path[3];
    private static final Path trunk = new Path(), pot = new Path(), star = new Path(), starShine = new Path();
    private static final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static Shader[] tierShaders, tierShades;
    private static Shader trunkShader, potShader, starShader, shadowShader, glowShader;

    private SolegramTreeArt() {
    }

    private static void build() {
        if (tiers[0] != null) {
            return;
        }
        // tiers from the bottom up: apex y, hem y, half width
        final float[][] t = {{40, 92, 45}, {24, 70, 35}, {10, 48, 25}};
        for (int i = 0; i < 3; i++) {
            final float apex = t[i][0], hem = t[i][1], hw = t[i][2];
            final Path p = new Path();
            p.moveTo(50, apex);
            // full, round sides
            p.cubicTo(50 + hw * 0.35f, apex + (hem - apex) * 0.28f, 50 + hw * 0.92f, hem - (hem - apex) * 0.32f, 50 + hw, hem - 3);
            // the hem: soft scallops
            final int n = 4;
            float x = 50 + hw;
            for (int k = 0; k < n; k++) {
                final float nx = 50 + hw - (2 * hw) * (k + 1) / n;
                p.quadTo((x + nx) / 2f, hem + 4.5f, nx, hem - 3);
                x = nx;
            }
            p.cubicTo(50 - hw * 0.92f, hem - (hem - apex) * 0.32f, 50 - hw * 0.35f, apex + (hem - apex) * 0.28f, 50, apex);
            p.close();
            tiers[i] = p;
        }
        trunk.addRoundRect(new RectF(44, 92, 56, 104), 2, 2, Path.Direction.CW);
        pot.moveTo(35, 101);
        pot.lineTo(65, 101);
        pot.lineTo(61, 117);
        pot.quadTo(50, 119, 39, 117);
        pot.close();
        // the star: five points, rounded a little
        final float cx = 50, cy = 9, ro = 9.5f, ri = 4.2f;
        for (int k = 0; k < 10; k++) {
            final double a = -Math.PI / 2 + k * Math.PI / 5;
            final float r = k % 2 == 0 ? ro : ri;
            final float px = cx + (float) Math.cos(a) * r, py = cy + (float) Math.sin(a) * r;
            if (k == 0) {
                star.moveTo(px, py);
            } else {
                star.lineTo(px, py);
            }
        }
        star.close();
        starShine.addOval(new RectF(46.2f, 4.2f, 49.4f, 7.6f), Path.Direction.CW);

        tierShaders = new Shader[3];
        tierShades = new Shader[3];
        final int[][] greens = {
            {0xFF3FBF5A, 0xFF1E8F3E, 0xFF136B2E},
            {0xFF4DCB66, 0xFF24A047, 0xFF167833},
            {0xFF5CD673, 0xFF2BAE50, 0xFF1A8239},
        };
        for (int i = 0; i < 3; i++) {
            final float apex = t[i][0], hem = t[i][1], hw = t[i][2];
            tierShaders[i] = new LinearGradient(50 - hw, apex, 50 + hw * 0.6f, hem, greens[i], new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
            // the hem and the right side in shade
            tierShades[i] = new LinearGradient(0, apex, 0, hem + 4, new int[]{0x00000000, 0x00000000, 0x3A003318}, new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP);
        }
        trunkShader = new LinearGradient(44, 0, 56, 0, new int[]{0xFF9C6B3D, 0xFF7A4E27, 0xFF5B3719}, null, Shader.TileMode.CLAMP);
        potShader = new LinearGradient(35, 101, 65, 117, new int[]{0xFFF0564F, 0xFFD4302B, 0xFFA81F1C}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        starShader = new LinearGradient(42, 0, 58, 18, new int[]{0xFFFFF0A0, 0xFFFFC928, 0xFFF29A00}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        shadowShader = new RadialGradient(50, 117, 30, new int[]{0x33000000, 0x00000000}, null, Shader.TileMode.CLAMP);
        glowShader = new RadialGradient(50, 9, 16, new int[]{0x66FFE27A, 0x00FFE27A}, null, Shader.TileMode.CLAMP);
    }

    /** The tree in (left, top, width): its height is width × ASPECT. */
    public static void drawTree(Canvas canvas, float left, float top, float width, float alpha) {
        build();
        final int a = Math.round(255 * Math.max(0f, Math.min(1f, alpha)));
        canvas.save();
        canvas.translate(left, top);
        canvas.scale(width / 100f, width / 100f);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(a);
        paint.setShader(shadowShader);
        canvas.drawOval(18, 111, 82, 121, paint);
        paint.setShader(trunkShader);
        canvas.drawPath(trunk, paint);
        for (int i = 0; i < 3; i++) {
            paint.setShader(tierShaders[i]);
            canvas.drawPath(tiers[i], paint);
            paint.setShader(tierShades[i]);
            canvas.drawPath(tiers[i], paint);
        }
        // a soft highlight along the left of each tier
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(1.6f);
        paint.setColor(0x55E8FFE0);
        paint.setAlpha(Math.round(0x55 * a / 255f));
        final float[][] hl = {{40, 92, 45}, {24, 70, 35}, {10, 48, 25}};
        for (float[] t : hl) {
            final float apex = t[0], hem = t[1], hw = t[2];
            canvas.drawLine(50 - hw * 0.16f, apex + (hem - apex) * 0.22f, 50 - hw * 0.6f, apex + (hem - apex) * 0.68f, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(potShader);
        paint.setAlpha(a);
        canvas.drawPath(pot, paint);
        paint.setShader(null);
        paint.setColor(0x40FFFFFF);
        paint.setAlpha(Math.round(0x40 * a / 255f));
        canvas.drawRoundRect(34, 100, 66, 104, 2, 2, paint);
        paint.setShader(glowShader);
        paint.setAlpha(a);
        canvas.drawCircle(50, 9, 16, paint);
        paint.setShader(starShader);
        canvas.drawPath(star, paint);
        paint.setShader(null);
        paint.setColor(0xCCFFFFFF);
        paint.setAlpha(Math.round(0xCC * a / 255f));
        canvas.drawPath(starShine, paint);
        canvas.restore();
    }

    // region Ornaments

    /** What draws one ornament (emoji picture, sticker / custom emoji / photo through an ImageReceiver). */
    public static final class Holder {
        public final SolegramTree.Ornament o;
        final ImageReceiver image;
        Drawable emoji;
        final int account;
        final View parent;
        String photoPath;
        boolean attached, dead;

        Holder(View parent, int account, SolegramTree.Ornament o) {
            this.parent = parent;
            this.account = account;
            this.o = o;
            image = new ImageReceiver(parent);
            image.setAspectFit(true);
            if (o.kind == SolegramTree.KIND_EMOJI) {
                emoji = o.emoji == null ? null : Emoji.getEmojiBigDrawable(o.emoji);
            } else if (o.kind == SolegramTree.KIND_CUSTOM) {
                final TLRPC.Document d = AnimatedEmojiDrawable.findDocument(account, o.docId);
                if (d != null) {
                    setDocument(d);
                } else {
                    AnimatedEmojiDrawable.getDocumentFetcher(account).fetchDocument(o.docId, doc -> AndroidUtilities.runOnUIThread(() -> {
                        if (!dead) {
                            setDocument(doc);
                        }
                    }));
                }
            } else if (o.kind == SolegramTree.KIND_STICKER) {
                final TLRPC.TL_messages_stickerSet set = MediaDataController.getInstance(account).getStickerSetById(o.setId);
                if (!findInSet(set)) {
                    final TLRPC.TL_inputStickerSetID in = new TLRPC.TL_inputStickerSetID();
                    in.id = o.setId;
                    in.access_hash = o.setHash;
                    MediaDataController.getInstance(account).getStickerSet(in, null, false, s -> AndroidUtilities.runOnUIThread(() -> {
                        if (!dead) {
                            findInSet(s);
                        }
                    }));
                }
            } else if (o.kind == SolegramTree.KIND_PHOTO) {
                image.setAspectFit(false);
                if (o.photo != null) {
                    final TLRPC.PhotoSize big = FileLoader.getClosestPhotoSizeWithSize(o.photo.sizes, 320);
                    final TLRPC.PhotoSize small = FileLoader.getClosestPhotoSizeWithSize(o.photo.sizes, 40);
                    image.setImage(ImageLocation.getForPhoto(big, o.photo), "160_160", ImageLocation.getForPhoto(small, o.photo), "160_160_b", null, 0, null, o.photo, 0);
                } else if (o.emoji != null) {
                    // a new photo not sent yet: its path waits in the emoji field
                    photoPath = o.emoji;
                    image.setImage(ImageLocation.getForPath(photoPath), "160_160", null, null, null, 0, null, null, 0);
                }
            }
        }

        private boolean findInSet(TLRPC.TL_messages_stickerSet set) {
            if (set == null || set.documents == null) {
                return false;
            }
            for (TLRPC.Document d : set.documents) {
                if (d != null && d.id == o.docId) {
                    setDocument(d);
                    return true;
                }
            }
            return false;
        }

        private void setDocument(TLRPC.Document d) {
            if (d == null) {
                return;
            }
            final TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(d.thumbs, 90);
            image.setImage(ImageLocation.getForDocument(d), "160_160", ImageLocation.getForDocument(thumb, d), "160_160", null, 0, null, d, 1);
            image.setAutoRepeat(1);
            parent.invalidate();
        }

        void attach() {
            if (!attached) {
                attached = true;
                image.onAttachedToWindow();
            }
        }

        void detach() {
            if (attached) {
                attached = false;
                image.onDetachedFromWindow();
            }
        }

        /** Draws it centred at (cx, cy), sz across, turned by its own angle. */
        public void draw(Canvas canvas, float cx, float cy, float sz, float alpha) {
            canvas.save();
            canvas.rotate(o.rot, cx, cy);
            if (o.kind == SolegramTree.KIND_PHOTO) {
                drawBauble(canvas, cx, cy, sz, alpha);
            } else if (emoji != null) {
                emoji.setBounds((int) (cx - sz / 2), (int) (cy - sz / 2), (int) (cx + sz / 2), (int) (cy + sz / 2));
                emoji.setAlpha(Math.round(255 * alpha));
                emoji.draw(canvas);
            } else {
                image.setAlpha(alpha);
                image.setImageCoords(cx - sz / 2, cy - sz / 2, sz, sz);
                image.draw(canvas);
            }
            canvas.restore();
        }

        /** A photo hangs as a glass bauble: round picture, a gold cap and loop, a shine. */
        private void drawBauble(Canvas canvas, float cx, float cy, float sz, float alpha) {
            final float r = sz / 2f;
            final int a = Math.round(255 * alpha);
            bauble.setStyle(Paint.Style.STROKE);
            bauble.setStrokeWidth(Math.max(1, sz * 0.03f));
            bauble.setColor(0xFFB8860B);
            bauble.setAlpha(a);
            canvas.drawCircle(cx, cy - r - sz * 0.11f, sz * 0.06f, bauble);
            bauble.setStyle(Paint.Style.FILL);
            bauble.setColor(0xFFE2B33C);
            bauble.setAlpha(a);
            canvas.drawRoundRect(cx - sz * 0.12f, cy - r - sz * 0.07f, cx + sz * 0.12f, cy - r + sz * 0.05f, sz * 0.03f, sz * 0.03f, bauble);
            image.setRoundRadius((int) r);
            image.setAlpha(alpha);
            image.setImageCoords(cx - r, cy - r, sz, sz);
            image.draw(canvas);
            bauble.setStyle(Paint.Style.STROKE);
            bauble.setStrokeWidth(Math.max(1, sz * 0.035f));
            bauble.setColor(0xCCFFFFFF);
            bauble.setAlpha(Math.round(0xCC * alpha));
            canvas.drawCircle(cx, cy, r, bauble);
            bauble.setStyle(Paint.Style.FILL);
            bauble.setColor(0x66FFFFFF);
            bauble.setAlpha(Math.round(0x66 * alpha));
            canvas.drawOval(cx - r * 0.62f, cy - r * 0.72f, cx - r * 0.12f, cy - r * 0.38f, bauble);
        }
    }

    private static final Paint bauble = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Keeps one Holder per ornament for a view (made again when an ornament's picture changes). */
    public static final class Holders {
        private final View parent;
        private final int account;
        private final HashMap<Integer, Holder> byId = new HashMap<>();
        public final ArrayList<Holder> list = new ArrayList<>();
        private boolean attached;

        public Holders(View parent, int account) {
            this.parent = parent;
            this.account = account;
        }

        public void set(ArrayList<SolegramTree.Ornament> ornaments) {
            final HashMap<Integer, Holder> old = new HashMap<>(byId);
            byId.clear();
            list.clear();
            for (SolegramTree.Ornament o : ornaments) {
                Holder h = old.remove(o.id);
                if (h == null || h.o.kind != o.kind || h.o.docId != o.docId || !android.text.TextUtils.equals(h.o.emoji, o.emoji) || h.o.photo != o.photo) {
                    if (h != null) {
                        h.dead = true;
                        h.detach();
                    }
                    h = new Holder(parent, account, o);
                } else {
                    // same picture: take the new place / size / turn
                    h.o.x = o.x;
                    h.o.y = o.y;
                    h.o.size = o.size;
                    h.o.rot = o.rot;
                }
                if (attached) {
                    h.attach();
                }
                byId.put(o.id, h);
                list.add(h);
            }
            for (Holder h : old.values()) {
                h.dead = true;
                h.detach();
            }
            parent.invalidate();
        }

        public void attach() {
            attached = true;
            for (Holder h : list) {
                h.attach();
            }
        }

        public void detach() {
            attached = false;
            for (Holder h : list) {
                h.detach();
            }
        }

        /** All ornaments on a tree drawn at (left, top, width). */
        public void draw(Canvas canvas, float left, float top, float width, float alpha) {
            final float height = width * ASPECT;
            for (Holder h : list) {
                h.draw(canvas, left + h.o.x * width, top + h.o.y * height, h.o.size * width, alpha);
            }
        }
    }
    // endregion
}
