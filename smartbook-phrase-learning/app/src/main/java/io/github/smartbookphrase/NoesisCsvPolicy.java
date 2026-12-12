package io.github.smartbookphrase;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Two-column, UTF-8 CSV for Noesis' ordinary text importer. */
public final class NoesisCsvPolicy {
    private NoesisCsvPolicy(){}
    public static final String PACKAGE="io.github.kd40000_dot.noesis.dev";
    public static final String IMPORT_ACTIVITY="com.ichi2.anki.IntentHandler";
    public static final class Row {
        public final String front,back;
        private Row(String front,String back){this.front=front;this.back=back;}
    }
    /** Preserve literal text, including hyphens/ellipsis, and all distinct nonblank meanings.
     * Multiple meanings share the Back field; no inference of alternate-answer semantics. */
    public static Row row(String word,List<String> definitions){
        if(word==null || word.trim().isEmpty() || definitions==null)return null;
        LinkedHashSet<String> unique=new LinkedHashSet<>();
        for(String d:definitions)if(d!=null && !d.trim().isEmpty())unique.add(d);
        if(unique.isEmpty())return null;
        return new Row(word,String.join("\n",unique));
    }
    public static void write(Writer out,List<Row> rows)throws IOException{
        for(Row row:rows){
            if(row==null)throw new IllegalArgumentException("Null export row");
            out.write(quote(row.front));out.write(',');out.write(quote(row.back));out.write("\r\n");
        }
    }
    public static String quote(String text){
        return "\""+text.replace("\"","\"\"")+"\"";
    }
}
