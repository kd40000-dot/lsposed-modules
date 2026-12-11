import io.github.smartbookphrase.PhrasePolicy;
public final class PhrasePolicyTest {
    static int checks;
    static void expect(boolean expected, String s) {
        checks++;
        if (PhrasePolicy.isPhrase(s) != expected) throw new AssertionError("Unexpected result: " + s);
    }
    public static void main(String[] args) {
        for (String s : new String[]{"văn phòng", "cảnh sát viên", "police officer", "as a matter of fact", "không thể tránh khỏi", "l'homme politique", "state-of-the-art design", "va\u0306n pho\u0300ng", "văn\u00a0phòng", "văn\u202fphòng", "two  words", "năm 2026 mới", "مرحبا بالعالم"}) expect(true,s);
        for (String s : new String[]{null,"","điên","cảnh-sát-viên","police-officer","a"," ","  văn phòng","văn phòng ","văn\nphòng","hello, world","one - two","one two.","123 456","a -b","a b-","a 😃"}) expect(false,s);
        StringBuilder b = new StringBuilder("word"); for (int i=0;i<1000;i++) b.append(" word"); expect(true,b.toString());
        System.out.println("PASS: " + checks + " phrase eligibility tests");
    }
}
