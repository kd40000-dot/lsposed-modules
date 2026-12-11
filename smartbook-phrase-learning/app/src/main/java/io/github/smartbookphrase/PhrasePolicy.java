package io.github.smartbookphrase;

/** Recognize a multi-part selection without changing its text or imposing a word count limit. */
public final class PhrasePolicy {
    private PhrasePolicy() {}

    public static boolean isPhrase(String text) {
        if (text == null || text.isEmpty()) return false;
        int words = 0;
        boolean inWord = false;
        boolean letter = false;
        boolean anyLetter = false;
        boolean separator = false;
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            // Horizontal whitespace only: do not group across paragraph/newline boundaries.
            if (cp == ' ' || cp == '\t' || Character.getType(cp) == Character.SPACE_SEPARATOR) {
                if (inWord) {
                    if (separator) return false;
                    words++;
                    inWord = false;
                    letter = false;
                } else if (words == 0) return false;
                continue;
            }
            int kind = Character.getType(cp);
            if (Character.isLetter(cp)) {
                inWord = true; letter = true; anyLetter = true; separator = false;
            } else if (kind == Character.NON_SPACING_MARK || kind == Character.COMBINING_SPACING_MARK || kind == Character.ENCLOSING_MARK) {
                if (!letter || separator) return false;
            } else if (cp == '-' || cp == '\'' || cp == 0x2019 || cp == 0x2010 || cp == 0x2011) {
                if (!letter || separator) return false;
                separator = true;
            } else if (Character.isDigit(cp)) {
                if (separator) return false;
                inWord = true;
            } else return false;
        }
        return inWord && anyLetter && !separator && words >= 1;
    }
}
