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
            } else if ((horizontalSpace(cp) || cp == '-') && inWord) {
                char next = join ? '-' : (cp == '-' ? ' ' : (char) cp);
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

    private static boolean horizontalSpace(int cp) {
        return Character.getType(cp) == Character.SPACE_SEPARATOR;
    }

    private static boolean whitespace(int cp) {
        return Character.isWhitespace(cp) || Character.isSpaceChar(cp);
    }

    private static boolean edgePunctuation(int cp) {
        int type = Character.getType(cp);
        return (type == Character.START_PUNCTUATION || type == Character.END_PUNCTUATION ||
                type == Character.INITIAL_QUOTE_PUNCTUATION || type == Character.FINAL_QUOTE_PUNCTUATION ||
                type == Character.OTHER_PUNCTUATION) && !wordPart(cp);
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

    /** Mirror native case-insensitive substring refresh gate, but only repair
     * a miss introduced by a separator correction. Empty keys already cause
     * a native full refresh; existing words continue through the original path. */
    public static boolean needsCorrectedRefresh(String raw,String corrected,String key) {
        return raw!=null && corrected!=null && raw.length()==corrected.length() &&
            !raw.equals(corrected) && key!=null && !key.isEmpty() &&
            !containsIgnoreCase(raw,key) && containsIgnoreCase(corrected,key);
    }

    private static boolean containsIgnoreCase(String text,String key) {
        for(int i=0;i<=text.length()-key.length();i++)
            if(text.regionMatches(true,i,key,0,key.length()))return true;
        return false;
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

    public static final class Range {
        public final int start, end;
        Range(int start, int end) { this.start = start; this.end = end; }
    }

    /**
     * Native text trimming uses Kotlin whitespace (isWhitespace OR isSpaceChar).
     * Align the complete paragraph, tolerating only outer whitespace and horizontal
     * whitespace presentation differences. Map both selection endpoints, never guess
     * a repeated substring or cross a changed letter, punctuation or paragraph break.
     */
    public static Range sourceRange(String expected, String displayed, int start, int end) {
        if (expected == null || displayed == null || start < 0 || end <= start || end > displayed.length()) return null;
        if (expected.equals(displayed)) return new Range(start, end);
        int el=0, er=expected.length(), dl=0, dr=displayed.length();
        while (el<er && whitespace(expected.charAt(el))) el++;
        while (er>el && whitespace(expected.charAt(er-1))) er--;
        while (dl<dr && whitespace(displayed.charAt(dl))) dl++;
        while (dr>dl && whitespace(displayed.charAt(dr-1))) dr--;
        start=Math.max(start,dl); end=Math.min(end,dr);
        if (start>=end) return null;
        int a=-1,z=-1,e=el,d=dl;
        while (true) {
            if (d==start) a=e;
            if (d==end) z=e;
            if (e==er || d==dr) break;
            char ec=expected.charAt(e), dc=displayed.charAt(d);
            if (horizontalSpace(ec) && horizontalSpace(dc)) {
                int ee=e+1, dd=d+1;
                while(ee<er && horizontalSpace(expected.charAt(ee))) ee++;
                while(dd<dr && horizontalSpace(displayed.charAt(dd))) dd++;
                // Inside a differently sized run, the selected edge is ambiguous.
                if (ee-e==dd-d) {
                    if(start>d && start<dd) a=e+start-d;
                    if(end>d && end<dd) z=e+end-d;
                }
                e=ee;d=dd;
            } else {
                if(ec!=dc)return null;
                e++;d++;
            }
        }
        return e==er && d==dr && a>=0 && z>a ? new Range(a,z) : null;
    }

    /** Ignore accidental outer whitespace or sentence punctuation, but never internal punctuation. */
    public static Range lexicalRange(String expected, Range r) {
        if (expected == null || r == null || r.start<0 || r.end>expected.length()) return null;
        int a=r.start,z=r.end;
        while(a<z) { int cp=expected.codePointAt(a); if(!whitespace(cp)&&!edgePunctuation(cp))break; a+=Character.charCount(cp); }
        while(z>a) { int cp=expected.codePointBefore(z); if(!whitespace(cp)&&!edgePunctuation(cp))break; z-=Character.charCount(cp); }
        return a<z ? new Range(a,z) : null;
    }

    /** Compatibility helper for original host-side tests and callers. */
    public static int sourceOffset(String expected, String displayed, int start, int end) {
        Range r=sourceRange(expected,displayed,start,end);
        return r==null || r.end-r.start!=end-start ? -1 : r.start;
    }
}
