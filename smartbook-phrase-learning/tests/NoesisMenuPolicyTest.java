import io.github.smartbookphrase.NoesisMenuPolicy;
import java.util.*;
public final class NoesisMenuPolicyTest{
    static final class NativeBuilder extends AbstractList<Object>{
        final List<Object> data=new ArrayList<>();
        boolean frozen;
        public Object get(int index){return data.get(index);}
        public int size(){return data.size();}
        public boolean add(Object item){if(frozen)throw new UnsupportedOperationException();return data.add(item);}
    }
    static void check(boolean yes){if(!yes)throw new AssertionError();}
    static NativeBuilder nativeFreeze(List<?> list){
        NativeBuilder builder=(NativeBuilder)list;
        builder.frozen=true;
        return builder;
    }
    public static void main(String[] args){
        NativeBuilder host=new NativeBuilder();
        host.add("XLSX");host.add("TXT");host.add("Anki");
        check(NoesisMenuPolicy.appendNative(host,NativeBuilder.class,"Noesis Dev"));
        check(nativeFreeze(host)==host);
        check(host.equals(Arrays.asList("XLSX","TXT","Anki","Noesis Dev")));
        ArrayList<Object> wrong=new ArrayList<>();
        check(!NoesisMenuPolicy.appendNative(wrong,NativeBuilder.class,"Noesis Dev"));
        check(wrong.isEmpty());
        check(!NoesisMenuPolicy.appendNative(null,NativeBuilder.class,"Noesis Dev"));
        check(!NoesisMenuPolicy.appendNative(host,NativeBuilder.class,null));
        System.out.println("PASS: native builder type and identity regression");
    }
}
