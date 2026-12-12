import io.github.smartbookphrase.HyphenationPolicy;
import io.github.smartbookphrase.HyphenationPolicy.Rule;
import java.util.Arrays;
import java.util.Collections;
public final class HyphenationPolicyTest {
    private static int checks;
    static void eq(Object expected,Object actual) {
        checks++;
        if(!java.util.Objects.equals(expected,actual))throw new AssertionError("Expected "+expected+"; got "+actual);
    }
    static String apply(String raw,String chapter,int paragraph,String hash,Rule... rules) {
        return HyphenationPolicy.apply(raw,chapter,paragraph,hash,Arrays.asList(rules));
    }
    public static void main(String[] args) {
        eq("cảnh-sát-viên",HyphenationPolicy.replacement("cảnh sát viên",true));
        eq("đường-cao-tốc",HyphenationPolicy.replacement("đường cao-tốc",true));
        eq("đường cao tốc",HyphenationPolicy.replacement("đường-cao-tốc",false));
        eq(null,HyphenationPolicy.replacement("a  b",true));
        eq(null,HyphenationPolicy.replacement("a\nb",true));
        eq(null,HyphenationPolicy.replacement("a, b",true));
        eq(null,HyphenationPolicy.replacement("one",true));
        eq("l'homme-politique",HyphenationPolicy.replacement("l'homme politique",true));
        Rule all=new Rule("mẹ kiếp","mẹ-kiếp",null,-1,null,-1);
        eq("MẸ-KIẾP! mẹ-kiếp.",apply("MẸ KIẾP! mẹ kiếp.","a",1,"x",all));
        eq("mẹ kiếp-vô",apply("mẹ kiếp-vô","a",1,"x",all));
        eq("mẹ kiếp",apply("mẹ kiếp","a",1,"x"));
        Rule one=new Rule("mẹ kiếp","mẹ-kiếp","a",1,"x",9);
        eq("mẹ kiếp, mẹ-kiếp",apply("mẹ kiếp, mẹ kiếp","a",1,"x",one));
        eq("mẹ kiếp, mẹ kiếp",apply("mẹ kiếp, mẹ kiếp","b",1,"x",one));
        eq("mẹ kiếp, mẹ kiếp",apply("mẹ kiếp, mẹ kiếp","a",2,"x",one));
        eq("mẹ kiếp, mẹ kiếp",apply("mẹ kiếp, mẹ kiếp","a",1,"y",one));
        Rule undo=new Rule("mẹ-kiếp","mẹ kiếp","a",1,"x",9);
        eq("mẹ-kiếp, mẹ kiếp",apply("mẹ kiếp, mẹ kiếp","a",1,"x",all,undo));
        eq("mẹ kiếp, mẹ kiếp",apply("mẹ kiếp, mẹ kiếp","a",1,"x",one,undo));
        eq(3,HyphenationPolicy.sourceOffset("   a b ","a b",0,3));
        eq(-1,HyphenationPolicy.sourceOffset("a  b","a b",0,3));
        eq(2,HyphenationPolicy.sourceOffset("x a b","x a b",2,5));
        eq("Đúng-vậy",HyphenationPolicy.replacement("Đúng vậy",true));
        eq("trong-truyện",HyphenationPolicy.replacement("trong truyện",true));
        eq("Đúng-vậy",HyphenationPolicy.replacement("Đúng\u00a0vậy",true));
        eq("New-Jersey",HyphenationPolicy.replacement("New\u202fJersey",true));
        eq(1,HyphenationPolicy.sourceOffset("\u00a0Đúng vậy.\u00a0","Đúng vậy.",0,8));
        eq(0,HyphenationPolicy.sourceOffset("Đúng\u00a0vậy.","Đúng vậy.",0,8));
        HyphenationPolicy.Range range=HyphenationPolicy.lexicalRange("Đúng vậy.",
            HyphenationPolicy.sourceRange("Đúng vậy.","Đúng vậy.",0,9));
        eq("Đúng vậy","Đúng vậy.".substring(range.start,range.end));
        range=HyphenationPolicy.lexicalRange("  trong truyện cổ tích...",
            HyphenationPolicy.sourceRange("  trong truyện cổ tích...","trong truyện cổ tích...",0,12));
        eq("trong truyện","  trong truyện cổ tích...".substring(range.start,range.end));
        range=HyphenationPolicy.sourceRange("x  a b","x a b",2,5);
        eq(3,range.start);eq(6,range.end);
        eq(null,HyphenationPolicy.sourceRange("x a b","y a b",2,5));
        eq(false,HyphenationPolicy.matches("trong truyện-cổ-tích",0,"trong truyện"));
        eq("trong-truyện-cổ-tích",HyphenationPolicy.replacement("trong truyện-cổ-tích",true));
        StringBuilder many=new StringBuilder("word"); for(int i=0;i<1000;i++)many.append(" word");
        eq(many.toString().replace(' ','-'),HyphenationPolicy.replacement(many.toString(),true));
        // Native refresh looks at imported text; manually introduced keys need
        // the same native render even when the imported text does not contain them.
        eq(true,HyphenationPolicy.needsCorrectedRefresh("chúng tôi","chúng-tôi","chúng-tôi"));
        eq(true,HyphenationPolicy.needsCorrectedRefresh("Chúng tôi.","Chúng-tôi.","chúng-tôi"));
        eq(false,HyphenationPolicy.needsCorrectedRefresh("chúng-tôi","chúng-tôi","chúng-tôi"));
        eq(false,HyphenationPolicy.needsCorrectedRefresh("chúng tôi nên","chúng-tôi nên","nên"));
        eq(false,HyphenationPolicy.needsCorrectedRefresh("chúng tôi","chúng-tôi","khác"));
        eq(false,HyphenationPolicy.needsCorrectedRefresh("chúng tôi","chúng-tôi",""));
        eq(false,HyphenationPolicy.needsCorrectedRefresh("chúng tôi","chúng-tôi",null));
        eq(false,HyphenationPolicy.needsCorrectedRefresh("chúng tôi","chúng-tôi!","chúng-tôi"));
        eq(true,HyphenationPolicy.needsCorrectedRefresh("chúng-tôi","chúng tôi","chúng tôi"));
        eq(false,HyphenationPolicy.needsCorrectedRefresh("chúng-tôi, chúng tôi","chúng-tôi, chúng-tôi","chúng-tôi"));
        eq(true,HyphenationPolicy.needsCorrectedRefresh("mẹ kiếp, mẹ kiếp",
            apply("mẹ kiếp, mẹ kiếp","a",1,"x",one),"mẹ-kiếp"));
        eq(false,HyphenationPolicy.needsCorrectedRefresh("mẹ kiếp, mẹ kiếp",
            apply("mẹ kiếp, mẹ kiếp","b",1,"x",one),"mẹ-kiếp"));
        System.out.println("PASS: "+checks+" hyphenation policy checks");
    }
}
