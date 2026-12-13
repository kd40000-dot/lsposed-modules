import io.github.smartbookphrase.NoesisDirectPolicy;
import java.util.Objects;
public final class NoesisDirectPolicyTest{
    static int checks;
    static void eq(Object expected,Object actual){
        checks++;if(!Objects.equals(expected,actual))throw new AssertionError("Direct export check "+checks);
    }
    static void rejects(Runnable r){checks++;try{r.run();}catch(IllegalArgumentException e){return;}throw new AssertionError("Expected validation failure");}
    public static void main(String[] args){
        eq("io.github.kd40000_dot.noesis.dev.flashcards",NoesisDirectPolicy.AUTHORITY);
        eq("io.github.kd40000_dot.noesis.dev.permission.READ_WRITE_DATABASE",NoesisDirectPolicy.PERMISSION);
        eq("đường-cao-tốc\u001fexpressway",NoesisDirectPolicy.fields(2,0,1,"đường-cao-tốc","expressway"));
        eq("not … at all\u001f\u001fchẳng … cả",NoesisDirectPolicy.fields(3,2,0,"chẳng … cả","not … at all"));
        eq("a&amp;b&lt;c&gt;&quot;<br>line",NoesisDirectPolicy.html("a&b<c>\"\r\nline"));
        eq(true,NoesisDirectPolicy.normalDeck("false"));eq(true,NoesisDirectPolicy.normalDeck("0"));
        eq(false,NoesisDirectPolicy.normalDeck("true"));eq(false,NoesisDirectPolicy.normalDeck(null));
        rejects(()->NoesisDirectPolicy.fields(2,0,0,"x","y"));
        rejects(()->NoesisDirectPolicy.fields(2,0,2,"x","y"));
        rejects(()->NoesisDirectPolicy.fields(2,0,1,"x",""));
        rejects(()->NoesisDirectPolicy.html("x\u001fy"));
        eq(true,NoesisDirectPolicy.trustedRequest("com.kursx.smartbook",NoesisDirectPolicy.ACTION,"content","com.kursx.smartbook.provider"));
        eq(false,NoesisDirectPolicy.trustedRequest("other",NoesisDirectPolicy.ACTION,"content","com.kursx.smartbook.provider"));
        eq(false,NoesisDirectPolicy.trustedRequest("com.kursx.smartbook",NoesisDirectPolicy.ACTION,"file","com.kursx.smartbook.provider"));
        eq(false,NoesisDirectPolicy.trustedRequest("com.kursx.smartbook",NoesisDirectPolicy.ACTION,"content","other"));
        System.out.println("PASS: "+checks+" direct Noesis export checks");
    }
}
