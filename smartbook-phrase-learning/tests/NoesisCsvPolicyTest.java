import io.github.smartbookphrase.NoesisCsvPolicy;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;
public final class NoesisCsvPolicyTest{
    static int checks;
    static void eq(Object expected,Object actual){
        checks++;if(!Objects.equals(expected,actual))throw new AssertionError("CSV check "+checks);
    }
    public static void main(String[] args)throws Exception{
        eq("io.github.kd40000_dot.noesis.dev",NoesisCsvPolicy.PACKAGE);
        eq("\"a,b\"",NoesisCsvPolicy.quote("a,b"));
        eq("\"a\"\"b\"",NoesisCsvPolicy.quote("a\"b"));
        eq("\"a\nb\"",NoesisCsvPolicy.quote("a\nb"));
        eq(null,NoesisCsvPolicy.row(" ",Arrays.asList("x")));
        eq(null,NoesisCsvPolicy.row("tôi",Arrays.asList(null," ")));
        NoesisCsvPolicy.Row row=NoesisCsvPolicy.row("chẳng … cả",Arrays.asList("not … at all","not … at all","  emphatic negation  "));
        eq("chẳng … cả",row.front);eq("not … at all\n  emphatic negation  ",row.back);
        StringWriter out=new StringWriter();
        NoesisCsvPolicy.write(out,Arrays.asList(row,NoesisCsvPolicy.row("đường-cao-tốc",Collections.singletonList("expressway, highway"))));
        eq("\"chẳng … cả\",\"not … at all\n  emphatic negation  \"\r\n\"đường-cao-tốc\",\"expressway, highway\"\r\n",out.toString());
        System.out.println("PASS: "+checks+" Noesis CSV checks");
    }
}
