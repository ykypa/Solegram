/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.Spannable;
import android.text.TextPaint;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.text.style.CharacterStyle;
import android.text.style.MetricAffectingSpan;
import android.text.style.ReplacementSpan;
import android.text.style.UpdateAppearance;
import android.widget.EditText;

import com.solegram.messenger.SolegramConfig;

import org.telegram.ui.CodeNumberField;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.EditTextBoldCursor;

import java.util.ArrayList;

/**
 * Smooth typing. A new letter rises into its place from a little below with a soft spring, fading in from the
 * accent colour to the text's; several letters at once (a paste, a suggestion) come in a quick wave. An erased
 * letter comes loose on its own: it drops with gravity, tumbles a little, shrinks and melts away; several erased at
 * once go one after another from the last. Only what really changed is animated, so keyboards that rewrite the
 * whole word on every key press (suggestions, autocorrect) do not make the word blink.
 */
public class TypingAnimator implements TextWatcher {

    private static final long FADE_IN_MS = 300;
    private static final long FADE_OUT_MS = 380;
    /** the wave between letters that come or go together, and its longest total delay */
    private static final long STAGGER_MS = 22;
    private static final long MAX_STAGGER_MS = 180;
    private static final int MAX_ANIMATED_INSERT = 64;
    private static final int MAX_ANIMATED_DELETE = 32;

    public static boolean enabled() {
        return SolegramConfig.typingAnimation;
    }

    /**
     * A new letter (or a run of them) coming in; the span is re-set every frame so the text redraws. It is drawn
     * lower (baselineShift, which moves only the drawing, not the layout), fainter and tinted, and settles.
     */
    private static final class FadeSpan extends CharacterStyle implements UpdateAppearance {
        final long startTime;
        final int accent;
        /** over (or taken off): drawn as plain text, whatever text it is still in */
        boolean done;

        FadeSpan(long delay, int accent) {
            this.startTime = SystemClock.uptimeMillis() + delay;
            this.accent = accent;
        }

        float progress(long now) {
            return done ? 1f : Math.max(0f, Math.min(1f, (now - startTime) / (float) FADE_IN_MS));
        }

        /**
         * The look comes from the clock at draw time, not from values the animation loop sets: a span that the loop lost
         * (a keyboard rewrote the word while it was being re-placed) used to stay low and faint for good while typing fast.
         */
        @Override
        public void updateDrawState(TextPaint tp) {
            final float t = progress(SystemClock.uptimeMillis());
            if (t >= 1f) {
                return;
            }
            final float alpha = CubicBezierInterpolator.EASE_OUT.getInterpolation(Math.min(1f, t * 1.6f));
            // rises from below and settles with a small spring past its place
            final float drop = 0.3f * (1f - CubicBezierInterpolator.EASE_OUT_BACK.getInterpolation(t));
            final float tint = 0.7f * (1f - CubicBezierInterpolator.EASE_OUT.getInterpolation(t));
            final int a = tp.getAlpha();
            if (tint > 0) {
                tp.setColor(androidx.core.graphics.ColorUtils.blendARGB(tp.getColor(), accent, tint));
            }
            tp.setAlpha((int) (a * alpha));
            tp.baselineShift += (int) (tp.getTextSize() * drop);
        }
    }

    /** An erased letter, drawn over the field while it drops, tumbles and melts. */
    private static final class Ghost {
        final String text;
        /** its left edge and baseline where it stood */
        final float x, baseline;
        final long startTime;
        /** sideways drift (px over the whole fall) and turn (degrees), a little different for every letter */
        final float drift, turn;

        Ghost(String text, float x, float baseline, long delay, float drift, float turn) {
            this.text = text;
            this.x = x;
            this.baseline = baseline;
            this.startTime = SystemClock.uptimeMillis() + delay;
            this.drift = drift;
            this.turn = turn;
        }
    }

    private final java.util.Random random = new java.util.Random();

    private int accent() {
        try {
            return org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_featuredStickers_addButton);
        } catch (Throwable e) {
            return view.getCurrentTextColor();
        }
    }

    private final EditText view;
    private final ArrayList<FadeSpan> spans = new ArrayList<>();
    private final ArrayList<Ghost> ghosts = new ArrayList<>();
    private final TextPaint ghostPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable tick = this::tick;
    private boolean ticking;

    // state between beforeTextChanged and onTextChanged
    private String replacedText;
    private float[] replacedX;
    private int[] replacedLine;
    private float[] lineBaselines;
    private boolean[] lineRtl;
    private boolean replacedStyled;
    // fading letters inside the replaced text: keyboards rewrite the whole word on every key press
    private final ArrayList<FadeSpan> carriedSpans = new ArrayList<>();
    private final ArrayList<int[]> carriedRanges = new ArrayList<>();

    public TypingAnimator(EditText view) {
        this.view = view;
    }

    private boolean active() {
        if (!enabled() || !view.isFocused() || view.getLayout() == null) {
            return false;
        }
        // code fields animate their digits themselves
        if (view instanceof CodeNumberField) {
            return false;
        }
        // never draw hidden text: PIN and CVV fields hide it with a transformation, not always by input type
        if (view.getTransformationMethod() instanceof PasswordTransformationMethod) {
            return false;
        }
        final int variation = view.getInputType() & InputType.TYPE_MASK_VARIATION;
        return variation != InputType.TYPE_TEXT_VARIATION_PASSWORD && variation != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            && variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            && !((view.getInputType() & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    }

    @Override
    public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        replacedText = null;
        if (!active() || count > 256) {
            return;
        }
        replacedText = s.subSequence(start, start + count).toString();
        replacedX = null;
        carriedSpans.clear();
        carriedRanges.clear();
        replacedStyled = false;
        if (s instanceof Spanned && count > 0) {
            final Spanned spanned = (Spanned) s;
            // emoji are pictures and styled letters use other fonts: a plain-text ghost would look wrong
            replacedStyled = spanned.getSpans(start, start + count, ReplacementSpan.class).length > 0
                || spanned.getSpans(start, start + count, MetricAffectingSpan.class).length > 0;
            for (FadeSpan span : spanned.getSpans(start, start + count, FadeSpan.class)) {
                final int st = spanned.getSpanStart(span), en = spanned.getSpanEnd(span);
                if (st >= start && en <= start + count) {
                    carriedSpans.add(span);
                    carriedRanges.add(new int[]{st - start, en - start});
                }
            }
        }
        if (count > 0 && count <= MAX_ANIMATED_DELETE + 32) {
            // where the replaced letters stand now; the layout changes as soon as the text does
            final Layout layout = view.getLayout();
            replacedX = new float[count + 1];
            replacedLine = new int[count + 1];
            lineBaselines = new float[layout.getLineCount()];
            lineRtl = new boolean[lineBaselines.length];
            for (int i = 0; i < lineBaselines.length; i++) {
                lineBaselines[i] = layout.getLineBaseline(i);
                lineRtl[i] = layout.getParagraphDirection(i) == Layout.DIR_RIGHT_TO_LEFT;
            }
            for (int i = 0; i <= count; i++) {
                final int offset = Math.min(start + i, s.length());
                replacedX[i] = layout.getPrimaryHorizontal(offset);
                replacedLine[i] = layout.getLineForOffset(offset);
            }
        }
    }

    @Override
    public void onTextChanged(CharSequence s, int start, int before, int count) {
        // spans still waiting for the next drawing (fast typing: several changes in one frame) follow every change
        shiftPending(start, before, count);
        final String old = replacedText;
        replacedText = null;
        if (old == null || !(s instanceof Spannable) || old.length() != before) {
            return;
        }
        // keep only the real change: the common start and end of the old and new text are not animated
        final int max = Math.min(before, count);
        int prefix = 0;
        while (prefix < max && old.charAt(prefix) == s.charAt(start + prefix)) {
            prefix++;
        }
        int suffix = 0;
        while (suffix < max - prefix && old.charAt(before - 1 - suffix) == s.charAt(start + count - 1 - suffix)) {
            suffix++;
        }
        final int inserted = count - prefix - suffix;
        final int deleted = before - prefix - suffix;

        // letters that were still fading and did not change keep fading where they now stand
        final Spannable spannable = (Spannable) s;
        for (int i = 0; i < carriedSpans.size(); i++) {
            final FadeSpan span = carriedSpans.get(i);
            final int[] range = carriedRanges.get(i);
            int st = -1, en = -1;
            if (range[1] <= prefix) {
                st = start + range[0];
                en = start + range[1];
            } else if (range[0] >= before - suffix) {
                st = start + range[0] + (count - before);
                en = start + range[1] + (count - before);
            }
            if (st >= 0 && en > st && en <= s.length()) {
                pend(span, st, en, s.length(), false);
            }
        }
        carriedSpans.clear();
        carriedRanges.clear();

        if (inserted > 0 && inserted <= MAX_ANIMATED_INSERT) {
            final int accent = accent();
            final int from = start + prefix, to = from + inserted;
            if (inserted == 1) {
                final FadeSpan span = new FadeSpan(0, accent);
                pend(span, from, to, s.length(), true);
            } else {
                // a wave: each letter (a surrogate pair stays whole) a moment after the one before
                final long step = Math.min(STAGGER_MS, MAX_STAGGER_MS / Math.max(1, inserted - 1));
                int i = from, n = 0;
                while (i < to) {
                    final int next = Math.min(to, i + Character.charCount(Character.codePointAt(s, i)));
                    final FadeSpan span = new FadeSpan(step * n, accent);
                    pend(span, i, next, s.length(), true);
                    i = next;
                    n++;
                }
            }
            startTicking();
        }
        // the field emptied at once is a sent message (or all text cleared): the text flies into the message, no erase
        if (deleted > 0 && deleted <= MAX_ANIMATED_DELETE && replacedX != null && !replacedStyled && s.length() > 0) {
            // every erased letter on its own, the last one first
            final long step = deleted > 1 ? Math.min(STAGGER_MS, MAX_STAGGER_MS / (deleted - 1)) : 0;
            final ArrayList<Ghost> fresh = new ArrayList<>();
            ghostPaint.set(view.getPaint());
            int i = prefix;
            while (i < prefix + deleted) {
                final int len = Math.min(prefix + deleted - i, Character.charCount(old.codePointAt(i)));
                final String letter = old.substring(i, i + len);
                final int line = replacedLine[i];
                if (!letter.trim().isEmpty() && line < lineBaselines.length) {
                    float x = replacedX[i];
                    if (replacedLine[i + len] == line) {
                        x = Math.min(x, replacedX[i + len]);
                    } else if (lineRtl != null && lineRtl[line]) {
                        // the next letter is on the next (wrapped) line: a right-to-left letter ends at x
                        x -= ghostPaint.measureText(letter);
                    }
                    fresh.add(new Ghost(letter, x, lineBaselines[line], 0, 0, 0));
                }
                i += len;
            }
            for (int k = 0; k < fresh.size(); k++) {
                final Ghost g = fresh.get(k);
                final float side = (random.nextFloat() - 0.5f);
                ghosts.add(new Ghost(g.text, g.x, g.baseline, step * (fresh.size() - 1 - k),
                    dp(10) * side, 28f * side + (random.nextBoolean() ? 6f : -6f)));
            }
            if (!fresh.isEmpty()) {
                startTicking();
            }
        }
    }

    @Override
    public void afterTextChanged(Editable s) {
    }

    // The letters' spans are put on just before the next drawing, not inside onTextChanged: setting a span there makes the TextView
    // re-place its selection handles while Android is still in the middle of the change (its word iterator still has the
    // old text) — «Invalid offset: 48. Valid range is [0, 47]» when a quote was made in the field (Android 17, vivo).
    private final ArrayList<Object[]> pending = new ArrayList<>();
    private int pendingLength = -1;
    private boolean pendingPosted;

    private void shiftPending(int start, int before, int count) {
        if (pending.isEmpty()) {
            return;
        }
        final int delta = count - before;
        if (pendingLength >= 0) {
            pendingLength += delta;
        }
        for (int i = pending.size() - 1; i >= 0; i--) {
            final Object[] p = pending.get(i);
            final int st = (Integer) p[1], en = (Integer) p[2];
            if (st >= start + before) {
                p[1] = st + delta;
                p[2] = en + delta;
            } else if (en > start) {
                pending.remove(i); // its letters were replaced: the new ones bring their own spans
            }
        }
    }

    private void pend(FadeSpan span, int st, int en, int length, boolean fresh) {
        pending.add(new Object[]{span, st, en, fresh});
        pendingLength = length;
        if (!pendingPosted) {
            pendingPosted = true;
            // right before the next drawing (the change is over by then), so a new letter is never drawn whole first
            // and then hidden: a later post() made it blink
            final android.view.ViewTreeObserver vto = view.getViewTreeObserver();
            vto.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (view.getViewTreeObserver().isAlive()) {
                        view.getViewTreeObserver().removeOnPreDrawListener(this);
                    }
                    applyPending();
                    return true;
                }
            });
        }
    }

    private void applyPending() {
        pendingPosted = false;
        final CharSequence text = view.getText();
        if (!(text instanceof Spannable) || text.length() != pendingLength) {
            pending.clear(); // the text changed again meanwhile: these letters simply appear
            return;
        }
        final Spannable spannable = (Spannable) text;
        boolean any = false;
        for (Object[] p : pending) {
            final FadeSpan span = (FadeSpan) p[0];
            final int st = (Integer) p[1], en = (Integer) p[2];
            if (st < 0 || en <= st || en > spannable.length()) {
                continue;
            }
            if (span.done || span.progress(SystemClock.uptimeMillis()) >= 1f) {
                continue;
            }
            try {
                spannable.setSpan(span, st, en, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                // carried spans too: the loop may have let one go while it was out of the text for a moment
                if (!spans.contains(span)) {
                    spans.add(span);
                }
                any = true;
            } catch (Throwable ignore) {
                // never let a decoration take the input field down
            }
        }
        pending.clear();
        if (any) {
            startTicking();
        }
    }

    private boolean isPending(FadeSpan span) {
        for (Object[] p : pending) {
            if (p[0] == span) {
                return true;
            }
        }
        return false;
    }

    /** Spans the loop no longer follows (a copy of the text, a rewrite) are taken off, so nothing stays half-drawn. */
    private void sweepStray(CharSequence text) {
        if (!(text instanceof Spannable)) {
            return;
        }
        final Spannable spannable = (Spannable) text;
        final FadeSpan[] found;
        try {
            found = spannable.getSpans(0, spannable.length(), FadeSpan.class);
        } catch (Throwable e) {
            return;
        }
        for (FadeSpan span : found) {
            if (!spans.contains(span) && !isPending(span)) {
                span.done = true;
                try {
                    spannable.removeSpan(span);
                } catch (Throwable ignore) {
                }
            }
        }
    }

    private void startTicking() {
        if (!ticking) {
            ticking = true;
            view.postOnAnimation(tick);
        }
        view.invalidate();
    }

    /** A span that changes nothing: set again over the animated letters, it makes the text view redraw them. */
    private static final class RedrawMarker extends CharacterStyle implements UpdateAppearance, android.text.NoCopySpan {
        @Override
        public void updateDrawState(TextPaint tp) {
        }
    }

    private final RedrawMarker redrawMarker = new RedrawMarker();
    private int redrawFrom = Integer.MAX_VALUE, redrawTo = -1;

    private void tick() {
        final long now = SystemClock.uptimeMillis();
        final CharSequence text = view.getText();
        for (int i = spans.size() - 1; i >= 0; i--) {
            final FadeSpan span = spans.get(i);
            final float t = span.progress(now);
            if (!(text instanceof Spannable)) {
                spans.remove(i);
                continue;
            }
            final Spannable spannable = (Spannable) text;
            final int st = spannable.getSpanStart(span), en = spannable.getSpanEnd(span);
            if (t >= 1f || st < 0 || en <= st) {
                // plain first: text copied meanwhile may share this span object
                if (t >= 1f) {
                    span.done = true;
                }
                try {
                    spannable.removeSpan(span);
                } catch (Throwable ignore) {
                }
                if (t >= 1f || !isPending(span)) {
                    spans.remove(i);
                }
                continue;
            }
            redrawFrom = Math.min(redrawFrom, st);
            redrawTo = Math.max(redrawTo, en);
        }
        if (!canInvalidateText() && redrawTo > redrawFrom && text instanceof Spannable) {
            // one marker over all the animated letters, set again: the text view redraws that part ONCE a frame
            // (setting every letter's span again re-laid the text once per letter — the animation stuttered)
            final Spannable spannable = (Spannable) text;
            if (redrawTo <= spannable.length()) {
                try {
                    spannable.setSpan(redrawMarker, redrawFrom, redrawTo, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                } catch (Throwable ignore) {
                }
            }
        }
        redrawFrom = Integer.MAX_VALUE;
        redrawTo = -1;
        if (spans.isEmpty() && text instanceof Spannable) {
            ((Spannable) text).removeSpan(redrawMarker);
        }
        sweepStray(text);
        for (int i = ghosts.size() - 1; i >= 0; i--) {
            if (now - ghosts.get(i).startTime >= FADE_OUT_MS) {
                ghosts.remove(i);
            }
        }
        if (canInvalidateText()) {
            ((EditTextBoldCursor) view).invalidateForce(); // redraws the cached text without a layout pass
        } else {
            view.invalidate();
        }
        if (!spans.isEmpty() || !ghosts.isEmpty()) {
            view.postOnAnimation(tick);
        } else {
            ticking = false;
        }
    }

    /**
     * Draws the fading erased letters. The canvas must be in the coordinates the cursor is drawn in:
     * translated by the left padding and the top of the text.
     */
    public void drawGhosts(Canvas canvas) {
        if (ghosts.isEmpty()) {
            return;
        }
        final long now = SystemClock.uptimeMillis();
        ghostPaint.set(view.getPaint());
        final int color = view.getCurrentTextColor();
        final int accent = accent();
        final float size = ghostPaint.getTextSize();
        for (int i = 0; i < ghosts.size(); i++) {
            final Ghost ghost = ghosts.get(i);
            final float t = (now - ghost.startTime) / (float) FADE_OUT_MS;
            if (t < 0f) {
                // still waiting its turn: it stands where it was
                ghostPaint.setColor(color);
                canvas.drawText(ghost.text, ghost.x, ghost.baseline, ghostPaint);
                continue;
            }
            final float e = Math.min(1f, t);
            // a tiny lift as it comes loose, then gravity
            final float fall = size * (0.7f * e * e - 0.12f * (float) Math.sin(Math.PI * Math.min(1f, e * 2.2f)));
            final float fade = 1f - CubicBezierInterpolator.EASE_IN.getInterpolation(e);
            final float scale = 1f - 0.3f * CubicBezierInterpolator.EASE_OUT.getInterpolation(e);
            ghostPaint.setColor(androidx.core.graphics.ColorUtils.blendARGB(color, accent, Math.min(1f, e * 1.8f) * 0.55f));
            ghostPaint.setAlpha((int) (((color >>> 24) & 0xFF) * fade));
            final float width = ghostPaint.measureText(ghost.text);
            final float cx = ghost.x + width / 2f, cy = ghost.baseline - size / 3f;
            canvas.save();
            canvas.translate(ghost.drift * CubicBezierInterpolator.EASE_OUT.getInterpolation(e), fall);
            canvas.rotate(ghost.turn * e, cx, cy);
            canvas.scale(scale, scale, cx, cy);
            canvas.drawText(ghost.text, ghost.x, ghost.baseline, ghostPaint);
            canvas.restore();
        }
    }

    private boolean canInvalidateText() {
        return view instanceof EditTextBoldCursor && EditTextBoldCursor.canInvalidateTextDisplayList();
    }

    public boolean hasGhosts() {
        return !ghosts.isEmpty();
    }
}
