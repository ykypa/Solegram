/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Solegram: the calculator of the message field: «итого 128*8 =» → «1024». It answers only when the text before the caret
 * ends with «=» and the line ends with a whole expression that has at least one operation, so dates, phone numbers, scores and
 * ranges never bring it up; anything doubtful (a piece of a longer broken expression, a word glued to a number) gives no answer
 * rather than a wrong one. Everything is bounded: the length, the digits, the powers.
 * Plain Java on purpose: it is tested off the phone.
 */
public final class SolegramCalc {

    private SolegramCalc() {
    }

    /** the longest expression, in characters */
    private static final int MAX_LENGTH = 120;
    private static final int MAX_EDGE_SPACES = 16;
    /** digits before the separator a number may have on the way, and after it */
    private static final int MAX_INT_DIGITS = 36;
    private static final int MAX_SCALE = 100;
    private static final int MAX_POWER = 999;
    /** digits after the separator in the answer: after a division, and when it is exact */
    private static final int SCALE_DIVIDED = 8;
    private static final int SCALE_EXACT = 12;
    private static final MathContext DIVISION = new MathContext(50, RoundingMode.HALF_UP);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** The cheap question asked on every change: does the text end with «=» (spaces after it do not count)? */
    public static boolean asks(CharSequence text) {
        return equalsSign(text) > 0;
    }

    private static int equalsSign(CharSequence text) {
        if (text == null) {
            return -1;
        }
        int i = text.length() - 1;
        for (int spaces = 0; i >= 0 && isSpace(text.charAt(i)); i--) {
            if (++spaces > MAX_EDGE_SPACES) {
                return -1;
            }
        }
        return i >= 0 && text.charAt(i) == '=' ? i : -1;
    }

    /** The answer for the text before the caret, or null. */
    public static String solve(CharSequence textBeforeCaret) {
        return solve(textBeforeCaret, '.');
    }

    /** @param separator the decimal separator of the answer when the expression has none of its own */
    public static String solve(CharSequence textBeforeCaret, char separator) {
        int end = equalsSign(textBeforeCaret);
        if (end <= 0) {
            return null;
        }
        // the current line, no more than an expression may have
        int from = end;
        while (from > 0 && end - from < MAX_LENGTH && !isLineBreak(textBeforeCaret.charAt(from - 1))) {
            from--;
        }
        final boolean cut = from > 0 && !isLineBreak(textBeforeCaret.charAt(from - 1));
        final String s = textBeforeCaret.subSequence(from, end).toString();
        end = s.length();
        while (end > 0 && isSpace(s.charAt(end - 1))) {
            end--;
        }
        // the run of characters an expression can be made of, right before «=»
        int run = end;
        while (run > 0 && isArithmetic(s.charAt(run - 1))) {
            run--;
        }
        if (run == end || cut && run == 0) {
            return null;
        }
        // from the left: the first start that reads to the end is the longest expression
        final Parser parser = new Parser(s, end);
        for (int start = run; start < end; start++) {
            final char c = s.charAt(start);
            if (!(isDigit(c) || c == '(' || isMinus(c)) || !startsClean(s, run, start)) {
                continue;
            }
            if (parser.read(start, false) == null || parser.operations == 0) {
                continue;
            }
            parser.separator = separator;
            final BigDecimal value = parser.read(start, true);
            return value == null ? null : format(value, parser.divided, parser.separator);
        }
        return null;
    }

    private static String format(BigDecimal value, boolean divided, char separator) {
        if (value.signum() == 0) {
            return "0";
        }
        BigDecimal v = value.stripTrailingZeros();
        if (v.scale() > (divided ? SCALE_DIVIDED : SCALE_EXACT)) {
            v = v.setScale(SCALE_DIVIDED, RoundingMode.HALF_UP);
            if (v.signum() == 0) {
                return null; // too small to show: «0» would be wrong
            }
            v = v.stripTrailingZeros();
        }
        final String out = v.toPlainString();
        return separator == ',' ? out.replace('.', ',') : out;
    }

    // region What stands before the expression

    /**
     * Whether an expression may start at {@code start}: not in the middle of a number or a word («A4*2»), and not as the
     * tail of something that could not be read («7/*3+2», «01.02.2026+5», «2*(5*3»). A list's «1) 5*3», a dash or a bullet
     * before it («Цена - 5*3») is fine.
     */
    private static boolean startsClean(String s, int run, int start) {
        final boolean minus = isMinus(s.charAt(start));
        if (minus && (start + 1 >= s.length() || isSpace(s.charAt(start + 1)))) {
            return false; // «- 5*3»: a dash, not a sign
        }
        int p = start - 1;
        while (p >= 0 && isSpace(s.charAt(p))) {
            p--;
        }
        if (p < 0) {
            return true;
        }
        final boolean glued = p == start - 1;
        final char c = s.charAt(p);
        if (isDigit(c)) {
            if (glued || minus) {
                return false;
            }
            // «+7 999 123-45-67», «5*3 128-7»: the digits before belong to something with an operation or a bracket
            int q = p;
            while (q >= 0 && (isDigit(s.charAt(q)) || isSpace(s.charAt(q)))) {
                q--;
            }
            if (q >= 0 && (isOperator(s.charAt(q)) || s.charAt(q) == '(' || s.charAt(q) == ')')) {
                return false;
            }
            // «1000 000*5»: the tail of an oddly grouped number
            return !(s.charAt(start) == '0' && start + 1 < s.length() && isDigit(s.charAt(start + 1)));
        }
        if (isCross(c)) { // x: an operation after a number, a letter otherwise
            return !glued && !endsOperand(s, p);
        }
        if (Character.isLetter(c) || c == '.' || c == ',' || c == '%') {
            return !glued && !(minus && c == '%');
        }
        if (c == ')') {
            return !glued && !opensInside(s, run, p);
        }
        if (c == '(') {
            return p == 0 || !Character.isLetterOrDigit(s.charAt(p - 1)) && afterText(s, p);
        }
        if (c == ':') { // «10:2*3», «12:30+15»; not «№5: 128*8»
            return !(p > 0 && (glued && isDigit(s.charAt(p - 1)) || !glued && isSpace(s.charAt(p - 1)) && endsOperand(s, p)));
        }
        if (isOperator(c)) { // a bullet or a dash before the expression
            return !glued && afterText(s, p);
        }
        return true;
    }

    /** A bracket, a dash or a bullet of the text, «(5*3», «Цена - 5*3», not of a broken expression, «2*(5*3». */
    private static boolean afterText(String s, int at) {
        int p = at - 1;
        while (p >= 0 && isSpace(s.charAt(p))) {
            p--;
        }
        return p < 0 || !isArithmetic(s.charAt(p)) || isCross(s.charAt(p)) && !endsOperand(s, p);
    }

    /** Whether a number or a closed bracket stands before {@code at}. */
    private static boolean endsOperand(String s, int at) {
        int p = at - 1;
        while (p >= 0 && isSpace(s.charAt(p))) {
            p--;
        }
        return p >= 0 && (isDigit(s.charAt(p)) || s.charAt(p) == ')' || s.charAt(p) == '%');
    }

    private static boolean opensInside(String s, int run, int closing) {
        int depth = 0;
        for (int i = closing; i >= run; i--) {
            final char c = s.charAt(i);
            if (c == ')') {
                depth++;
            } else if (c == '(' && --depth == 0) {
                return true;
            }
        }
        return false;
    }
    // endregion

    // region Characters

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\u00A0' || c == '\u2009' || c == '\u202F';
    }

    private static boolean isLineBreak(char c) {
        return c == '\n' || c == '\r' || c == '\u2028';
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isMinus(char c) {
        return c == '-' || c == '\u2212' || c == '\u2013';
    }

    /** Latin and Cyrillic x */
    private static boolean isCross(char c) {
        return c == 'x' || c == 'X' || c == '\u0445' || c == '\u0425';
    }

    private static boolean isTimes(char c) {
        return c == '*' || c == '\u00D7' || c == '\u00B7' || c == '\u22C5';
    }

    private static boolean isDivide(char c) {
        return c == '/' || c == '\u00F7' || c == '\u2215';
    }

    private static boolean isOperator(char c) {
        return c == '+' || c == '^' || isMinus(c) || isTimes(c) || isDivide(c);
    }

    private static boolean isArithmetic(char c) {
        return isDigit(c) || isSpace(c) || isOperator(c) || isCross(c) || c == '(' || c == ')' || c == '.' || c == ',' || c == '%';
    }
    // endregion

    /** The expression can't be read or counted. */
    private static final class Fail extends RuntimeException {
        static final Fail INSTANCE = new Fail();

        private Fail() {
            super(null, null, false, false);
        }
    }

    /**
     * Reads one expression from a start to the end of the text. Without {@code count} it only checks that it is one (numbers
     * are not made), so trying every start costs nothing.
     */
    private static final class Parser {
        private final String s;
        private final int end;
        private int pos;
        private boolean count;
        /** the last term was a bare percentage: «200+10%» takes it from what is on its left */
        private boolean percent;

        int operations;
        boolean divided;
        char separator;

        Parser(String s, int end) {
            this.s = s;
            this.end = end;
        }

        BigDecimal read(int start, boolean count) {
            this.pos = start;
            this.count = count;
            this.percent = false;
            this.operations = 0;
            this.divided = false;
            try {
                final BigDecimal value = sum();
                return pos == end ? value : null;
            } catch (Fail | ArithmeticException e) {
                return null;
            }
        }

        private char peek() {
            while (pos < end && isSpace(s.charAt(pos))) {
                pos++;
            }
            return pos < end ? s.charAt(pos) : 0;
        }

        private BigDecimal sum() {
            BigDecimal left = product();
            while (true) {
                final char c = peek();
                if (c != '+' && !isMinus(c)) {
                    return left;
                }
                pos++;
                operations++;
                BigDecimal right = product();
                if (count) {
                    if (percent) {
                        right = bound(left.multiply(right));
                    }
                    left = bound(c == '+' ? left.add(right) : left.subtract(right));
                }
            }
        }

        private BigDecimal product() {
            BigDecimal left = signed();
            while (true) {
                final char c = peek();
                final boolean cross = isCross(c);
                if (!cross && !isTimes(c) && !isDivide(c)) {
                    return left;
                }
                pos++;
                operations++;
                if (cross) { // a letter counts only between numbers
                    final char next = peek();
                    if (!isDigit(next) && next != '(') {
                        throw Fail.INSTANCE;
                    }
                }
                final BigDecimal right = signed();
                percent = false;
                if (count) {
                    left = isDivide(c) ? divide(left, right) : bound(left.multiply(right));
                }
            }
        }

        private BigDecimal signed() {
            if (isMinus(peek())) {
                pos++;
                return power().negate(); // -2^2 = -4
            }
            return power();
        }

        private BigDecimal power() {
            final BigDecimal base = percented();
            if (peek() != '^') {
                return base;
            }
            pos++;
            operations++;
            final BigDecimal exponent = signed(); // 2^3^2 = 2^9
            percent = false;
            return count ? pow(base, exponent) : base;
        }

        private BigDecimal percented() {
            final BigDecimal value = atom();
            percent = peek() == '%';
            if (!percent) {
                return value;
            }
            pos++;
            return count ? bound(value.divide(HUNDRED)) : value;
        }

        private BigDecimal atom() {
            final char c = peek();
            if (c == '(') {
                pos++;
                final BigDecimal value = sum();
                if (peek() != ')') {
                    throw Fail.INSTANCE;
                }
                pos++;
                return value;
            }
            if (!isDigit(c)) {
                throw Fail.INSTANCE;
            }
            return number();
        }

        private int digits() {
            final int from = pos;
            while (pos < end && isDigit(s.charAt(pos))) {
                pos++;
            }
            return pos - from;
        }

        private boolean digitAt(int i) {
            return i < end && isDigit(s.charAt(i));
        }

        private BigDecimal number() {
            final int from = pos;
            final int first = digits();
            boolean grouped = false;
            if (first <= 3 && s.charAt(from) != '0') {
                // «12 500»: thousands apart by single spaces
                while (pos < end && isSpace(s.charAt(pos)) && digitAt(pos + 1) && digitAt(pos + 2) && digitAt(pos + 3) && !digitAt(pos + 4)) {
                    pos += 4;
                    grouped = true;
                }
            }
            if (pos < end && (s.charAt(pos) == '.' || s.charAt(pos) == ',') && digitAt(pos + 1)) {
                final char mark = s.charAt(pos);
                pos++;
                final int fraction = pos;
                if (digits() == 3 && s.charAt(from) != '0' && s.startsWith("000", fraction)) {
                    throw Fail.INSTANCE; // «1,000*5»: one or a thousand?
                }
                separator = mark;
            }
            if (!count) {
                return BigDecimal.ONE;
            }
            String text = s.substring(from, pos).replace(',', '.');
            if (grouped) {
                final StringBuilder b = new StringBuilder(text.length());
                for (int i = 0; i < text.length(); i++) {
                    if (!isSpace(text.charAt(i))) {
                        b.append(text.charAt(i));
                    }
                }
                text = b.toString();
            }
            return bound(new BigDecimal(text));
        }

        private BigDecimal divide(BigDecimal a, BigDecimal b) {
            if (b.signum() == 0) {
                throw Fail.INSTANCE;
            }
            divided = true;
            return bound(a.divide(b, DIVISION));
        }

        private BigDecimal pow(BigDecimal base, BigDecimal exponent) {
            if (exponent.abs().compareTo(BigDecimal.valueOf(MAX_POWER)) > 0) {
                throw Fail.INSTANCE;
            }
            final int n = exponent.intValueExact(); // a fraction: ArithmeticException
            if (base.signum() == 0) {
                if (n <= 0) {
                    throw Fail.INSTANCE;
                }
                return BigDecimal.ZERO;
            }
            BigDecimal result = BigDecimal.ONE;
            BigDecimal b = base;
            for (int k = Math.abs(n); k != 0; ) {
                if ((k & 1) != 0) {
                    result = bound(result.multiply(b));
                }
                k >>= 1;
                if (k != 0) {
                    b = bound(b.multiply(b));
                }
            }
            return n < 0 ? divide(BigDecimal.ONE, result) : result;
        }

        /** Keeps a number in size: too big fails, too many digits after the separator are rounded off. */
        private BigDecimal bound(BigDecimal v) {
            if (v.signum() == 0) {
                return BigDecimal.ZERO;
            }
            if ((long) v.precision() - v.scale() > MAX_INT_DIGITS) {
                throw Fail.INSTANCE;
            }
            if (v.scale() > MAX_SCALE) {
                v = v.setScale(MAX_SCALE, RoundingMode.HALF_UP);
                divided = true;
                if (v.signum() == 0) {
                    throw Fail.INSTANCE;
                }
            }
            return v;
        }
    }
}
