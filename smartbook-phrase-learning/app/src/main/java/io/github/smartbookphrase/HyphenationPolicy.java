package io.github.smartbookphrase;

import java.util.ArrayList;
import java.util.List;

/** Length-preserving separator corrections. Never edits letters or crosses paragraphs. */
public final class HyphenationPolicy {
    private HyphenationPolicy() {}

    public static String replacement(String s, boolean join) {
        if (s == null || s.isEmpty()) return null;
        boolean inWord = false, change = false;
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length();) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetterOrDigit(cp)) {
                inWord = true;
                out.appendCodePoint(cp);
            } else if (mark(cp) && inWord) {
                out.appendCodePoint(cp);
            } else if ((cp == ' ' || cp == '-') && inWord) {
                char next = join ? '-' : ' ';
                change |= cp != next;
                out.append(next);
                inWord = false;
            } else if ((cp == '\'' || cp == 0x2019) && inWord) {
                out.appendCodePoint(cp);
                inWord = false;
            } else return null;
        }
        return inWord && change ? out.toString() : null;
    }

    private static boolean mark(int cp) {
        int kind = Character.getType(cp);
        return kind == Character.NON_SPACING_MARK || kind == Character.COMBINING_SPACING_MARK ||
                kind == Character.ENCLOSING_MARK;
    }

    private static boolean wordPart(int cp) {
        return Character.isLetterOrDigit(cp) || mark(cp) || cp == '-' ||
                cp == 0x2010 || cp == 0x2011 || cp == '\'' || cp == 0x2019 || cp == '_';
    }

    public static boolean matches(String text, int start, String from) {
        if (text == null || from == null || from.isEmpty() || start < 0 ||
                start > text.length() - from.length()) return false;
        int end = start + from.length();
        return (start == 0 || !wordPart(text.codePointBefore(start))) &&
               (end == text.length() || !wordPart(text.codePointAt(end))) &&
               text.regionMatches(true, start, from, 0, from.length());
    }

    public static final class Rule {
        public final String from, to, chapter, fingerprint;
        public final int paragraph, offset;
        public Rule(String from, String to, String chapter, int paragraph, String fingerprint, int offset) {
            if (from == null || to == null ||
                (!to.equals(replacement(from, true)) && !to.equals(replacement(from, false))))
                throw new IllegalArgumentException("Invalid separator correction");
            if (chapter != null && (paragraph < 0 || offset < 0 || fingerprint == null))
                throw new IllegalArgumentException("Invalid occurrence anchor");
            this.from = from; this.to = to; this.chapter = chapter;
            this.paragraph = paragraph; this.fingerprint = fingerprint; this.offset = offset;
        }
        public boolean wholeBook() { return chapter == null; }
    }

    public static String apply(String raw, String chapter, int paragraph, String fingerprint, List<Rule> rules) {
        if (raw == null || rules.isEmpty()) return raw;
        StringBuilder out = new StringBuilder(raw);
        for (Rule r : rules) {
            String current = out.toString();
            if (r.wholeBook()) {
                for (int i = 0; i <= current.length() - r.from.length(); i++) {
                    if (matches(current, i, r.from)) {
                        change(out, i, r);
                        i += r.from.length() - 1;
                    }
                }
            } else if (r.chapter.equals(chapter) && r.paragraph == paragraph &&
                    r.fingerprint.equals(fingerprint) && matches(current, r.offset, r.from)) {
                change(out, r.offset, r);
            }
        }
        return out.toString();
    }

    private static void change(StringBuilder out, int start, Rule r) {
        for (int i = 0; i < r.from.length(); i++) {
            if (r.from.charAt(i) != r.to.charAt(i)) out.setCharAt(start + i, r.to.charAt(i));
        }
    }

    /** Map a selection only when the rendered paragraph is identical apart from edge trim. */
    public static int sourceOffset(String expected, String displayed, int start, int end) {
        if (expected == null || displayed == null || start < 0 || end <= start || end > displayed.length()) return -1;
        if (expected.equals(displayed)) return start;
        int left = 0, right = expected.length();
        while (left < right && Character.isWhitespace(expected.charAt(left))) left++;
        while (right > left && Character.isWhitespace(expected.charAt(right - 1))) right--;
        return expected.substring(left, right).equals(displayed) ? left + start : -1;
    }
}
