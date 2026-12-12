import io.github.smartbookphrase.PhraseHighlightPolicy;
import java.util.List;
public final class PhraseHighlightPolicyTest {
    private static int checks;
    private static void expect(String text, String phrase, int... positions) {
        checks++;
        List<PhraseHighlightPolicy.Match> matches = PhraseHighlightPolicy.find(text, new Object[]{phrase});
        if (matches.size()*2 != positions.length) throw new AssertionError("Wrong number of matches: "+text);
        for (int i=0;i<matches.size();i++) {
            if (matches.get(i).start!=positions[i*2] || matches.get(i).end!=positions[i*2+1])
                throw new AssertionError("Wrong range: "+text);
        }
    }
    private static void nativeRange(boolean expected,String text,int start,int end,String key) {
        checks++;
        if (PhraseHighlightPolicy.matchesNativeRange(text,start,end,key)!=expected)
            throw new AssertionError("Wrong native range result: "+text);
    }
    public static void main(String[] args) {
        expect("MẸ KIẾP!", "mẹ kiếp", 0, 7);
        expect("mẹ kiếp, mẹ kiếp.", "mẹ kiếp", 0, 7, 9, 16);
        expect("mẹ và kiếp", "mẹ kiếp");
        expect("mẹ-kiếp", "mẹ kiếp");
        expect("chúng-tôi, Chúng-tôi.", "chúng-tôi", 0, 9, 11, 20);
        expect("chúng tôi", "chúng-tôi");
        expect("chúng-tôi", "chúng");
        expect("chúng-tôi-đây", "chúng-tôi");
        expect("đường-cao-tốc", "đường-cao-tốc", 0, 13);
        expect("mẹ\u2011kiếp", "mẹ\u2011kiếp", 0, 7);
        expect("a--b", "a--b");
        expect("-a-b", "-a-b");
        expect("a-b-", "a-b-");
        nativeRange(true,"chúng-tôi",0,9,"chúng tôi");
        nativeRange(true,"Chúng tôi.",0,9,"chúng-tôi");
        nativeRange(false,"chúng-tôi-đây",0,9,"chúng tôi");
        nativeRange(false,"chúng tôi",0,5,"chúng");
        nativeRange(false,"chúng tôi",0,9,"chúng ta");
        nativeRange(false,"chúng\ntôi",0,9,"chúng tôi");
        nativeRange(false,"chúng tôi",0,10,"chúng tôi");
        expect("mẹ kiếp", "mẹ");
        expect("police officer", "police officer", 0, 14);
        expect("police officers", "police officer");
        expect("a police officer.", "police officer", 2, 16);
        expect("superpolice officer", "police officer");
        expect("police officer-in-training", "police officer");
        expect("police\nofficer", "police officer");
        expect("police  officer", "police officer");
        expect("police  officer", "police  officer", 0, 15);
        expect("as a matter of fact.", "as a matter of fact", 0, 19);
        expect("cảnh sát viên", "cảnh sát viên", 0, 13);
        expect("văn phòng", "văn phòng", 0, 9);
        expect("văn phòng", "van phong");
        expect("a b\u0301", "a b");
        expect("a b a b", "a b", 0, 3, 4, 7);
        expect("a b a b a", "a b a", 0, 5, 4, 9);
        expect("a b", "");
        expect("a b", null);
        expect("a b", "a\nb");
        System.out.println("PASS: " + checks + " phrase highlight range tests");
    }
}
