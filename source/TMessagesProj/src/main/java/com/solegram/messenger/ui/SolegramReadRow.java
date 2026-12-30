package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.os.SystemClock;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;

import com.solegram.messenger.SolegramReadAvatars;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;

/**
 * The readers of my message under its bubble (in groups): up to five small avatars overlapping each other, the leftmost
 * on top, each cut out of the ones under it by a thin transparent ring, and an «N+» circle for the rest. New readers pop
 * in one after another. A tap opens the whole list (the cell's delegate).
 */
public class SolegramReadRow {

    public interface Host {
        void onReadersLoaded();

        void onReadersTapped();
    }

    private static final float SIZE_DP = 20f, STEP_DP = 13.5f, RING_DP = 1.6f, OVERLAP_DP = 6f;
    private static final long POP_MS = 360, POP_GAP_MS = 55, FRESH_MS = 1800;

    private final View parent;
    private final Host host;
    private final ImageReceiver[] images = new ImageReceiver[SolegramReadAvatars.MAX_SHOWN];
    private final AvatarDrawable[] avatars = new AvatarDrawable[SolegramReadAvatars.MAX_SHOWN];
    private final long[] shownIds = new long[SolegramReadAvatars.MAX_SHOWN];
    private int shown, more;
    private SolegramReadAvatars.Entry entry;
    private MessageObject message;
    private int account;
    private boolean attached;
    private final RectF hit = new RectF();
    private boolean pressed;
    private final Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final SolegramReadAvatars.Listener listener;
    private String key;
    private final boolean[] known = new boolean[SolegramReadAvatars.MAX_SHOWN];

    public SolegramReadRow(View parent, Host host) {
        this.parent = parent;
        this.host = host;
        clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        text.setTypeface(AndroidUtilities.bold());
        listener = k -> {
            if (message != null && k != null && k.equals(key)) {
                host.onReadersLoaded();
            }
        };
    }

    /** The room it needs under the bubble (0 = no readers known), and asks for them when they are not fresh. */
    public int bind(int account, MessageObject m) {
        final boolean changed = m != message || account != this.account;
        final String newKey = SolegramReadAvatars.key(account, m);
        if (key != null && !key.equals(newKey)) {
            SolegramReadAvatars.forget(key, listener);
        }
        key = newKey;
        this.account = account;
        message = m;
        if (changed) {
            pressed = false;
        }
        SolegramReadAvatars.want(account, m, listener);
        entry = SolegramReadAvatars.peek(account, m);
        final int count = entry != null ? entry.count() : 0;
        shown = Math.min(count, SolegramReadAvatars.MAX_SHOWN);
        more = count - shown;
        final MessagesController mc = MessagesController.getInstance(account);
        for (int i = 0; i < shown; i++) {
            final long id = entry.ids[i];
            if (images[i] == null) {
                images[i] = new ImageReceiver(parent);
                // the row is drawn by the chat list (outside the cell's own picture): a loaded photo redraws both
                images[i].setDelegate((imageReceiver, set, thumb, memCache) -> invalidate());
                images[i].setRoundRadius(dp(SIZE_DP) / 2);
                avatars[i] = new AvatarDrawable();
                avatars[i].setTextSize(dp(9));
                if (attached) {
                    images[i].onAttachedToWindow();
                }
            }
            final TLRPC.User user = mc.getUser(id);
            if (shownIds[i] != id || changed || !known[i] && user != null) {
                shownIds[i] = id;
                known[i] = user != null;
                if (user != null) {
                    avatars[i].setInfo(account, user);
                    images[i].setForUserOrChat(user, avatars[i]);
                } else {
                    avatars[i].setInfo(id, "?", null);
                    images[i].setImageBitmap(avatars[i]);
                }
            }
        }
        return count > 0 ? dp(SIZE_DP - OVERLAP_DP + 1) : 0;
    }

    public void clear() {
        SolegramReadAvatars.forget(key, listener);
        key = null;
        message = null;
        entry = null;
        shown = 0;
        more = 0;
        pressed = false;
    }

    public void attach() {
        attached = true;
        for (ImageReceiver r : images) {
            if (r != null) {
                r.onAttachedToWindow();
            }
        }
        // a view re-attached from the list's cache isn't re-bound: ask again (detach dropped the wait), and if the
        // readers changed meanwhile the room must change too
        if (message != null) {
            SolegramReadAvatars.want(account, message, listener);
            final SolegramReadAvatars.Entry e = SolegramReadAvatars.peek(account, message);
            final int count = e != null ? e.count() : 0;
            if (Math.min(count, SolegramReadAvatars.MAX_SHOWN) != shown || count - shown != more) {
                host.onReadersLoaded();
            }
        }
    }

    private long lastAskAt;

    public void detach() {
        attached = false;
        SolegramReadAvatars.forget(key, listener);
        for (ImageReceiver r : images) {
            if (r != null) {
                r.onDetachedFromWindow();
            }
        }
    }

    /** Whether it has anything to draw. */
    public boolean has() {
        return shown > 0;
    }

    /**
     * Draws the row with its right end at {@code right}, its top just over the bubble's bottom.
     * @param service the chat's service paint (shaded by the wallpaper) for the «N+» circle, already placed
     */
    public void draw(Canvas canvas, float right, float bubbleBottom, float alpha, Paint service, int serviceText) {
        if (shown <= 0 || alpha <= 0.01f) {
            return;
        }
        final float size = dp(SIZE_DP), step = dp(STEP_DP), r = size / 2f, ring = dp(RING_DP);
        final int items = shown + (more > 0 ? 1 : 0);
        final float width = size + step * (items - 1);
        final float left = right - width, top = bubbleBottom - dp(OVERLAP_DP);
        // the tap area starts just under the bubble (the bubble's own bottom keeps its taps)
        hit.set(left - dp(6), bubbleBottom - dp(2), right + dp(6), top + size + dp(6));

        final long now = SystemClock.elapsedRealtime();
        // while it is on the screen, people who read it later come in (the manager asks at most once a minute)
        if (message != null && now - lastAskAt > 5000) {
            lastAskAt = now;
            SolegramReadAvatars.want(account, message, listener);
        }
        boolean animating = false;
        canvas.saveLayerAlpha(left - ring * 2, top - ring * 2, right + ring * 2, top + size + ring * 2,
            (int) (255 * Math.min(1f, alpha)));
        // the rightmost first: every next one (to the left) lies on top and cuts its ring out of those under it
        for (int i = items - 1; i >= 0; i--) {
            final float cx = left + r + step * i, cy = top + r;
            float pop = 1f;
            if (entry != null && i < shown && entry.fresh.contains(shownIds[i]) && now - entry.changedAt < FRESH_MS) {
                final long t = now - entry.changedAt - 80 - POP_GAP_MS * i;
                final float p = Math.max(0f, Math.min(1f, t / (float) POP_MS));
                pop = p;
                if (p < 1f) {
                    animating = true;
                }
            }
            if (pop <= 0f) {
                continue;
            }
            final float s = 0.35f + 0.65f * CubicBezierInterpolator.EASE_OUT_BACK.getInterpolation(pop);
            canvas.save();
            canvas.scale(s, s, cx, cy);
            canvas.drawCircle(cx, cy, r + ring, clear);
            if (i < shown) {
                final ImageReceiver img = images[i];
                img.setImageCoords(cx - r, cy - r, size, size);
                img.setAlpha(Math.min(1f, pop * 1.6f));
                img.draw(canvas);
            } else {
                final int oldAlpha = service.getAlpha();
                canvas.drawCircle(cx, cy, r, service);
                service.setAlpha(oldAlpha);
                final String label = more > 99 ? "99+" : more + "+";
                text.setTextSize(dp(label.length() > 2 ? 7.5f : 8.5f));
                text.setColor(serviceText);
                final float tw = text.measureText(label);
                canvas.drawText(label, cx - tw / 2f, cy - (text.descent() + text.ascent()) / 2f, text);
            }
            canvas.restore();
        }
        canvas.restore();
        if (pressed) {
            // a soft press highlight over the row
            clear.setXfermode(null);
            clear.setColor(0x22FFFFFF);
            canvas.drawRoundRect(left - ring, top - ring, right + ring, top + size + ring, r + ring, r + ring, clear);
            clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        }
        if (animating) {
            parent.invalidate();
            if (parent.getParent() instanceof View) {
                ((View) parent.getParent()).invalidate();
            }
        }
    }

    /** Touch in the cell's coordinates, {@code padTop} = the cell's top padding (the row is drawn below it). */
    public boolean onTouch(MotionEvent e, float padTop) {
        if (shown <= 0) {
            pressed = false;
            return false;
        }
        final float x = e.getX(), y = e.getY() - padTop;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (hit.contains(x, y)) {
                    pressed = true;
                    invalidate();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                if (pressed && !hit.contains(x, y)) {
                    pressed = false;
                    invalidate();
                }
                return pressed;
            case MotionEvent.ACTION_UP:
                if (pressed) {
                    pressed = false;
                    invalidate();
                    parent.playSoundEffect(android.view.SoundEffectConstants.CLICK);
                    host.onReadersTapped();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_CANCEL:
                if (pressed) {
                    pressed = false;
                    invalidate();
                    return true;
                }
                return false;
        }
        return false;
    }

    private void invalidate() {
        parent.invalidate();
        if (parent.getParent() instanceof View) {
            ((View) parent.getParent()).invalidate();
        }
    }
}
