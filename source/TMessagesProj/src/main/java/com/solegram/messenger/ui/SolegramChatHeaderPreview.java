/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.solegram.messenger.SolegramConfig;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.DownscaleScrollableNoiseSuppressor;
import org.telegram.ui.Components.blur3.ViewGroupPartRenderer;
import org.telegram.ui.Components.blur3.capture.IBlur3Capture;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.ui.Components.chat.ViewPositionWatcher;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.utils.glass.source.GlassSourceRenderNode;

import java.util.ArrayList;

/**
 * The chat header settings' preview, built like the glass preview: a little chat that scrolls under a header of the
 * app's real glass (the same pipeline as the screens). The header's pills — back, name, avatar (+ call) — take the
 * places the settings give them and glide there when a setting changes.
 */
@SuppressLint("ViewConstructor")
public class SolegramChatHeaderPreview extends FrameLayout {

    private static final int HEIGHT_DP = 210;

    private final RecyclerListView listView;
    private final ViewPositionWatcher positionWatcher;
    private final GlassSourceColor sourceColor = new GlassSourceColor();
    private final GlassSourceRenderNode sourceGlass;
    private DownscaleScrollableNoiseSuppressor noiseSuppressor;
    private final IBlur3Capture capture;
    private final ArrayList<RectF> blurPositions = new ArrayList<>();
    private final RectF blurPositionHeader = new RectF();
    private final HeaderView header;

    public SolegramChatHeaderPreview(Context context) {
        super(context);
        setClipChildren(false);
        blurPositions.add(blurPositionHeader);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            sourceGlass = new GlassSourceRenderNode(null);
            noiseSuppressor = new DownscaleScrollableNoiseSuppressor();
        } else {
            sourceGlass = null;
        }

        listView = new RecyclerListView(context);
        final LinearLayoutManager lm = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, true);
        listView.setLayoutManager(lm);
        listView.setVerticalScrollBarEnabled(false);
        listView.setOverScrollMode(OVER_SCROLL_NEVER);
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(8), 0, dp(10));
        listView.setAdapter(new BubblesAdapter());
        listView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && noiseSuppressor != null) {
                    noiseSuppressor.onScrolled(dx, dy);
                }
                invalidateGlass();
            }
        });
        addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        capture = new ViewGroupPartRenderer(listView, this, listView::drawChild);
        positionWatcher = new ViewPositionWatcher(this);

        header = new HeaderView(context);
        addView(header, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 64, Gravity.TOP));
        setupGlass();
    }

    private void setupGlass() {
        positionWatcher.unsubscribe(header);
        final BlurredBackgroundDrawableViewFactory factory;
        if (sourceGlass != null) {
            factory = new BlurredBackgroundDrawableViewFactory(sourceGlass);
            factory.setLiquidGlassEffectAllowed(true);
        } else {
            factory = new BlurredBackgroundDrawableViewFactory(sourceColor);
        }
        factory.setSourceRootView(positionWatcher, this);
        header.makeGlass(factory);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            noiseSuppressor = new DownscaleScrollableNoiseSuppressor();
        }
        invalidateGlass();
    }

    private final Runnable rebuild = this::rebuildGlass;

    private void rebuildGlass() {
        setupGlass();
        header.animateToSettings();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(rebuild);
        syncedVersion = Integer.MIN_VALUE + 1; // a rebuild dropped here runs again on the next draw
    }

    /** A setting changed: the pills glide to their new places. */
    public void refresh() {
        header.animateToSettings();
    }

    private int background() {
        return ColorUtils.blendARGB(Theme.getColor(Theme.key_windowBackgroundGray), Theme.getColor(Theme.key_chats_actionBackground),
            Theme.isCurrentThemeDark() ? 0.10f : 0.07f);
    }

    private void invalidateGlass() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && noiseSuppressor != null && getMeasuredWidth() > 0) {
            blurPositionHeader.set(0, -dp(48), getMeasuredWidth(), dp(64) + dp(48));
            noiseSuppressor.setupRenderNodes(blurPositions, 1);
            noiseSuppressor.invalidateResultRenderNodes(capture, getMeasuredWidth(), getMeasuredHeight());
        }
        invalidate();
        header.invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(HEIGHT_DP), MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        invalidateGlass();
    }

    private int syncedVersion = Integer.MIN_VALUE, syncedBackground;

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        final int bg = background();
        if (syncedVersion != SolegramConfig.version || syncedBackground != bg) {
            final boolean first = syncedVersion == Integer.MIN_VALUE;
            syncedVersion = SolegramConfig.version;
            syncedBackground = bg;
            setBackgroundColor(bg);
            sourceColor.setColor(bg);
            if (!first) {
                // (posted: a rebuild in the middle of a draw would blink for a frame)
                removeCallbacks(rebuild);
                postOnAnimation(rebuild);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sourceGlass != null && noiseSuppressor != null && !sourceGlass.inRecording()) {
            final Canvas c = sourceGlass.beginRecording(getMeasuredWidth(), getMeasuredHeight());
            c.drawColor(bg);
            if (SharedConfig.chatBlurEnabled()) {
                noiseSuppressor.draw(c, DownscaleScrollableNoiseSuppressor.DRAW_GLASS);
            }
            sourceGlass.endRecording();
        }
        super.dispatchDraw(canvas);
    }

    private float lastTouchY;
    private boolean ownsDrag;

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        // drags on the chat scroll it under the glass; on the header, or past the chat's end, they go to the settings page
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastTouchY = ev.getY();
                ownsDrag = ev.getY() > dp(64);
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(ownsDrag);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (ownsDrag && getParent() != null) {
                    final float dy = ev.getY() - lastTouchY;
                    if (dy != 0 && !listView.canScrollVertically(dy > 0 ? -1 : 1)) {
                        ownsDrag = false;
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                }
                lastTouchY = ev.getY();
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    // region The header: glass pills placed by the settings

    private class HeaderView extends View {
        private BlurredBackgroundDrawable backGlass, nameGlass, menuGlass;
        private final RectF back = new RectF(), name = new RectF(), menu = new RectF();
        // the drawn places glide toward the settings' places
        private final float[] now = new float[6], to = new float[6];
        private float textShift, textShiftTo, callK, callKTo, classicK, classicKTo, swapK, swapKTo;
        private long lastFrame;
        private boolean placed;
        private final TextPaint namePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG), statusPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG),
            letterPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG), avatar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        HeaderView(Context context) {
            super(context);
            namePaint.setTypeface(AndroidUtilities.bold());
            namePaint.setTextSize(dp(15));
            statusPaint.setTextSize(dp(12.5f));
            letterPaint.setTypeface(AndroidUtilities.bold());
            letterPaint.setTextSize(dp(14));
            letterPaint.setTextAlign(Paint.Align.CENTER);
            letterPaint.setColor(0xFFFFFFFF);
            icon.setStyle(Paint.Style.STROKE);
            icon.setStrokeCap(Paint.Cap.ROUND);
            icon.setStrokeJoin(Paint.Join.ROUND);
            icon.setStrokeWidth(AndroidUtilities.dpf2(2f));
        }

        void makeGlass(BlurredBackgroundDrawableViewFactory factory) {
            backGlass = factory.create(this, BlurredBackgroundProviderImpl.topPanelChatActivity(null)).setPadding(0);
            nameGlass = factory.create(this, BlurredBackgroundProviderImpl.topPanelChatActivity(null)).setPadding(0);
            menuGlass = factory.create(this, BlurredBackgroundProviderImpl.topPanelChatActivity(null)).setPadding(0);
            for (BlurredBackgroundDrawable d : new BlurredBackgroundDrawable[]{backGlass, nameGlass, menuGlass}) {
                d.sgSetPressable(false);
            }
            invalidate();
        }

        private String nameText() {
            return LocaleController.getString(R.string.SG_ChatHeaderPreviewName);
        }

        private String statusText() {
            return LocaleController.getString(R.string.Online);
        }

        /** The settings' places: back · name pill · menu pill (left, right of each; and the text offset). */
        private void target() {
            final int w = getWidth();
            final float s = dp(44), top = dp(10), m = dp(10), gap = dp(10);
            final boolean classic = !SolegramConfig.chatHeaderAvatar;
            final boolean call = classic || SolegramConfig.chatHeaderCall;
            final float menuW = call ? s * 2 - dp(6) : s;
            final boolean swap = !classic && SolegramConfig.chatHeaderSwap;
            if (swap) {
                // the avatar's pill on the left, the back button on the right
                to[0] = w - m - s;
                to[1] = w - m;
                to[4] = m;
                to[5] = m + menuW;
            } else {
                to[0] = m;
                to[1] = m + s;
                to[4] = w - m - menuW;
                to[5] = w - m;
            }
            swapKTo = swap ? 1 : 0;
            final float roomL = (swap ? to[5] : to[1]) + gap, roomR = (swap ? to[0] : to[4]) - gap;
            final float textW = Math.max(namePaint.measureText(nameText()), statusPaint.measureText(statusText()));
            float pw, pl;
            if (classic) {
                pl = roomL;
                pw = roomR - roomL;
            } else {
                pw = SolegramConfig.chatHeaderWide ? roomR - roomL : Math.min(roomR - roomL, textW + dp(32));
                final int pos = SolegramConfig.chatHeaderPillPos;
                // «by the back button» / «by the avatar» follow the buttons when they swap sides
                final boolean backLeft = !swap;
                pl = pos == 1 ? (backLeft ? roomL : roomR - pw) : pos == 2 ? (backLeft ? roomR - pw : roomL) : (w - pw) / 2f;
                pl = Math.max(roomL, Math.min(roomR - pw, pl));
            }
            to[2] = pl;
            to[3] = pl + pw;
            final float inner = pw - dp(32);
            textShiftTo = classic || SolegramConfig.chatHeaderTextStart ? 0 : Math.max(0, (inner - textW) / 2f);
            callKTo = call ? 1 : 0;
            classicKTo = classic ? 1 : 0;
            back.top = name.top = menu.top = top;
            back.bottom = name.bottom = menu.bottom = top + s;
        }

        void animateToSettings() {
            lastFrame = 0;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            placed = false;
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            if (getWidth() <= 0 || backGlass == null) {
                return;
            }
            target();
            final long t = SystemClock.uptimeMillis();
            boolean moving = false;
            if (!placed) {
                System.arraycopy(to, 0, now, 0, 6);
                textShift = textShiftTo;
                callK = callKTo;
                classicK = classicKTo;
                swapK = swapKTo;
                placed = true;
            } else {
                final float dt = lastFrame == 0 ? 0.016f : Math.min(0.05f, (t - lastFrame) / 1000f);
                final float k = 1f - (float) Math.exp(-dt / 0.075f);
                for (int i = 0; i < 6; i++) {
                    now[i] += (to[i] - now[i]) * k;
                    moving |= Math.abs(to[i] - now[i]) > 0.5f;
                }
                textShift += (textShiftTo - textShift) * k;
                callK += (callKTo - callK) * k;
                classicK += (classicKTo - classicK) * k;
                swapK += (swapKTo - swapK) * k;
                moving |= Math.abs(swapKTo - swapK) > 0.01f;
                moving |= Math.abs(textShiftTo - textShift) > 0.5f || Math.abs(callKTo - callK) > 0.01f || Math.abs(classicKTo - classicK) > 0.01f;
            }
            lastFrame = t;
            back.left = now[0];
            back.right = now[1];
            name.left = now[2];
            name.right = now[3];
            menu.left = now[4];
            menu.right = now[5];

            final int text = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            final int sub = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
            final int accent = Theme.getColor(Theme.key_chats_actionBackground) | 0xFF000000;
            icon.setColor(text);
            namePaint.setColor(text);
            statusPaint.setColor(sub);
            avatar.setColor(accent);

            pill(canvas, backGlass, back);
            pill(canvas, nameGlass, name);
            pill(canvas, menuGlass, menu);

            // back arrow
            final float bx = back.centerX(), by = back.centerY();
            path.rewind();
            path.moveTo(bx + dp(7), by);
            path.lineTo(bx - dp(7), by);
            path.moveTo(bx - dp(1.5f), by - dp(5.5f));
            path.lineTo(bx - dp(7), by);
            path.lineTo(bx - dp(1.5f), by + dp(5.5f));
            canvas.drawPath(path, icon);

            // the name pill: (classic: the avatar at its left) name and status
            final float ar = dp(15);
            float textLeft = name.left + dp(16);
            canvas.save();
            canvas.clipRect(name.left + dp(4), name.top, name.right - dp(4), name.bottom);
            if (classicK > 0.01f) {
                final int a = Math.round(255 * classicK);
                avatar.setAlpha(a);
                letterPaint.setAlpha(a);
                final float ax = name.left + dp(6) + ar;
                canvas.drawCircle(ax, name.centerY(), ar, avatar);
                canvas.drawText(nameText().substring(0, 1), ax, name.centerY() + dp(5), letterPaint);
                textLeft = AndroidUtilities.lerp(textLeft, ax + ar + dp(9), classicK);
            }
            canvas.drawText(nameText(), textLeft + textShift, name.centerY() - dp(1.5f), namePaint);
            canvas.drawText(statusText(), textLeft + textShift, name.centerY() + dp(13.5f), statusPaint);
            canvas.restore();

            // the menu pill: the avatar (new) or ⋮ (classic), the call button beside it
            final float slot = dp(44);
            // the avatar sits at the pill's outer end: the right one, or the left one when the sides are swapped
            final float lastX = AndroidUtilities.lerp(menu.right - slot / 2f, menu.left + slot / 2f, swapK);
            if (classicK < 0.99f) {
                final int a = Math.round(255 * (1f - classicK));
                avatar.setAlpha(a);
                letterPaint.setAlpha(a);
                canvas.drawCircle(lastX, menu.centerY(), ar, avatar);
                canvas.drawText(nameText().substring(0, 1), lastX, menu.centerY() + dp(5), letterPaint);
            }
            if (classicK > 0.01f) {
                icon.setAlpha(Math.round(255 * classicK));
                icon.setStyle(Paint.Style.FILL);
                for (int i = -1; i <= 1; i++) {
                    canvas.drawCircle(lastX, menu.centerY() + i * dp(5.5f), dp(1.8f), icon);
                }
                icon.setStyle(Paint.Style.STROKE);
            }
            if (callK > 0.01f) {
                icon.setAlpha(Math.round(255 * callK));
                drawPhone(canvas, AndroidUtilities.lerp(menu.left + slot / 2f, menu.right - slot / 2f, swapK) - dp(1), menu.centerY());
            }
            icon.setAlpha(255);
            avatar.setAlpha(255);
            letterPaint.setAlpha(255);

            if (moving) {
                postInvalidateOnAnimation();
            } else {
                lastFrame = 0;
            }
        }

        private void pill(Canvas canvas, BlurredBackgroundDrawable g, RectF r) {
            // set only when changed: each change rebuilds the glass's shape
            final int l = Math.round(r.left), t = Math.round(r.top), rt = Math.round(r.right), b = Math.round(r.bottom);
            final android.graphics.Rect gb = g.getBounds();
            if (gb.left != l || gb.top != t || gb.right != rt || gb.bottom != b) {
                g.setRadius(r.height() / 2f);
                g.setBounds(l, t, rt, b);
            }
            g.draw(canvas);
        }

        private void drawPhone(Canvas canvas, float x, float y) {
            path.rewind();
            path.moveTo(x - dp(5.5f), y - dp(6.5f));
            path.quadTo(x - dp(7.5f), y + dp(1.5f), x + dp(1), y + dp(6.5f));
            path.quadTo(x + dp(4.5f), y + dp(7.5f), x + dp(6.5f), y + dp(4.5f));
            canvas.drawPath(path, icon);
        }
    }
    // endregion

    // region The chat under the header

    private static final int[] TEXTS = {
        R.string.SG_PreviewMessage1, R.string.SG_PreviewMessage2, R.string.SG_PreviewMessage3,
        R.string.SG_PreviewMessage4, R.string.SG_PreviewMessage5, R.string.SG_PreviewMessage6,
    };

    private static class BubblesAdapter extends RecyclerListView.SelectionAdapter {
        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return false;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final Bubble b = new Bubble(parent.getContext());
            b.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));
            return new RecyclerListView.Holder(b);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            ((Bubble) holder.itemView).set(position);
        }

        @Override
        public int getItemCount() {
            return 40;
        }
    }

    /** One message bubble (out on the right every other row or so), its text from the preview strings. */
    private static class Bubble extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private int index;

        Bubble(Context context) {
            super(context);
            textPaint.setTextSize(dp(14));
        }

        void set(int index) {
            this.index = index;
            invalidate();
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            final boolean out = index % 3 != 1;
            final String t = LocaleController.getString(TEXTS[index % TEXTS.length]);
            final float maxW = getWidth() * 0.7f;
            final String shown = android.text.TextUtils.ellipsize(t, textPaint, maxW - dp(24), android.text.TextUtils.TruncateAt.END).toString();
            final float w = Math.min(maxW, textPaint.measureText(shown) + dp(24));
            final float h = dp(38);
            final float top = (getHeight() - h) / 2f;
            if (out) {
                r.set(getWidth() - dp(10) - w, top, getWidth() - dp(10), top + h);
                paint.setColor(Theme.getColor(Theme.key_chat_outBubble));
                textPaint.setColor(Theme.getColor(Theme.key_chat_messageTextOut));
            } else {
                r.set(dp(10), top, dp(10) + w, top + h);
                paint.setColor(Theme.getColor(Theme.key_chat_inBubble));
                textPaint.setColor(Theme.getColor(Theme.key_chat_messageTextIn));
            }
            canvas.drawRoundRect(r, dp(16), dp(16), paint);
            canvas.drawText(shown, r.left + dp(12), r.centerY() + dp(5), textPaint);
        }
    }
    // endregion
}
