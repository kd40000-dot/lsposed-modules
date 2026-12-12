package io.github.smartbookphrase;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Match complete learned expressions, including hyphenated compounds, without changing text. */
public final class PhraseHighlightPolicy {
    private PhraseHighlightPolicy() {}

    public static final class Match {
        public final int start, end;
        Match(int start, int end) { this.start = start; this.end = end; }
    }

    /** Hyphen-only compounds are single native words, but require our overlay when dictionary
     * phrase rendering takes precedence. Keep ordinary single words native. */
    public static boolean isHighlightable(String text) {
        if (PhrasePolicy.isPhrase(text)) return true;
        if (text == null) return false;
        String spaced=text.replace('-', ' ').replace('\u2010', ' ').replace('\u2011', ' ');
        // A hyphen-only word must have a lexical component on both sides of each separator.
        return !spaced.contains("  ") && PhrasePolicy.isPhrase(spaced);
    }

    /** A native clickable span supplies its own selection key. Only trust a complete
     * compound whose visible range agrees with that key apart from space/hyphen
     * presentation. This is not a general alias lookup in the learned repository. */
    public static boolean matchesNativeRange(String text, int start, int end, String key) {
        if (text == null || key == null || start < 0 || end <= start || end > text.length()
                || !isHighlightable(key)) return false;
        if (start > 0 && wordPart(text.codePointBefore(start))) return false;
        if (end < text.length() && wordPart(text.codePointAt(end))) return false;
        String displayed = text.substring(start, end);
        if (!isHighlightable(displayed)) return false;
        return separatorForm(displayed).equals(separatorForm(key));
    }

    private static String separatorForm(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i=0;i<s.length();) {
            int cp=s.codePointAt(i); i+=Character.charCount(cp);
            if (cp=='-' || cp==0x2010 || cp==0x2011 || cp=='\t' ||
                    Character.getType(cp)==Character.SPACE_SEPARATOR) out.append(' ');
            else out.appendCodePoint(cp);
        }
        return out.toString().toLowerCase(Locale.ROOT);
    }

    /** Native learned-word keys are lowercased with Locale.ROOT. */
    public static List<Match> find(String text, Object[] learned) {
        List<Match> result = new ArrayList<>();
        if (text == null || text.isEmpty() || learned == null) return result;
        for (Object value : learned) {
            if (!(value instanceof String)) continue;
            String phrase = (String) value;
            if (!isHighlightable(phrase) || phrase.length() > text.length()) continue;
            String key = phrase.toLowerCase(Locale.ROOT);
            for (int start = 0; start <= text.length() - phrase.length(); start++) {
                int end = start + phrase.length();
                if (start > 0 && wordPart(text.codePointBefore(start))) continue;
                if (end < text.length() && wordPart(text.codePointAt(end))) continue;
                if (!text.regionMatches(true, start, phrase, 0, phrase.length())) continue;
                if (!key.equals(text.substring(start, end).toLowerCase(Locale.ROOT))) continue;
                result.add(new Match(start, end));
            }
        }
        // Overlapping learned expressions may legitimately share characters. Leave
        // their ranges separate so the native repository can validate each one.
        return result;
    }

    private static boolean wordPart(int cp) {
        int type = Character.getType(cp);
        return Character.isLetterOrDigit(cp) || type == Character.NON_SPACING_MARK ||
                type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK ||
                cp == '-' || cp == 0x2010 || cp == 0x2011 || cp == '\'' || cp == 0x2019 ||
                cp == '_';
    }
}
