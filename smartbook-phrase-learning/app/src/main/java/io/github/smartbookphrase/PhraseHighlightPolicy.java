package io.github.smartbookphrase;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Match complete, ordinary-space learned expressions without altering source text. */
public final class PhraseHighlightPolicy {
    private PhraseHighlightPolicy() {}

    public static final class Match {
        public final int start, end;
        Match(int start, int end) { this.start = start; this.end = end; }
    }

    /** Native learned-word keys are lowercased with Locale.ROOT. */
    public static List<Match> find(String text, Object[] learned) {
        List<Match> result = new ArrayList<>();
        if (text == null || text.isEmpty() || learned == null) return result;
        for (Object value : learned) {
            if (!(value instanceof String)) continue;
            String phrase = (String) value;
            if (!PhrasePolicy.isPhrase(phrase) || phrase.length() > text.length()) continue;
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
