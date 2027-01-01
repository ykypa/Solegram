/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Editable;
import android.text.Layout;
import android.text.TextPaint;
import android.view.MotionEvent;

import com.solegram.messenger.SolegramCalc;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.EditTextBoldCursor;

import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Solegram: the answer of an expression typed in the message field («128*8 =»), in grey right after the caret. It is only drawn: it
 * becomes a part of the text when it is tapped. The field calls {@link #update()} when its text or selection changes (the
 * text is only read there), {@link #draw} at the end of its onDraw and {@link #onTouch} first in its onTouchEvent.
 */
public final class SolegramCalcHint {

    private static final long FADE_MS = 150;
    /** a keyboard moves the caret in steps: the same answer back within this time does not fade in again */
    private static final long BLINK_MS = 100;

    private final EditTextBoldCursor field;
    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    /** what is drawn and goes into the text (with a space before it when «=» has one too); null = nothing */
    private String shown;
    /** the length of the text the answer belongs to */
    private int textLength;
    private long shownAt;
    private String hidden;
    private long hiddenAt;

    private float width;
    private float measuredSize;
    private Typeface measuredFace;

    /** where it was drawn last, in the field's scrolled coordinates, a bit bigger for the finger */
    private final RectF place = new RectF();
    private boolean placed;

    private boolean tapping;
    private float downX, downY;

    public SolegramCalcHint(EditTextBoldCursor field) {
        this.field = field;
    }

    /** The text or the selection changed. Never changes the text. */
    public void update() {
        final CharSequence text = field.getText();
        final int length = text == null ? 0 : text.length();
        String next = null;
        if (length > 0 && field.getSelectionStart() == length && field.getSelectionEnd() == length && SolegramCalc.asks(text)) {
            next = SolegramCalc.solve(text, separator());
            // «128*8 =» is written with spaces: so is its answer
            if (next != null && length > 1 && text.charAt(length - 1) == '=' && text.charAt(length - 2) == ' ') {
                next = " " + next;
            }
        }
        textLength = length;
        if (next == null ? shown == null : next.equals(shown)) {
            return;
        }
        final long now = SystemClock.uptimeMillis();
        if (next == null) {
            hidden = shown;
            hiddenAt = now;
        } else if (!next.equals(hidden) || now - hiddenAt > BLINK_MS) {
            shownAt = now;
        }
        shown = next;
        measuredSize = 0;
        placed = false;
        field.invalidate();
    }

    private static char separator() {
        final Locale locale = LocaleController.getInstance().getCurrentLocale();
        return DecimalFormatSymbols.getInstance(locale != null ? locale : Locale.getDefault()).getDecimalSeparator() == ',' ? ',' : '.';
    }

    /** Whether the answer still belongs to what is in the field, with the caret at its end. */
    private boolean current() {
        return shown != null && field.length() == textLength && field.getSelectionStart() == textLength && field.getSelectionEnd() == textLength;
    }

    /** @param canvas the field's own canvas, after its text */
    public void draw(Canvas canvas) {
        placed = false;
        if (!current() || !field.isFocused()) {
            return;
        }
        final Layout layout = field.getLayout();
        if (layout == null || layout.getText().length() != textLength) {
            return;
        }
        final int line = layout.getLineForOffset(textLength);
        if (layout.getParagraphDirection(line) != Layout.DIR_LEFT_TO_RIGHT) {
            return;
        }
        final TextPaint fieldPaint = field.getPaint();
        if (measuredSize != fieldPaint.getTextSize() || measuredFace != fieldPaint.getTypeface()) {
            paint.set(fieldPaint);
            paint.setShader(null);
            measuredSize = fieldPaint.getTextSize();
            measuredFace = fieldPaint.getTypeface();
            width = paint.measureText(shown);
        }
        // past the caret, unless a space already keeps it clear
        final float x = layout.getPrimaryHorizontal(textLength) + (shown.charAt(0) == ' ' ? 0 : dp(3));
        if (x + width > layout.getWidth()) {
            return;
        }
        final float left = field.getTotalPaddingLeft() + x;
        final float top = field.getTotalPaddingTop() + field.getOffsetY();

        final float t = Math.max(0f, Math.min(1f, (SystemClock.uptimeMillis() - shownAt) / (float) FADE_MS));
        final int color = field.getHintColor();
        paint.setColor(color);
        paint.setAlpha((int) (Color.alpha(color) * CubicBezierInterpolator.EASE_OUT.getInterpolation(t)));

        // a long text scrolls inside the field: the answer stays within it, as the text does
        final int scroll = field.getScrollY();
        final boolean clip = scroll != 0 || field.canScrollVertically(1);
        if (clip) {
            canvas.save();
            canvas.clipRect(-dp(3), scroll, field.getWidth(), scroll + field.getHeight());
        }
        canvas.drawText(shown, left, top + layout.getLineBaseline(line), paint);
        if (clip) {
            canvas.restore();
        }

        place.set(left, top + layout.getLineTop(line) - dp(8), left + Math.max(width, dp(28)) + dp(10), top + layout.getLineBottom(line) + dp(8));
        placed = true;
        if (t < 1f) {
            field.postInvalidateOnAnimation();
        }
    }

    /**
     * Follows the finger without taking the gesture from the field (scrolling, a long press work as before).
     *
     * @return true when this event ends a tap on the answer: the field then gets a CANCEL instead of it, and {@link #accept()}
     */
    public boolean onTouch(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                tapping = placed && current() && place.contains(downX + field.getScrollX(), downY + field.getScrollY());
                return false;
            case MotionEvent.ACTION_MOVE:
                if (tapping && (Math.abs(event.getX() - downX) > AndroidUtilities.touchSlop || Math.abs(event.getY() - downY) > AndroidUtilities.touchSlop)) {
                    tapping = false;
                }
                return false;
            case MotionEvent.ACTION_UP:
                final boolean tap = tapping && current()
                    && event.getEventTime() - event.getDownTime() < android.view.ViewConfiguration.getLongPressTimeout();
                tapping = false;
                return tap;
            default: // a second finger, a cancel
                tapping = false;
                return false;
        }
    }

    /** Puts the answer into the text as if it was typed, the caret after it. Only from a tap, never from a text watcher. */
    public void accept() {
        if (!current()) {
            return;
        }
        final String answer = shown;
        try {
            // the keyboard may still be composing the expression: it must not take the answer for a part of its word
            field.clearComposingText();
            final Editable text = field.getText();
            text.insert(text.length(), answer);
            field.setSelection(field.length());
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }
}
