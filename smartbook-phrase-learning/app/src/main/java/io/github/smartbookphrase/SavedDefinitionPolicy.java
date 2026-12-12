package io.github.smartbookphrase;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class SavedDefinitionPolicy {
    private SavedDefinitionPolicy() {}

    public static boolean translationTab(String id, String customTitle) {
        // A verified wk9 custom mode may carry an explicit actionId instead of
        // the synthetic custom:... ID. The caller supplies customTitle only for wk9.
        return "translations".equals(id) ||
            (customTitle != null && "translation".equalsIgnoreCase(customTitle.trim()));
    }

    public static String key(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean matches(String selected, String source, String target,
                                  String stored, String storedSource, String storedTarget, boolean deleted) {
        return !deleted && !key(selected).isEmpty() && source != null && target != null &&
            source.equals(storedSource) && target.equals(storedTarget) &&
            key(selected).equals(key(stored));
    }

    public static final class Entry {
        final String definition, context;
        public Entry(String definition, String context) {
            this.definition=definition;
            this.context=context;
        }
    }

    public static List<Entry> distinctEntries(List<Entry> entries) {
        List<Entry> result=new ArrayList<>();
        for(Entry entry:entries){
            if(entry==null || entry.definition==null || entry.definition.trim().isEmpty())continue;
            boolean duplicate=false;
            for(Entry previous:result){
                if(previous.definition.equals(entry.definition) && java.util.Objects.equals(previous.context,entry.context)){
                    duplicate=true;break;
                }
            }
            if(!duplicate)result.add(entry);
        }
        return java.util.Collections.unmodifiableList(result);
    }

    public static String definitionText(List<Entry> entries) {
        StringBuilder text=new StringBuilder();
        for(Entry entry:distinctEntries(entries)){
            if(text.length()>0)text.append("\n\n");
            text.append(entry.definition);
        }
        return text.toString();
    }

    /** Preserve literal saved text, separate distinct contexts, omit only blank definitions. */
    public static List<String> rows(List<Entry> entries) {
        Set<String> result=new LinkedHashSet<>();
        for(Entry entry:entries) {
            if(entry==null || entry.definition==null || entry.definition.trim().isEmpty())continue;
            String value=entry.definition;
            if(entry.context!=null && !entry.context.trim().isEmpty())
                value += "\n\nContext: "+entry.context;
            result.add(value);
        }
        return new ArrayList<>(result);
    }
}
