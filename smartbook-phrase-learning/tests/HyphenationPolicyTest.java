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
        StringBuilder many=new StringBuilder("word"); for(int i=0;i<1000;i++)many.append(" word");
        eq(many.toString().replace(' ','-'),HyphenationPolicy.replacement(many.toString(),true));
        System.out.println("PASS: "+checks+" hyphenation policy checks");
    }
}
