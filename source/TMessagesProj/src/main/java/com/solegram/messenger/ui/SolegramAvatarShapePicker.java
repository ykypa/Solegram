package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.HorizontalScrollView;

import com.solegram.messenger.SolegramAvatarShape;
import com.solegram.messenger.SolegramConfig;

import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;

/**
 * «Форма аватарок»: a row of the user's own avatar in every shape (the first one is the usual circle / rounded square
 * of the corners slider). The chosen one is ringed in the accent colour and grows a little; a tap picks a shape.
 */
@SuppressLint("ViewConstructor")
public class SolegramAvatarShapePicker extends HorizontalScrollView {

    public interface Listener {
        void onPicked(int shape);
    }

    private static final int CELL_DP = 68, AVATAR_DP = 50;

    private final Row row;
    private final Listener listener;
    private final int[] shapes;

    /** true: the shape of the OWN avatar that everyone sees (profile); false: the app's shape for all avatars. */
    private final boolean own;
    private final int account;

    public SolegramAvatarShapePicker(Context context, int account, Listener listener) {
        this(context, account, false, listener);
    }

    public SolegramAvatarShapePicker(Context context, int account, boolean own, Listener listener) {
        super(context);
        this.own = own;
        this.account = account;
        this.listener = listener;
        final int[] choices = SolegramStickerShapes.avatarChoices();
        shapes = new int[choices.length + 1];
        shapes[0] = -1;
        System.arraycopy(choices, 0, shapes, 1, choices.length);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setClipToPadding(false);
        setPadding(dp(10), 0, dp(10), 0);
        row = new Row(context, account);
        addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, dp(CELL_DP + 16)));
    }

    /** The settings changed elsewhere (the corners slider, a theme): redraw. */
    public void refresh() {
        row.invalidate();
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (!row.scrolledToChoice && getWidth() > 0) {
            row.scrolledToChoice = true;
            final int index = indexOf(current());
            final int x = getPaddingLeft() + index * dp(CELL_DP) + dp(CELL_DP) / 2 - getWidth() / 2;
            scrollTo(Math.max(0, x), 0);
        }
    }

    private int current() {
        return own ? com.solegram.messenger.SolegramOwnProfile.ofAccount(account).avatarShape : SolegramConfig.avatarShape;
    }

    private int indexOf(int shape) {
        for (int i = 0; i < shapes.length; i++) {
            if (shapes[i] == shape) {
                return i;
            }
        }
        return 0;
    }

    private final class Row extends View {

        private final ImageReceiver avatar = new ImageReceiver(this);
        private final AvatarDrawable placeholder = new AvatarDrawable();
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Matrix matrix = new Matrix();
        private final Matrix shaderMatrix = new Matrix();
        private final RectF rect = new RectF();
        private final float[] grow;
        private Bitmap shaderBitmap;
        private BitmapShader shader;
        private int selected;
        private android.animation.ValueAnimator animator;
        private boolean scrolledToChoice;
        private float downX, downY;

        Row(Context context, int account) {
            super(context);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(dp(2.2f));
            ring.setStrokeJoin(Paint.Join.ROUND);
            grow = new float[shapes.length];
            selected = indexOf(current());
            grow[selected] = 1f;
            final TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
            placeholder.setInfo(account, user);
            avatar.setForUserOrChat(user, placeholder);
            avatar.setDelegate((imageReceiver, set, thumb, memCache) -> {
                shaderBitmap = null;
                invalidate();
            });
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension(shapes.length * dp(CELL_DP), dp(CELL_DP + 16));
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            avatar.onAttachedToWindow();
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            avatar.onDetachedFromWindow();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    return true;
                case MotionEvent.ACTION_UP:
                    if (Math.abs(e.getX() - downX) < dp(8) && Math.abs(e.getY() - downY) < dp(8)) {
                        final int index = Math.max(0, Math.min(shapes.length - 1, (int) (e.getX() / dp(CELL_DP))));
                        pick(index);
                    }
                    return true;
            }
            return true;
        }

        private void pick(int index) {
            if (index == selected) {
                return;
            }
            selected = index;
            try {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            } catch (Throwable ignore) {
            }
            if (animator != null) {
                animator.cancel();
            }
            final float[] start = grow.clone();
            animator = android.animation.ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(260);
            animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_BACK);
            animator.addUpdateListener(a -> {
                final float t = (float) a.getAnimatedValue();
                for (int i = 0; i < grow.length; i++) {
                    final float target = i == selected ? 1f : 0f;
                    grow[i] = start[i] + (target - start[i]) * t;
                }
                invalidate();
            });
            animator.start();
            listener.onPicked(shapes[index]);
        }

        private void outline(int index, RectF r, Path out) {
            final int shape = shapes[index];
            if (shape < 0) {
                out.rewind();
                final float radius = r.width() / 2f * SolegramConfig.avatarCorners / 100f;
                out.addRoundRect(r, radius, radius, Path.Direction.CW);
            } else {
                SolegramAvatarShape.fill(shape, r, matrix, out);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
            final Bitmap bitmap = avatar.getBitmap();
            if (bitmap != null && bitmap != shaderBitmap && !bitmap.isRecycled()) {
                shaderBitmap = bitmap;
                shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            } else if (bitmap == null) {
                shaderBitmap = null;
                shader = null;
            }
            final float cy = getHeight() / 2f;
            for (int i = 0; i < shapes.length; i++) {
                final float cx = i * dp(CELL_DP) + dp(CELL_DP) / 2f;
                final float g = grow[i];
                final float size = dp(AVATAR_DP) * (0.92f + 0.1f * g);
                rect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);
                outline(i, rect, path);
                if (shader != null) {
                    // centre-cropped into the shape's square
                    final float scale = Math.max(rect.width() / shaderBitmap.getWidth(), rect.height() / shaderBitmap.getHeight());
                    shaderMatrix.setScale(scale, scale);
                    shaderMatrix.postTranslate(rect.centerX() - shaderBitmap.getWidth() * scale / 2f, rect.centerY() - shaderBitmap.getHeight() * scale / 2f);
                    shader.setLocalMatrix(shaderMatrix);
                    fill.setShader(shader);
                    fill.setAlpha(255);
                } else {
                    fill.setShader(null);
                    fill.setColor(accent);
                }
                canvas.drawPath(path, fill);
                if (g > 0.01f) {
                    // the ring: the same outline a little bigger, so it follows the shape
                    final float out = dp(5);
                    rect.inset(-out, -out);
                    outline(i, rect, path);
                    ring.setColor(accent);
                    ring.setAlpha((int) (255 * Math.min(1f, g)));
                    canvas.drawPath(path, ring);
                }
            }
        }
    }
}
