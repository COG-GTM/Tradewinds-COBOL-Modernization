package com.kestrelbank.core.screen;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** GnuCOBOL / CICS-stub data semantics the BMS programs rely on (verified against the legacy harness). */
final class Cobol {

    static final char LOW = '\0';

    private Cobol() {
    }

    /** Alphanumeric MOVE into a PIC X(n): left-justified, space padded, truncated. */
    static String alpha(String value, int length) {
        String v = value == null ? "" : value;
        if (v.length() >= length) {
            return v.substring(0, length);
        }
        return v + " ".repeat(length - v.length());
    }

    /** How the legacy harness decodes alphanumerics: trailing spaces and low-values removed. */
    static String rtrim(String s) {
        int end = s.length();
        while (end > 0 && (s.charAt(end - 1) == ' ' || s.charAt(end - 1) == LOW)) {
            end--;
        }
        return s.substring(0, end);
    }

    /** The stub's {@code emit_value}: escapes, stops after ~500 output chars, trims trailing spaces. */
    static String escape(String data) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < data.length() && b.length() < 500; i++) {
            char c = data.charAt(i);
            if (c == '\\') {
                b.append("\\\\");
            } else if (c < 32 || c > 126) {
                b.append(String.format("\\x%02x", (int) c));
            } else {
                b.append(c);
            }
        }
        int end = b.length();
        while (end > 0 && b.charAt(end - 1) == ' ') {
            end--;
        }
        return b.substring(0, end);
    }

    /** {@code EXEC CICS BIF DEEDIT}: keep the digits, right-justified, zero-filled. */
    static String deedit(String field) {
        String digits = field.chars().filter(c -> c >= '0' && c <= '9')
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
        return "0".repeat(field.length() - digits.length()) + digits;
    }

    /** The COBOL NUMERIC class test on an alphanumeric item. */
    static boolean numeric(String s) {
        return !s.isEmpty() && s.chars().allMatch(c -> c >= '0' && c <= '9');
    }

    /** {@code MOVE value TO PIC +9(10).99}. */
    static String balance(BigDecimal value) {
        String sign = value.signum() < 0 ? "-" : "+";
        return sign + picture(value.abs(), 10, 2);
    }

    /** {@code MOVE value TO PIC 9(n).9(m)} (or {@code 9(n)} when {@code scale} is 0), truncating. */
    static String picture(BigDecimal value, int integerDigits, int scale) {
        String digits = value.abs().movePointRight(scale).setScale(0, RoundingMode.DOWN).toBigInteger().toString();
        int width = integerDigits + scale;
        digits = digits.length() >= width ? digits.substring(digits.length() - width)
                : "0".repeat(width - digits.length()) + digits;
        return scale == 0 ? digits : digits.substring(0, integerDigits) + "." + digits.substring(integerDigits);
    }

    /** {@code MOVE COMP-1/COMP-2 TO fixed point}: the binary value truncated (GnuCOBOL does not round). */
    static BigDecimal fixed(double value, int scale) {
        return new BigDecimal(value).setScale(scale, RoundingMode.DOWN);
    }

    /** {@code FUNCTION NUMVAL}: optional sign (leading or trailing, CR/DB), digits, one point. */
    static BigDecimal numval(String s) {
        String t = s.replace(LOW, ' ').trim();
        boolean negative = false;
        if (t.endsWith("CR") || t.endsWith("DB")) {
            negative = true;
            t = t.substring(0, t.length() - 2).trim();
        } else if (t.endsWith("-") || t.endsWith("+")) {
            negative = t.endsWith("-");
            t = t.substring(0, t.length() - 1).trim();
        } else if (t.startsWith("-") || t.startsWith("+")) {
            negative = t.startsWith("-");
            t = t.substring(1).trim();
        }
        if (!t.matches("\\d*\\.?\\d*") || t.replace(".", "").isEmpty()) {
            return BigDecimal.ZERO;
        }
        BigDecimal v = new BigDecimal(t.startsWith(".") ? "0" + t : t.endsWith(".") ? t + "0" : t);
        return negative ? v.negate() : v;
    }

    /** {@code INSPECT x TALLYING n FOR ALL c} summed over every character in {@code chars}. */
    static int tally(String s, String chars) {
        return (int) s.chars().filter(c -> chars.indexOf(c) >= 0).count();
    }
}
