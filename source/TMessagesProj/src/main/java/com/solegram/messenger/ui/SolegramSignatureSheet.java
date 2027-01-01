/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.solegram.messenger.SolegramSignature;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.util.ArrayList;

/**
 * Draws the profile signature (any colour per stroke, three pen widths, undo / clear), then places it on a small
 * picture of the profile's header (drag, pinch) and saves it into the shared profile style ({@link SolegramSignature}).
 */
public class SolegramSignatureSheet extends BottomSheet {

    private static final int[] COLORS = {
        0xFFFFFFFF, 0xFF1C1C1E, 0xFFFF453A, 0xFFFF9F0A, 0xFFFFD60A, 0xFF32D74B, 0xFF0A84FF, 0xFFBF5AF2
    };
    private static final float[] PEN_DP = {2f, 3.5f, 6f};

    /**
     * A new own signature (draw → place → add), drawing one to send in a chat, placing one received in a chat (add), or
     * moving / resizing one already on the profile.
     */
    private static final int MODE_OWN = 0, MODE_SEND = 1, MODE_RECEIVED = 2, MODE_EDIT = 3;
    /** Where new signatures start, by how many the profile already has (so they don't land on each other). */
    private static final float[][] START = {{0.27f, 0.12f}, {-0.27f, 0.12f}, {0.28f, -0.2f}, {-0.28f, -0.2f}, {0f, 0.3f}, {0f, -0.32f}};

    /** The drawn signature to send (encoded, placed at the default place) and whether it goes anonymously. */
    public interface SendCallback {
        void send(String text, boolean anonymous);
    }

    private final int account;
    private final Runnable onChanged;
    private final int mode;
    private final SolegramSignature.Author author;
    private final SendCallback sendCallback;
    private final int editIndex;
    private final float[] start;
    private boolean anonymous;
    private final DrawView drawView;
    private final PlaceView placeView;
    private final LinearLayout drawTools, placeTools;
    private final TextView hint;
    private final ButtonWithCounterView mainButton;
    private boolean placing;

    private int color = COLORS[0];
    private int pen = 1;
    private int customColor;
    private final ArrayList<SwatchView> swatches = new ArrayList<>();

    /** A stroke as drawn (view pixels), with its colour and pen. */
    private static final class Drawn {
        int color;
        float width;
        final ArrayList<float[]> pts = new ArrayList<>(); // {x, y}
        final Path path = new Path();
    }

    private final ArrayList<Drawn> strokes = new ArrayList<>();
    private SolegramSignature.Sig placed;

    /** Draw a new signature and add it to the profile. */
    public static void show(Context context, int account, Theme.ResourcesProvider rp, Runnable onChanged) {
        if (!SolegramSignature.canAddOwn(account)) {
            BulletinFactory.global().createSimpleBulletin(R.raw.error, LocaleController.formatString(R.string.SG_SignaturesFull, SolegramSignature.MAX_OWN)).show();
            return;
        }
        new SolegramSignatureSheet(context, account, rp, onChanged, MODE_OWN, null, null, null, -1).show();
    }

    /** Move / resize the profile's signature at {@code index} (it keeps its drawing and who drew it). */
    public static void showEdit(Context context, int account, Theme.ResourcesProvider rp, int index, Runnable onChanged) {
        if (index < 0 || index >= SolegramSignature.ownAll(account).size()) {
            return;
        }
        new SolegramSignatureSheet(context, account, rp, onChanged, MODE_EDIT, null, null, null, index).show();
    }

    /** Draw a signature to send in a chat (the attach menu's «Подпись»). */
    public static void showSend(Context context, int account, Theme.ResourcesProvider rp, SendCallback send) {
        new SolegramSignatureSheet(context, account, rp, null, MODE_SEND, null, null, send, -1).show();
    }

    /** A signature received in a chat: place it on the own header (where and how big is the receiver's choice). */
    public static void showReceived(Context context, int account, Theme.ResourcesProvider rp, SolegramSignature.Sig sig, SolegramSignature.Author from) {
        if (!SolegramSignature.canAddOwn(account)) {
            BulletinFactory.global().createSimpleBulletin(R.raw.error, LocaleController.formatString(R.string.SG_SignaturesFull, SolegramSignature.MAX_OWN)).show();
            return;
        }
        new SolegramSignatureSheet(context, account, rp, null, MODE_RECEIVED, sig, from, null, -1).show();
    }

    private SolegramSignatureSheet(Context context, int account, Theme.ResourcesProvider rp, Runnable onChanged,
                                   int mode, SolegramSignature.Sig received, SolegramSignature.Author author, SendCallback send, int editIndex) {
        super(context, false, rp);
        this.account = account;
        this.onChanged = onChanged;
        this.mode = mode;
        this.author = author;
        this.sendCallback = send;
        this.editIndex = editIndex;
        this.start = START[Math.min(START.length - 1, SolegramSignature.ownAll(account).size())];
        fixNavigationBar(Theme.getColor(Theme.key_dialogBackground, rp));
        setCanDismissWithSwipe(false); // a drag over the canvas is drawing

        final LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(16), 0, dp(12));

        final TextView title = new TextView(context);
        if (mode == MODE_SEND) {
            title.setText(getString(R.string.SG_SignatureSendTitle));
        } else if (mode == MODE_RECEIVED) {
            title.setText(author == null ? getString(R.string.SG_SignatureTitle) : author.anonymous() ? getString(R.string.SG_SignatureFromAnon)
                : LocaleController.formatString(R.string.SG_SignatureFrom, TextUtils.isEmpty(author.name) ? getString(R.string.SG_SignatureSomeone) : author.name));
        } else if (mode == MODE_EDIT) {
            final SolegramSignature.Author a = SolegramSignature.ownAll(account).get(editIndex).author;
            title.setText(a == null ? getString(R.string.SG_SignatureEditTitle) : a.anonymous() ? getString(R.string.SG_SignatureFromAnon)
                : LocaleController.formatString(R.string.SG_SignatureFrom, TextUtils.isEmpty(a.name) ? getString(R.string.SG_SignatureSomeone) : a.name));
        } else {
            title.setText(getString(R.string.SG_SignatureTitle));
        }
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
        title.setPadding(dp(22), 0, dp(22), dp(4));
        box.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        hint = new TextView(context);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        hint.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, rp));
        hint.setPadding(dp(22), 0, dp(22), dp(10));
        box.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final FrameLayout stage = new FrameLayout(context);
        drawView = new DrawView(context, rp);
        placeView = new PlaceView(context);
        placeView.setVisibility(View.GONE);
        stage.addView(drawView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 220));
        stage.addView(placeView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        box.addView(stage, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 0, 16, 0));

        // drawing tools: colours, pens, undo, clear
        drawTools = new LinearLayout(context);
        drawTools.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout colors = new LinearLayout(context);
        colors.setGravity(Gravity.CENTER);
        for (int c : COLORS) {
            final SwatchView sw = new SwatchView(context, c, false);
            sw.setOnClickListener(v -> pickColor(sw.color));
            swatches.add(sw);
            colors.addView(sw, LayoutHelper.createLinear(36, 36, 3, 0, 3, 0));
        }
        final SwatchView more = new SwatchView(context, 0, true);
        more.setOnClickListener(v -> SolegramGradientPickerSheet.single(getContext(), resourcesProvider, color,
            getString(R.string.SG_SignatureColor), c -> {
                customColor = c | 0xFF000000;
                more.color = customColor;
                pickColor(customColor);
            }).show());
        swatches.add(more);
        colors.addView(more, LayoutHelper.createLinear(36, 36, 3, 0, 3, 0));
        drawTools.addView(colors, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 0, 10, 0, 0));

        final LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        for (int i = 0; i < PEN_DP.length; i++) {
            final int index = i;
            final PenView pv = new PenView(context, PEN_DP[i]);
            pv.setOnClickListener(v -> {
                pen = index;
                for (int k = 0; k < row.getChildCount(); k++) {
                    if (row.getChildAt(k) instanceof PenView) {
                        ((PenView) row.getChildAt(k)).invalidate();
                    }
                }
            });
            row.addView(pv, LayoutHelper.createLinear(40, 40));
        }
        final View spacer = new View(context);
        row.addView(spacer, LayoutHelper.createLinear(0, 1, 1f));
        row.addView(textButton(context, R.string.SG_SignatureUndo, () -> {
            if (!strokes.isEmpty()) {
                strokes.remove(strokes.size() - 1);
                drawView.invalidate();
                refresh();
            }
        }), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40));
        row.addView(textButton(context, R.string.SG_SignatureClear, () -> {
            strokes.clear();
            drawView.invalidate();
            refresh();
        }), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40));
        drawTools.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 0, 4, 0, 0));
        box.addView(drawTools, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        if (mode == MODE_SEND) {
            // sent anonymously: whoever puts it on their profile can't show who drew it
            final org.telegram.ui.Cells.TextCheckCell anon = new org.telegram.ui.Cells.TextCheckCell(context, rp);
            anon.setTextAndCheck(getString(R.string.SG_SignatureAnonymous), false, false);
            anon.setBackground(Theme.getSelectorDrawable(false));
            anon.setOnClickListener(v -> {
                anonymous = !anonymous;
                anon.setChecked(anonymous);
            });
            box.addView(anon, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 50, 0, 6, 0, 0));
        }

        // placing tools: back to drawing
        placeTools = new LinearLayout(context);
        placeTools.setGravity(Gravity.CENTER);
        placeTools.setVisibility(View.GONE); // never shown for a received signature (it can't be redrawn)
        placeTools.addView(textButton(context, R.string.SG_SignatureRedraw, () -> setPlacing(false)),
            LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40));
        box.addView(placeTools, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 6, 0, 0));

        mainButton = new ButtonWithCounterView(context, rp);
        mainButton.setOnClickListener(v -> {
            if (!placing) {
                if (strokes.isEmpty()) {
                    return;
                }
                if (prepare()) {
                    if (mode == MODE_SEND) {
                        send();
                    } else {
                        setPlacing(true);
                    }
                }
            } else {
                save();
            }
        });
        box.addView(mainButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 10, 16, 0));

        if (mode == MODE_EDIT) {
            box.addView(textButton(context, R.string.SG_SignatureDelete, () -> {
                SolegramSignature.removeOwn(account, editIndex);
                if (onChanged != null) {
                    onChanged.run();
                }
                dismiss();
            }, Theme.key_text_RedRegular), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 16, 6, 16, 0));
        }

        final TextView info = new TextView(context);
        info.setText(getString(mode == MODE_SEND ? R.string.SG_SignatureSendInfo
            : mode == MODE_RECEIVED ? R.string.SG_SignatureReceivedInfo : mode == MODE_EDIT ? R.string.SG_SignatureEditInfo : R.string.SG_SignatureInfo));
        info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        info.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, rp));
        info.setPadding(dp(22), dp(10), dp(22), 0);
        box.addView(info, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        setCustomView(box);
        if (mode == MODE_RECEIVED && received != null) {
            // a free place next to the profile's other signatures; the receiver moves and sizes it
            placed = received.copy();
            placed.dx = start[0];
            placed.dy = start[1];
            placed.size = 0.42f;
            setPlacing(true);
        } else if (mode == MODE_EDIT) {
            placed = SolegramSignature.ownAll(account).get(editIndex).sig.copy();
            setPlacing(true);
        }
        refresh();
    }

    private TextView textButton(Context context, int text, Runnable run) {
        return textButton(context, text, run, Theme.key_dialogTextBlue2);
    }

    private TextView textButton(Context context, int text, Runnable run, int colorKey) {
        final TextView t = new TextView(context);
        t.setText(getString(text));
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        t.setTypeface(AndroidUtilities.bold());
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Theme.getColor(colorKey, resourcesProvider));
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setBackground(Theme.createSelectorDrawable(Theme.multAlpha(Theme.getColor(colorKey, resourcesProvider), 0.12f), Theme.RIPPLE_MASK_ROUNDRECT_6DP));
        t.setOnClickListener(v -> run.run());
        return t;
    }

    private void pickColor(int c) {
        color = c | 0xFF000000;
        for (SwatchView s : swatches) {
            s.invalidate();
        }
    }

    private void refresh() {
        hint.setText(getString(placing ? R.string.SG_SignaturePlaceHint : mode == MODE_SEND ? R.string.SG_SignatureSendHint : R.string.SG_SignatureDrawHint));
        mainButton.setText(getString(mode == MODE_SEND ? R.string.SG_SignatureSend : mode == MODE_RECEIVED ? R.string.SG_SignatureSetMine
            : placing ? R.string.SG_SignatureSave : R.string.SG_SignatureNext), false);
        final boolean can = placing || !strokes.isEmpty();
        mainButton.setEnabled(can);
        mainButton.setAlpha(can ? 1f : 0.5f);
    }

    private void setPlacing(boolean p) {
        placing = p;
        drawView.setVisibility(p ? View.GONE : View.VISIBLE);
        drawTools.setVisibility(p ? View.GONE : View.VISIBLE);
        placeView.setVisibility(p ? View.VISIBLE : View.GONE);
        placeTools.setVisibility(p && mode == MODE_OWN ? View.VISIBLE : View.GONE);
        placeView.invalidate();
        refresh();
    }

    // region Drawn strokes → the compact signature

    /** Ramer–Douglas–Peucker: keeps the points that matter for the shape (within eps pixels). */
    private static void simplify(ArrayList<float[]> pts, int a, int b, float eps, boolean[] keep) {
        if (b <= a + 1) {
            return;
        }
        final float ax = pts.get(a)[0], ay = pts.get(a)[1], bx = pts.get(b)[0], by = pts.get(b)[1];
        final float dx = bx - ax, dy = by - ay;
        final float len = (float) Math.hypot(dx, dy);
        int best = -1;
        float bestD = -1;
        for (int i = a + 1; i < b; i++) {
            final float px = pts.get(i)[0], py = pts.get(i)[1];
            final float d = len < 0.001f ? (float) Math.hypot(px - ax, py - ay) : Math.abs(dy * px - dx * py + bx * ay - by * ax) / len;
            if (d > bestD) {
                bestD = d;
                best = i;
            }
        }
        if (bestD > eps) {
            keep[best] = true;
            simplify(pts, a, best, eps, keep);
            simplify(pts, best, b, eps, keep);
        }
    }

    /** The drawn strokes as a signature (tight box, grid points), placed as before or at the default place. */
    private boolean prepare() {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (Drawn d : strokes) {
            for (float[] p : d.pts) {
                minX = Math.min(minX, p[0] - d.width / 2f);
                maxX = Math.max(maxX, p[0] + d.width / 2f);
                minY = Math.min(minY, p[1] - d.width / 2f);
                maxY = Math.max(maxY, p[1] + d.width / 2f);
            }
        }
        if (minX > maxX) {
            return false;
        }
        float bw = Math.max(dp(16), maxX - minX), bh = Math.max(dp(8), maxY - minY);
        // the box's aspect is kept within what the format holds (1/8 … ~4)
        // (a tall drawing widens its box — centred — rather than being squashed; a flat one gets a taller box)
        final float wideTo = Math.max(bw, bh / 3.9f);
        minX -= (wideTo - bw) / 2f;
        bw = wideTo;
        final float tallTo = Math.max(bh, bw / 8f);
        minY -= (tallTo - bh) / 2f;
        bh = tallTo;
        final float aspect = bh / bw;
        for (float eps = dp(1.2f); eps < dp(12); eps *= 1.5f) {
            final SolegramSignature.Sig sig = new SolegramSignature.Sig();
            sig.aspect = aspect;
            sig.size = placed != null ? placed.size : 0.42f;
            sig.dx = placed != null ? placed.dx : start[0];
            sig.dy = placed != null ? placed.dy : start[1];
            for (Drawn d : strokes) {
                final boolean[] keep = new boolean[d.pts.size()];
                keep[0] = true;
                keep[keep.length - 1] = true;
                simplify(d.pts, 0, keep.length - 1, eps, keep);
                final ArrayList<int[]> grid = new ArrayList<>();
                for (int i = 0; i < keep.length; i++) {
                    if (!keep[i]) {
                        continue;
                    }
                    final int gx = Math.round((d.pts.get(i)[0] - minX) / bw * 255);
                    final int gy = Math.round((d.pts.get(i)[1] - minY) / bh * 255);
                    final int[] last = grid.isEmpty() ? null : grid.get(grid.size() - 1);
                    if (last == null || last[0] != gx || last[1] != gy) {
                        grid.add(new int[]{Math.max(0, Math.min(255, gx)), Math.max(0, Math.min(255, gy))});
                    }
                }
                // a long stroke is cut into parts of at most 256 points
                for (int from = 0; from < grid.size(); from += 255) {
                    final int to = Math.min(grid.size(), from + 256);
                    final SolegramSignature.Stroke st = new SolegramSignature.Stroke();
                    st.color = d.color;
                    st.width = Math.max(0, Math.min(31, Math.round(d.width / bw * 300f) - 1));
                    st.xs = new int[to - from];
                    st.ys = new int[to - from];
                    for (int i = from; i < to; i++) {
                        st.xs[i - from] = grid.get(i)[0];
                        st.ys[i - from] = grid.get(i)[1];
                    }
                    sig.strokes.add(st);
                    if (to == grid.size()) {
                        break;
                    }
                }
            }
            if (SolegramSignature.encode(sig) != null) {
                placed = sig;
                return true;
            }
        }
        BulletinFactory.of(container, resourcesProvider).createSimpleBulletin(R.raw.error, getString(R.string.SG_SignatureTooBig)).show();
        return false;
    }

    private void save() {
        final String text = placed == null ? null : SolegramSignature.encode(placed);
        if (text == null) {
            return;
        }
        if (mode == MODE_EDIT) {
            SolegramSignature.replaceOwn(account, editIndex, text); // keeps who drew it
        } else if (!SolegramSignature.addOwn(account, text, mode == MODE_RECEIVED ? author : null)) { // author null: own drawing
            BulletinFactory.of(container, resourcesProvider).createSimpleBulletin(R.raw.error,
                LocaleController.formatString(R.string.SG_SignaturesFull, SolegramSignature.MAX_OWN)).show();
            return;
        } else if (mode == MODE_RECEIVED) {
            BulletinFactory.global().createSimpleBulletin(R.raw.contact_check, getString(R.string.SG_SignatureSetDone)).show();
        }
        if (onChanged != null) {
            onChanged.run();
        }
        dismiss();
    }

    private void send() {
        final String text = placed == null ? null : SolegramSignature.encode(placed);
        if (text == null || sendCallback == null) {
            return;
        }
        dismiss();
        sendCallback.send(text, anonymous);
    }
    // endregion

    // region Views

    private class SwatchView extends View {
        int color;
        final boolean custom;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        SwatchView(Context context, int color, boolean custom) {
            super(context);
            this.color = color;
            this.custom = custom;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - dp(3);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            if (custom && color == 0) {
                paint.setShader(new android.graphics.SweepGradient(cx, cy,
                    new int[]{0xFFFF453A, 0xFFFFD60A, 0xFF32D74B, 0xFF0A84FF, 0xFFBF5AF2, 0xFFFF453A}, null));
            } else {
                paint.setColor(color);
            }
            canvas.drawCircle(cx, cy, r - dp(2), paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(Theme.multAlpha(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider), 0.18f));
            canvas.drawCircle(cx, cy, r - dp(2), paint);
            if ((SolegramSignatureSheet.this.color | 0xFF000000) == (color | 0xFF000000) && (color != 0 || !custom)) {
                paint.setStrokeWidth(dp(2));
                paint.setColor(Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider));
                canvas.drawCircle(cx, cy, r + dp(1), paint);
            }
        }
    }

    private class PenView extends View {
        final float width;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        PenView(Context context, float width) {
            super(context);
            this.width = width;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final boolean on = PEN_DP[pen] == width;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(on ? Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider)
                : Theme.multAlpha(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider), 0.45f));
            canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, dp(width) / 2f + dp(1.5f), paint);
            if (on) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.5f));
                canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, dp(12), paint);
            }
        }
    }

    private class DrawView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint hintPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private Drawn current;
        private float lastX, lastY;

        DrawView(Context context, Theme.ResourcesProvider rp) {
            super(context);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            hintPaint.setTextSize(dp(15));
            hintPaint.setTextAlign(Paint.Align.CENTER);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final RectF r = AndroidUtilities.rectTmp;
            r.set(0, 0, getWidth(), getHeight());
            // a mid grey board: white and black ink both show
            bg.setColor(Theme.isCurrentThemeDark() ? 0xFF3A3F47 : 0xFF8E96A3);
            canvas.drawRoundRect(r, dp(16), dp(16), bg);
            if (strokes.isEmpty() && current == null) {
                hintPaint.setColor(0x99FFFFFF);
                canvas.drawText(getString(R.string.SG_SignatureBoard), getWidth() / 2f, getHeight() / 2f + dp(5), hintPaint);
            }
            for (Drawn d : strokes) {
                paint.setColor(d.color);
                paint.setStrokeWidth(d.width);
                canvas.drawPath(d.path, paint);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            final float x = Math.max(0, Math.min(getWidth(), e.getX())), y = Math.max(0, Math.min(getHeight(), e.getY()));
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    if (strokes.size() >= SolegramSignature.MAX_STROKES) {
                        BulletinFactory.of(container, resourcesProvider).createSimpleBulletin(R.raw.error, getString(R.string.SG_SignatureTooBig)).show();
                        return false;
                    }
                    getParent().requestDisallowInterceptTouchEvent(true);
                    current = new Drawn();
                    current.color = color;
                    current.width = dp(PEN_DP[pen]);
                    current.pts.add(new float[]{x, y});
                    current.path.moveTo(x, y);
                    current.path.lineTo(x + 0.1f, y);
                    lastX = x;
                    lastY = y;
                    strokes.add(current);
                    refresh();
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (current == null) {
                        return false;
                    }
                    for (int h = 0; h < e.getHistorySize(); h++) {
                        add(Math.max(0, Math.min(getWidth(), e.getHistoricalX(h))), Math.max(0, Math.min(getHeight(), e.getHistoricalY(h))));
                    }
                    add(x, y);
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (current != null) {
                        current.path.lineTo(x, y);
                        current = null;
                        invalidate();
                    }
                    return true;
                }
            }
            return false;
        }

        private void add(float x, float y) {
            if (Math.hypot(x - lastX, y - lastY) < dp(1.5f)) {
                return;
            }
            current.path.quadTo(lastX, lastY, (lastX + x) / 2f, (lastY + y) / 2f);
            current.pts.add(new float[]{x, y});
            lastX = x;
            lastY = y;
        }
    }

    /** A small picture of the profile's header (colour, avatar, name) with the signature to drag and pinch. */
    private class PlaceView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint namePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final ImageReceiver avatar = new ImageReceiver(this);
        private final AvatarDrawable avatarDrawable = new AvatarDrawable();
        private final ScaleGestureDetector scale;
        private float downX, downY, startDx, startDy;
        private boolean scaling;
        private String name = "";

        PlaceView(Context context) {
            super(context);
            namePaint.setTextSize(dp(18));
            namePaint.setTypeface(AndroidUtilities.bold());
            namePaint.setColor(Color.WHITE);
            namePaint.setTextAlign(Paint.Align.CENTER);
            final TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
            if (user != null) {
                avatarDrawable.setInfo(account, user);
                avatar.setForUserOrChat(user, avatarDrawable);
                name = UserObject.getUserName(user);
            }
            scale = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override
                public boolean onScale(ScaleGestureDetector d) {
                    if (placed != null) {
                        placed.size = Math.max(0.1f, Math.min(0.88f, placed.size * d.getScaleFactor()));
                        invalidate();
                    }
                    return true;
                }
            });
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int w = MeasureSpec.getSize(widthMeasureSpec);
            setMeasuredDimension(w, (int) (w * 0.72f));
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

        private float avatarX() {
            return getWidth() / 2f;
        }

        private float avatarY() {
            return getHeight() * 0.40f;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final int w = getWidth(), h = getHeight();
            final RectF r = AndroidUtilities.rectTmp;
            r.set(0, 0, w, h);
            final int top = Theme.getColor(Theme.key_actionBarDefault, resourcesProvider);
            bg.setShader(new LinearGradient(0, 0, 0, h, Theme.adaptHSV(top, 0.02f, 0.06f), Theme.adaptHSV(top, 0.02f, -0.12f), Shader.TileMode.CLAMP));
            canvas.drawRoundRect(r, dp(16), dp(16), bg);
            final float ar = w * 0.12f;
            avatar.setRoundRadius((int) ar);
            avatar.setImageCoords(avatarX() - ar, avatarY() - ar, ar * 2, ar * 2);
            avatar.draw(canvas);
            if (!TextUtils.isEmpty(name)) {
                canvas.drawText(TextUtils.ellipsize(name, namePaint, w - dp(40), TextUtils.TruncateAt.END).toString(),
                    w / 2f, avatarY() + ar + dp(28), namePaint);
            }
            canvas.save();
            canvas.clipRect(0, 0, w, h);
            // the profile's other signatures, faint, so this one finds its own place
            final java.util.ArrayList<SolegramSignature.Own> others = SolegramSignature.ownAll(account);
            for (int i = 0; i < others.size(); i++) {
                if (i != editIndex) {
                    SolegramSignature.draw(canvas, others.get(i).sig, w, avatarX(), avatarY(), 0.32f, paint);
                }
            }
            if (placed != null) {
                SolegramSignature.draw(canvas, placed, w, avatarX(), avatarY(), 1f, paint);
            }
            canvas.restore();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (placed == null) {
                return false;
            }
            scale.onTouchEvent(e);
            final int w = Math.max(1, getWidth());
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true);
                    downX = e.getX();
                    downY = e.getY();
                    startDx = placed.dx;
                    startDy = placed.dy;
                    scaling = false;
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    scaling = true;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!scaling && e.getPointerCount() == 1) {
                        placed.dx = Math.max(-0.5f, Math.min(0.5f, startDx + (e.getX() - downX) / w));
                        // the header is 0.72 widths tall: the box may go from its top to its bottom
                        placed.dy = Math.max(-0.4f, Math.min(0.4f, startDy + (e.getY() - downY) / w));
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    return true;
            }
            return true;
        }
    }
    // endregion
}
