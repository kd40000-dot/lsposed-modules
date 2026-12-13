package io.github.smartbookphrase;

import java.util.Arrays;

/** The Noesis FlashCardsContract uses HTML fields separated by U+001F. */
public final class NoesisDirectPolicy {
    private NoesisDirectPolicy(){}
    public static final String PACKAGE="io.github.kd40000_dot.noesis.dev";
    public static final String PERMISSION=PACKAGE+".permission.READ_WRITE_DATABASE";
    public static final String AUTHORITY=PACKAGE+".flashcards";
    public static final String ACTION="io.github.smartbookphrase.EXPORT_NOESIS_DEV";
    public static final String SMART_BOOK="com.kursx.smartbook";
    public static final int MAX_BYTES=4*1024*1024,MAX_ROWS=20000;
    /** Escape literal dictionary text rather than interpreting it as HTML. */
    public static String html(String s){
        if(s==null || s.indexOf('\u001f')>=0 || s.indexOf('\u0000')>=0)
            throw new IllegalArgumentException("Invalid field");
        return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
                .replace("\"","&quot;").replace("\r\n","\n").replace("\r","\n").replace("\n","<br>");
    }
    public static String fields(int count,int frontIndex,int backIndex,String front,String back){
        if(count<2 || frontIndex<0 || backIndex<0 || frontIndex>=count || backIndex>=count ||
           frontIndex==backIndex || front==null || back==null || front.trim().isEmpty() || back.trim().isEmpty())
            throw new IllegalArgumentException("Invalid mapping or empty vocabulary");
        String[] result=new String[count];Arrays.fill(result,"");
        result[frontIndex]=html(front);result[backIndex]=html(back);
        return String.join("\u001f",result);
    }
    public static boolean normalDeck(String dyn){
        return "false".equalsIgnoreCase(dyn)||"0".equals(dyn);
    }
    public static boolean trustedRequest(String caller,String action,String scheme,String authority){
        return SMART_BOOK.equals(caller) && ACTION.equals(action) &&
            "content".equals(scheme) && (SMART_BOOK+".provider").equals(authority);
    }
}
