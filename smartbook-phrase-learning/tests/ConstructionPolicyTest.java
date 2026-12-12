import io.github.smartbookphrase.ConstructionPolicy;
import java.util.List;
public final class ConstructionPolicyTest {
    private static int checks;
    static void eq(Object expected,Object actual){
        checks++;if(!java.util.Objects.equals(expected,actual))throw new AssertionError("Construction check "+checks+": "+expected+" != "+actual);
    }
    static void count(String text,String key,int n){eq(n,ConstructionPolicy.find(text,key).size());}
    public static void main(String[] args){
        String key="chẳng … cả";
        eq(key,ConstructionPolicy.key("chẳng làm gì cả",new boolean[]{true,false,false,true}));
        eq(key,ConstructionPolicy.key("Chẳng làm gì cả.",new boolean[]{true,false,false,true}));
        eq(null,ConstructionPolicy.key("chẳng cả",new boolean[]{true,true}));
        eq(null,ConstructionPolicy.key("chẳng. làm gì cả",new boolean[]{true,false,false,true}));
        eq(null,ConstructionPolicy.key("chẳng làm gì cả",new boolean[]{true,true,true,true}));
        eq("không những … mà còn",ConstructionPolicy.key("không những học mà còn làm",new boolean[]{true,true,false,true,true,false}));
        eq(true,ConstructionPolicy.isKey("nếu … thì … mới"));
        eq(false,ConstructionPolicy.isKey("a … "));
        eq(false,ConstructionPolicy.isKey("a … b. c"));
        List<ConstructionPolicy.Match> ms=ConstructionPolicy.find("Tôi chẳng làm gì cả.",key);
        eq(1,ms.size());eq(2,ms.get(0).parts.size());
        eq(4,ms.get(0).parts.get(0).start);eq(9,ms.get(0).parts.get(0).end);
        eq(17,ms.get(0).parts.get(1).start);eq(19,ms.get(0).parts.get(1).end);
        count("Chẳng làm gì cả. Chẳng hiểu gì cả.",key,2);
        count("chẳng làm gì. Cả nhà",key,0);
        count("chẳng\nlàm gì cả",key,0);
        count("chẳng làm gì; cả nhà",key,0);
        count("chẳng cả",key,0);
        count("chẳng-làm gì cả",key,0);
        count("chẳng làm gì cả-nhà",key,0);
        count("Tuy khó, nhưng vui.","tuy … nhưng",1);
        count("không những học mà còn làm","không những … mà còn",1);
        count("nếu học thì sau đó mới hiểu","nếu … thì … mới",1);
        count("a "+String.join(" ",java.util.Collections.nCopies(25,"x"))+" b","a … b",0);
        eq(false,ConstructionPolicy.completeSelection("chẳng làm gì cả",1,15));
        eq(true,ConstructionPolicy.completeSelection("chẳng làm gì cả",0,15));
        System.out.println("PASS: "+checks+" construction policy checks");
    }
}
