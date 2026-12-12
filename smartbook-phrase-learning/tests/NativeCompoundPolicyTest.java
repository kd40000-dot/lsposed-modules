import io.github.smartbookphrase.NativeCompoundPolicy;
import java.util.Arrays;
import java.util.List;
public final class NativeCompoundPolicyTest {
    private static int checks;
    static void expect(boolean v){checks++;if(!v)throw new AssertionError("Native compound check "+checks);}
    static void plan(String input,String[] parts,Boolean[] flags,int first,int end,String key){
        List<NativeCompoundPolicy.Merge> result=NativeCompoundPolicy.plan(input,Arrays.asList(parts),Arrays.asList(flags));
        if(key==null){expect(result.isEmpty());return;}
        expect(result.size()==1);
        NativeCompoundPolicy.Merge m=result.get(0);
        expect(m.first==first && m.end==end && key.equals(m.text));
    }
    public static void main(String[] args){
        expect(NativeCompoundPolicy.isWord("chúng-tôi"));
        expect(NativeCompoundPolicy.isWord("Chúng-tôi"));
        expect(NativeCompoundPolicy.isWord("cảnh-sát-viên"));
        expect(NativeCompoundPolicy.isWord("đường\u2011cao-tốc"));
        expect(NativeCompoundPolicy.isWord("me\u0323-kie\u0302\u0301p"));
        for(String invalid:new String[]{"chúng tôi","nên","-a-b","a-b-","a--b","a -b","a- b","a-b.","3-4","a\nb"})
            expect(!NativeCompoundPolicy.isWord(invalid));
        plan("chúng-tôi.",new String[]{"chúng","-","tôi","."},new Boolean[]{true,false,true,false},0,3,"chúng-tôi");
        plan("Chúng-tôi.",new String[]{"Chúng-tôi","."},new Boolean[]{false,false},0,1,"Chúng-tôi");
        plan("Chúng-tôi.",new String[]{"Chúng-tôi","."},new Boolean[]{true,false},0,0,null);
        plan("chúng tôi",new String[]{"chúng"," ","tôi"},new Boolean[]{true,false,true},0,0,null);
        plan("chúng-tôi",new String[]{"chúng"," ","tôi"},new Boolean[]{true,false,true},0,0,null);
        plan("a-b-c",new String[]{"a-b","-","c"},new Boolean[]{true,false,true},0,3,"a-b-c");
        plan("x a-b",new String[]{"x"," ","a","-","b"},new Boolean[]{true,false,true,false,true},2,5,"a-b");
        plan("a-b.",new String[]{"a","-","b."},new Boolean[]{true,false,false},0,0,null);
        plan("a--b",new String[]{"a","-","-","b"},new Boolean[]{true,false,false,true},0,0,null);
        System.out.println("PASS: "+checks+" native compound checks");
    }
}
