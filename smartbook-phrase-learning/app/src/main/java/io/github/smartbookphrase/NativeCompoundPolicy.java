package io.github.smartbookphrase;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Plan exact, length-preserving changes to native text segments. No dictionary aliases. */
public final class NativeCompoundPolicy {
    private NativeCompoundPolicy() {}
    private static final String PART="[\\p{L}][\\p{L}\\p{M}\\p{Nd}]*";
    private static final Pattern WORD=Pattern.compile(PART+"(?:[-\\u2010\\u2011]"+PART+")+");
    private static final Pattern RUN=Pattern.compile(
        "(?<![\\p{L}\\p{M}\\p{Nd}_\\u2010\\u2011'’\\-])"+WORD.pattern()+
        "(?![\\p{L}\\p{M}\\p{Nd}_\\u2010\\u2011'’\\-])");

    public static boolean isWord(String s){return s!=null && WORD.matcher(s).matches();}

    public static final class Merge {
        public final int first,end;
        public final String text;
        Merge(int first,int end,String text){this.first=first;this.end=end;this.text=text;}
    }

    /** Every native segment must exactly reconstruct input. Never split a native segment,
     * guess boundaries, change letters, or join spaces. A one-segment compound can have its
     * word flag corrected without changing text. */
    public static List<Merge> plan(String input,List<String> segments,List<Boolean> flags){
        List<Merge> out=new ArrayList<>();
        if(input==null || segments==null || flags==null || segments.size()!=flags.size())return out;
        int[] offsets=new int[segments.size()+1];
        for(int i=0;i<segments.size();i++){
            String part=segments.get(i);
            if(part==null || part.isEmpty() || !input.startsWith(part,offsets[i]))return out;
            offsets[i+1]=offsets[i]+part.length();
        }
        if(offsets[segments.size()]!=input.length())return out;
        Matcher matcher=RUN.matcher(input);
        while(matcher.find()){
            int a=java.util.Arrays.binarySearch(offsets,matcher.start());
            int z=java.util.Arrays.binarySearch(offsets,matcher.end());
            if(a<0 || z<=a || (z==a+1 && Boolean.TRUE.equals(flags.get(a))))continue;
            out.add(new Merge(a,z,matcher.group()));
        }
        return out;
    }
}
