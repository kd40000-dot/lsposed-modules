package io.github.smartbookphrase;
import java.util.*;
import java.util.regex.*;

/** Literal, ordered, discontinuous components. No user-supplied regex. */
public final class ConstructionPolicy {
    private ConstructionPolicy(){}
    public static final String GAP=" \u2026 ";
    public static final int MAX_GAP=24, MAX_SELECTION_WORDS=120, MAX_COMPONENTS=12;
    private static final Pattern WORD=Pattern.compile("[\\p{L}\\p{Nd}][\\p{L}\\p{M}\\p{Nd}]*(?:[-\\u2010\\u2011'’][\\p{L}\\p{Nd}][\\p{L}\\p{M}\\p{Nd}]*)*");
    private static final Pattern SPACE=Pattern.compile("[\\p{Zs}\\t]+");
    private static final Pattern STOP=Pattern.compile("[.!?;…。！？；\\r\\n\\u2028\\u2029]");
    public static final class Token {
        public final String text; public final int start,end;
        Token(String s,int a,int z){text=s;start=a;end=z;}
    }
    public static final class Range {
        public final int start,end;
        Range(int a,int z){start=a;end=z;}
    }
    public static final class Match {
        public final String key; public final List<Range> parts;
        Match(String k,List<Range> p){key=k;parts=Collections.unmodifiableList(p);}
    }
    public static List<Token> tokens(String text){
        List<Token> out=new ArrayList<>();
        if(text!=null){Matcher m=WORD.matcher(text);while(m.find())out.add(new Token(m.group(),m.start(),m.end()));}
        return out;
    }
    private static String lower(String s){return s.toLowerCase(Locale.ROOT);}
    private static boolean stop(String text,int a,int z){return STOP.matcher(text.substring(a,z)).find();}
    private static boolean adjacent(String text,Token a,Token b){return SPACE.matcher(text.substring(a.end,b.start)).matches();}
    public static String key(String text,boolean[] selected){
        List<Token> words=tokens(text);
        if(selected==null || selected.length!=words.size() || words.size()>MAX_SELECTION_WORDS)return null;
        StringBuilder out=new StringBuilder();int previous=-1,groups=0;
        for(int i=0;i<words.size();i++)if(selected[i]){
            Token token=words.get(i);
            if(previous<0)groups=1;
            else{
                Token last=words.get(previous);
                if(stop(text,last.end,token.start))return null;
                if(i==previous+1){
                    if(!adjacent(text,last,token))return null;
                    out.append(' ');
                }else{
                    if(i-previous-1>MAX_GAP || ++groups>MAX_COMPONENTS)return null;
                    out.append(GAP);
                }
            }
            out.append(lower(token.text));previous=i;
        }
        String k=out.toString();
        return groups>=2 && isKey(k)?k:null;
    }
    public static boolean isKey(String key){
        if(key==null || key.length()>1000 || !key.contains(GAP))return false;
        String[] parts=key.split(Pattern.quote(GAP),-1);
        if(parts.length<2 || parts.length>MAX_COMPONENTS)return false;
        for(String part:parts){
            List<Token> ts=tokens(part);
            if(ts.isEmpty() || ts.get(0).start!=0 || ts.get(ts.size()-1).end!=part.length())return false;
            for(int i=1;i<ts.size();i++)if(!adjacent(part,ts.get(i-1),ts.get(i)))return false;
        }
        return true;
    }
    /** Nearest ordered complete occurrence, non-overlapping for the same key.
     * Each gap contains at least one omitted token and stays inside a sentence.
     * Surface matching is not a syntactic parser. */
    public static List<Match> find(String text,String key){
        List<Match> out=new ArrayList<>();
        if(text==null || !isKey(key))return out;
        List<Token> words=tokens(text);
        List<List<Token>> parts=new ArrayList<>();
        for(String group:lower(key).split(Pattern.quote(GAP),-1))parts.add(tokens(group));
        for(int i=0;i<words.size();i++){
            int next=component(text,words,i,parts.get(0));
            if(next<0)continue;
            List<Range> spans=new ArrayList<>();
            spans.add(new Range(words.get(i).start,words.get(next-1).end));
            boolean success=true;
            for(int p=1;p<parts.size();p++){
                int found=-1,end=-1;
                for(int at=next+1;at<words.size() && at-next<=MAX_GAP;at++){
                    if(stop(text,words.get(next-1).end,words.get(at).start))break;
                    int z=component(text,words,at,parts.get(p));
                    if(z>=0){found=at;end=z;break;}
                }
                if(found<0){success=false;break;}
                spans.add(new Range(words.get(found).start,words.get(end-1).end));next=end;
            }
            if(success){out.add(new Match(lower(key),spans));i=next-1;}
        }
        return out;
    }
    private static int component(String text,List<Token> words,int at,List<Token> part){
        if(at+part.size()>words.size())return -1;
        for(int i=0;i<part.size();i++){
            Token t=words.get(at+i);
            if(!lower(t.text).equals(lower(part.get(i).text)))return -1;
            if(i>0 && !adjacent(text,words.get(at+i-1),t))return -1;
        }
        return at+part.size();
    }
    public static boolean completeSelection(String paragraph,int a,int z){
        if(paragraph==null || a<0 || z<=a || z>paragraph.length())return false;
        for(Token t:tokens(paragraph))if(t.start<a && a<t.end || t.start<z && z<t.end)return false;
        return true;
    }
}
