package io.github.smartbookphrase;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Alpha 9: use native selection snapshots and recover missing paragraph bindings. */
final class ReaderHyphenation {
    private final Map<TextView, Snapshot> snapshots = new WeakHashMap<>();
    // Read-only chapter context for the native paragraph accessor. It does not modify
    // em1.record objects or the imported book, and never applies to another chapter.
    private final Map<Object, ContentScope> contentScopes = Collections.synchronizedMap(new WeakHashMap<>());
    private static final class ContentScope {
        final String book,chapter;
        final WeakReference<Object> provider;
        ContentScope(String book,String chapter,Object provider){
            this.book=book;this.chapter=chapter;this.provider=new WeakReference<>(provider);
        }
    }
    private final Map<String, Cached> cache = Collections.synchronizedMap(new HashMap<>());
    private final AtomicInteger diagnostics = new AtomicInteger();
    private final Field holderText, holderEnv, holderAdapter, envProvider, providerBook,
            providerBookmark, bookFilename, bookLanguage, bookId, chapterPath;
    private final Field selectionParagraph, selectionStart, selectionEnd, selectionText, selectionParagraphText,
            popupManager, managerRecycler, holderContent;
    private final Method notifyAll, notifyOne, findHolder, adapterPosition, paragraphText;
    private final Class<?> nativeHolder;
    private final Constructor<?> actionCtor;
    private final Class<?> callbackType, readerActivity;
    private final Object unit;
    private volatile SharedPreferences prefs;

    private static final class Snapshot {
        final String book, chapter, rawHash, expected;
        final int paragraph;
        final WeakReference<Object> adapter;
        Snapshot(String book, String chapter, String rawHash, String expected, int paragraph, Object adapter) {
            this.book=book; this.chapter=chapter; this.rawHash=rawHash; this.expected=expected;
            this.paragraph=paragraph; this.adapter=new WeakReference<>(adapter);
        }
    }
    private static final class Cached {
        final String json;
        final List<HyphenationPolicy.Rule> rules;
        Cached(String json, List<HyphenationPolicy.Rule> rules) { this.json=json; this.rules=rules; }
    }

    private ReaderHyphenation(ClassLoader loader) throws Exception {
        Class<?> holder = Class.forName("cn8", false, loader);
        Class<?> env = Class.forName("eg9", false, loader);
        Class<?> provider = Class.forName("dm1", false, loader);
        Class<?> book = Class.forName("ys0", false, loader);
        Class<?> bookmark = Class.forName("z11", false, loader);
        Class<?> adapter = Class.forName("kf9", false, loader);
        readerActivity = Class.forName("com.kursx.smartbook.reader.ReaderActivity", false, loader);
        nativeHolder=holder;
        Class<?> selection = Class.forName("j3c",false,loader);
        Class<?> popup = Class.forName("lsa",false,loader);
        Class<?> manager = Class.forName("mkc",false,loader);
        Class<?> recycler = Class.forName("androidx.recyclerview.widget.RecyclerView",false,loader);
        Class<?> viewHolder = Class.forName("androidx.recyclerview.widget.COM3",false,loader);
        Class<?> content = Class.forName("em1",false,loader);
        // mkc.record builds j3c(paragraphIndex,start,selectedText,end,fullText,context).
        selectionParagraph=field(selection,"transient");
        selectionStart=field(selection,"record");
        selectionEnd=field(selection,"fun");
        selectionText=field(selection,"where");
        selectionParagraphText=field(selection,"public");
        popupManager=field(popup,"record");
        managerRecycler=field(manager,"where");
        holderContent=field(holder,"suspend");
        findHolder=recycler.getMethod("findContainingViewHolder",android.view.View.class);
        adapterPosition=viewHolder.getMethod("getAdapterPosition");
        paragraphText=content.getDeclaredMethod("public",int.class);
        paragraphText.setAccessible(true);
        if(selectionParagraph.getType()!=int.class || selectionStart.getType()!=int.class ||
                selectionEnd.getType()!=int.class || selectionText.getType()!=String.class ||
                selectionParagraphText.getType()!=String.class || popupManager.getType()!=manager ||
                managerRecycler.getType()!=recycler || holderContent.getType()!=content ||
                paragraphText.getReturnType()!=String.class || adapterPosition.getReturnType()!=int.class)
            throw new IllegalStateException("Native selection signatures changed");
        holderText = field(holder,"class");
        holderEnv = field(holder,"goto");
        holderAdapter = field(holder,"val");
        envProvider = field(env,"public");
        providerBook = field(provider,"record");
        providerBookmark = field(provider,"fun");
        bookFilename = field(book,"where");
        bookLanguage = field(book,"transient");
        bookId = field(book,"const");
        chapterPath = field(bookmark,"record");
        notifyAll = adapter.getMethod("notifyDataSetChanged");
        notifyOne = adapter.getMethod("notifyItemChanged", int.class);
        Class<?> action = Class.forName("jsa", false, loader);
        callbackType = Class.forName("qn4", false, loader);
        actionCtor = action.getDeclaredConstructor(String.class, BitmapDrawable.class, callbackType, int.class);
        actionCtor.setAccessible(true);
        unit = field(Class.forName("tyc",false,loader),"transient").get(null);
        if (!TextView.class.isAssignableFrom(holderText.getType()) || holderEnv.getType()!=env ||
            holderAdapter.getType()!=adapter || envProvider.getType()!=provider ||
            providerBook.getType()!=book || providerBookmark.getType()!=bookmark ||
            bookFilename.getType()!=String.class || bookLanguage.getType()!=String.class ||
            bookId.getType()!=int.class || chapterPath.getType()!=String.class ||
            !callbackType.isInterface() || unit==null) throw new IllegalStateException("Hyphenation signatures changed");
    }

    static void install(ClassLoader loader) {
        List<XC_MethodHook.Unhook> hooks = new ArrayList<>();
        try {
            ReaderHyphenation h = new ReaderHyphenation(loader);
            Class<?> holder = Class.forName("cn8",false,loader);
            Class<?> popup = Class.forName("lsa",false,loader);
            Class<?> text = Class.forName("com.kursx.smartbook.shared.ReaderText",false,loader);
            Class<?> selection = Class.forName("j3c",false,loader);
            Method render = holder.getDeclaredMethod("null",String.class,boolean.class,int.class,Object.class);
            Method show = popup.getDeclaredMethod("public",text,selection,ArrayList.class);
            if (render.getReturnType()!=void.class || show.getReturnType()!=void.class ||
                !PopupWindow.class.isAssignableFrom(popup)) throw new IllegalStateException("Hyphenation method signatures changed");
            hooks.add(XposedBridge.hookMethod(render,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (Looper.myLooper()!=Looper.getMainLooper()) return;
                    try { h.beforeRender(p); } catch (Throwable t) { h.diag("Hyphenation render skipped: "+t.getClass().getSimpleName()); }
                }
            }));
            hooks.add(XposedBridge.hookMethod(show,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (Looper.myLooper()!=Looper.getMainLooper()) return;
                    try { h.beforePopup(p); } catch (Throwable t) { h.diag("Hyphenation menu skipped: "+t.getClass().getSimpleName()); }
                }
            }));
            XposedBridge.log("[SmartBookPhrase] Alpha 9 hyphenation hooks installed");
            h.installCorrectedRefresh(loader,render);
            // Optional corrected paragraph accessor: native context requests must see
            // the same text as the renderer, not the original uncorrected string.
            try{
                XposedBridge.hookMethod(h.paragraphText,new XC_MethodHook(){
                    @Override protected void afterHookedMethod(MethodHookParam p){
                        if(p.hasThrowable() || !(p.getResult() instanceof String))return;
                        try{
                            String result=h.correctedContext(p.thisObject,(Integer)p.args[0],(String)p.getResult());
                            p.setResult(result);
                        }catch(Throwable t){h.diag("Corrected context fallback: "+t.getClass().getSimpleName());}
                    }
                });
                XposedBridge.log("[SmartBookPhrase] Alpha 17 corrected native paragraph accessor installed");
            }catch(Throwable t){h.diag("Corrected native paragraph accessor unavailable: "+t.getClass().getSimpleName());}
        } catch (Throwable t) {
            for (int i=hooks.size()-1;i>=0;i--) try { hooks.get(i).unhook(); } catch(Throwable ignored){}
            XposedBridge.log("[SmartBookPhrase] Hyphenation hooks not installed: "+t);
        }
    }

    /**
     * Native learned/dictionary changes reach cn8.sealed(key). It tests the RAW
     * imported paragraph for key before calling cn8.null. Our render hook has
     * already corrected that text, so this test misses newly introduced words.
     * Repair only that missed branch; use precisely the original native render
     * arguments, leaving all uncorrected paragraphs on their native path.
     */
    private void installCorrectedRefresh(ClassLoader loader,Method render){
        try {
            Class<?> adapter=holderAdapter.getType();
            Class<?> content=holderContent.getType();
            Class<?> holderType=Class.forName("androidx.recyclerview.widget.COM3",false,loader);
            Class<?> source=Class.forName("rhf",false,loader);
            Method sealed=nativeHolder.getDeclaredMethod("sealed",String.class);
            Method position=Class.forName("pyc",false,loader).getDeclaredMethod("finally",holderType);
            Method getItem=adapter.getDeclaredMethod("getItem",int.class);
            Method getSource=content.getDeclaredMethod("transient");
            Method rawText=source.getDeclaredMethod("implements",Object.class);
            if(sealed.getReturnType()!=void.class || position.getReturnType()!=Integer.class ||
                getItem.getReturnType()!=Object.class || getSource.getReturnType()!=source ||
                rawText.getReturnType()!=String.class)throw new IllegalStateException("Refresh signatures changed");
            for(Method m:new Method[]{position,getItem,getSource,rawText,render})m.setAccessible(true);
            XposedBridge.hookMethod(sealed,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    if(Looper.myLooper()!=Looper.getMainLooper())return;
                    try{
                        String key=(String)p.args[0];
                        if(key==null || key.isEmpty())return;
                        Object holder=p.thisObject;
                        TextView view=(TextView)holderText.get(holder);
                        Snapshot previous=view==null?null:snapshots.get(view);
                        if(previous==null)return;
                        Object a=holderAdapter.get(holder);
                        Integer index=(Integer)position.invoke(null,holder);
                        if(a==null || a!=previous.adapter.get() || index==null || index<0 ||
                            index!=previous.paragraph)return;
                        Object item=getItem.invoke(a,index);
                        Object data=holderContent.get(holder);
                        String raw=(String)rawText.invoke(getSource.invoke(data),item);
                        if(raw==null || !hash(raw).equals(previous.rawHash))return;
                        Snapshot current=makeSnapshot(view,holder,raw,index);
                        if(current==null || !current.book.equals(previous.book) ||
                            !current.chapter.equals(previous.chapter))return;
                        if(!HyphenationPolicy.needsCorrectedRefresh(raw,current.expected,key))return;
                        // Pass raw text, not the corrected string, so beforeRender applies
                        // rules exactly once with the original occurrence fingerprint.
                        render.invoke(holder,raw,false,index,item);
                        p.setResult(null);
                        diag("Corrected paragraph native refresh dispatched");
                    }catch(Throwable t){diag("Corrected paragraph refresh fallback: "+t.getClass().getSimpleName());}
                }
            });
            XposedBridge.log("[SmartBookPhrase] Alpha 19 corrected paragraph refresh hook installed");
        }catch(Throwable t){diag("Corrected paragraph refresh unavailable: "+t.getClass().getSimpleName());}
    }

    private void beforeRender(XC_MethodHook.MethodHookParam p) throws Exception {
        TextView view = (TextView) holderText.get(p.thisObject);
        if (view==null) return;
        snapshots.remove(view);
        String raw=(String)p.args[0];
        int paragraph=(Integer)p.args[2];
        if (raw==null || paragraph<0) return;
        Snapshot s=makeSnapshot(view,p.thisObject,raw,paragraph);
        if(s==null)return;
        snapshots.put(view,s);
        Object content=holderContent.get(p.thisObject);
        Object provider=envProvider.get(holderEnv.get(p.thisObject));
        if(content!=null && provider!=null)contentScopes.put(content,new ContentScope(s.book,s.chapter,provider));
        p.args[0]=s.expected;
        if (!raw.equals(s.expected)) diag("Hyphenation applied before reader tokenization");
    }

    private String correctedContext(Object content,int paragraph,String raw)throws Exception{
        ContentScope scope=contentScopes.get(content);
        if(scope==null || paragraph<0 || prefs==null)return raw;
        Object provider=scope.provider.get();
        if(provider==null)return raw;
        Object book=providerBook.get(provider), bookmark=providerBookmark.get(provider);
        if(book==null || bookmark==null)return raw;
        String filename=(String)bookFilename.get(book),lang=(String)bookLanguage.get(book);
        String chapter=(String)chapterPath.get(bookmark);
        if(filename==null || lang==null || !scope.chapter.equals(chapter))return raw;
        String key=hash(lang+"\u0000"+bookId.getInt(book)+"\u0000"+filename);
        if(!scope.book.equals(key))return raw;
        return HyphenationPolicy.apply(raw,chapter,paragraph,hash(raw),rules(key));
    }

    private Snapshot makeSnapshot(TextView view,Object holder,String raw,int paragraph) throws Exception {
        if(raw==null || paragraph<0)return null;
        Object env=holderEnv.get(holder), provider=envProvider.get(env);
        Object book=providerBook.get(provider), bookmark=providerBookmark.get(provider);
        if (book==null || bookmark==null) return null;
        String filename=(String)bookFilename.get(book), lang=(String)bookLanguage.get(book);
        String chapter=(String)chapterPath.get(bookmark);
        if (filename==null || filename.isEmpty() || lang==null || chapter==null) return null;
        String key=hash(lang+"\u0000"+bookId.getInt(book)+"\u0000"+filename);
        String fingerprint=hash(raw);
        initPrefs(view.getContext());
        List<HyphenationPolicy.Rule> rules=rules(key);
        String result=HyphenationPolicy.apply(raw,chapter,paragraph,fingerprint,rules);
        Object adapter=holderAdapter.get(holder);
        if (adapter==null || result.length()!=raw.length()) return null;
        return new Snapshot(key,chapter,fingerprint,result,paragraph,adapter);
    }

    /** Recover the exact current paragraph through the same holder path as native selection. */
    private Snapshot recover(TextView view,Object popup,int paragraph) throws Exception {
        Object manager=popupManager.get(popup);
        if(manager==null)return null;
        Object recycler=managerRecycler.get(manager);
        if(recycler==null)return null;
        Object holder=findHolder.invoke(recycler,view);
        if(!nativeHolder.isInstance(holder) || holderText.get(holder)!=view ||
                ((Integer)adapterPosition.invoke(holder))!=paragraph)return null;
        // The recovery anchor must use original text, not the corrected public accessor.
        String raw;
        try{raw=(String)XposedBridge.invokeOriginalMethod(paragraphText,holderContent.get(holder),new Object[]{paragraph});}
        catch(Throwable t){throw new IllegalStateException("Raw paragraph recovery failed",t);}
        return makeSnapshot(view,holder,raw,paragraph);
    }

    private void beforePopup(XC_MethodHook.MethodHookParam p) throws Exception {
        if (!(p.args[0] instanceof TextView) || !(p.args[2] instanceof ArrayList)) return;
        TextView view=(TextView)p.args[0];
        Activity activity=activity(view.getContext());
        if(activity==null || !readerActivity.isInstance(activity)) { diag("Hyphenation menu: not reader activity"); return; }
        Object nativeSelection=p.args[1];
        if(nativeSelection==null){diag("Hyphenation menu: no native selection");return;}
        String displayed=view.getText().toString();
        int paragraph=selectionParagraph.getInt(nativeSelection);
        int a=selectionStart.getInt(nativeSelection), z=selectionEnd.getInt(nativeSelection);
        // The native menu may be rebuilt after selection handles move. Only use
        // the captured selection when its full paragraph and range still match.
        if(!displayed.equals(selectionParagraphText.get(nativeSelection)) || a<0 || z<=a ||
                z>displayed.length() || !displayed.substring(a,z).equals(selectionText.get(nativeSelection)) ||
                a!=Math.min(view.getSelectionStart(),view.getSelectionEnd()) ||
                z!=Math.max(view.getSelectionStart(),view.getSelectionEnd())) {
            // Native menu sometimes retains an older selection snapshot; the live
            // selection is authoritative only if we can recover its actual holder.
            a=Math.min(view.getSelectionStart(),view.getSelectionEnd());
            z=Math.max(view.getSelectionStart(),view.getSelectionEnd());
            if(a<0 || z<=a || z>displayed.length()) {diag("Hyphenation menu: invalid live selection");return;}
            diag("Hyphenation menu: native selection changed; checking live range");
        }
        Snapshot candidate=snapshots.get(view);
        HyphenationPolicy.Range mapped=candidate==null || candidate.paragraph!=paragraph ? null :
                HyphenationPolicy.sourceRange(candidate.expected,displayed,a,z);
        if(mapped==null) {
            candidate=recover(view,p.thisObject,paragraph);
            if(candidate==null){diag("Hyphenation menu: paragraph snapshot unavailable");return;}
            mapped=HyphenationPolicy.sourceRange(candidate.expected,displayed,a,z);
            if(mapped==null){diag("Hyphenation menu: source/display mismatch");return;}
            snapshots.put(view,candidate);
            diag("Hyphenation menu: recovered native paragraph");
        }
        final Snapshot s=candidate;
        HyphenationPolicy.Range lexical=HyphenationPolicy.lexicalRange(s.expected,mapped);
        if(lexical==null){diag("Hyphenation menu: empty lexical selection");return;}
        final int offset=lexical.start;
        final String from=s.expected.substring(lexical.start,lexical.end);
        if (!HyphenationPolicy.matches(s.expected,offset,from)) {
            diag("Hyphenation menu: selection cuts a word or existing compound");return;
        }
        ArrayList<Object> actions=new ArrayList<>((ArrayList<?>)p.args[2]);
        for (boolean join : new boolean[]{true,false}) {
            String to=HyphenationPolicy.replacement(from,join);
            if(to==null) continue;
            WeakReference<TextView> weakView=new WeakReference<>(view);
            WeakReference<Activity> weakActivity=new WeakReference<>(activity);
            Object callback=Proxy.newProxyInstance(callbackType.getClassLoader(),new Class<?>[]{callbackType},(proxy,method,args)->{
                if (method.getName().equals("invoke")) {
                    Activity owner=weakActivity.get();
                    TextView anchor=weakView.get();
                    if(owner!=null && anchor!=null && !owner.isFinishing() && !owner.isDestroyed()) {
                        ((PopupWindow)p.thisObject).dismiss();
                        anchor.post(()->choose(owner,anchor,s,from,to,offset));
                    }
                    return unit;
                }
                if(method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                if(method.getName().equals("equals")) return args!=null && args.length==1 && proxy==args[0];
                if(method.getName().equals("toString")) return "SmartBookPhrase separator action";
                return null;
            });
            actions.add(actionCtor.newInstance(join?"Hyphenate":"Unhyphenate",null,callback,2));
        }
        if(actions.size()!=((ArrayList<?>)p.args[2]).size()) {
            p.args[2]=actions;
            diag("Hyphenation menu actions supplied");
        } else {
            diag("Hyphenation menu: no eligible separator (single word, internal punctuation or repeated whitespace)");
        }
    }

    private void choose(Activity owner,TextView view,Snapshot s,String from,String to,int offset) {
        if(owner.isFinishing() || owner.isDestroyed()) return;
        new AlertDialog.Builder(owner)
            .setTitle("Correct word boundaries")
            .setMessage(from+" → "+to+"\n\nApply to:")
            .setPositiveButton("Entire book",(d,w)->save(owner,view,s,from,to,offset,true))
            .setNeutralButton("This occurrence",(d,w)->save(owner,view,s,from,to,offset,false))
            .setNegativeButton(android.R.string.cancel,null).show();
    }

    private void save(Activity owner,TextView view,Snapshot s,String from,String to,int offset,boolean entire) {
        try {
            Object adapter=s.adapter.get();
            if (adapter==null || snapshots.get(view)!=s) {
                Toast.makeText(owner,"Paragraph changed. Select the expression again.",Toast.LENGTH_SHORT).show();
                return;
            }
            initPrefs(owner);
            List<HyphenationPolicy.Rule> next=new ArrayList<>(rules(s.book));
            next.add(new HyphenationPolicy.Rule(from,to,entire?null:s.chapter,s.paragraph,s.rawHash,offset));
            JSONArray data=new JSONArray();
            for(HyphenationPolicy.Rule r:next) {
                JSONObject o=new JSONObject();
                o.put("from",r.from); o.put("to",r.to);
                if (!r.wholeBook()) {
                    o.put("chapter",r.chapter);o.put("paragraph",r.paragraph);
                    o.put("fingerprint",r.fingerprint);o.put("offset",r.offset);
                }
                data.put(o);
            }
            String json=data.toString();
            if(!prefs.edit().putString(s.book,json).commit()) throw new IllegalStateException("Correction save failed");
            cache.put(s.book,new Cached(json,Collections.unmodifiableList(next)));
            // Rebind existing reader items using original paragraph text and new overlay.
            // No mutation of imported book, bookmarks or vocabulary.
            try {
                if(entire) notifyAll.invoke(adapter); else notifyOne.invoke(adapter,s.paragraph);
                Toast.makeText(owner,"Correction saved",Toast.LENGTH_SHORT).show();
            } catch(Throwable t) {
                diag("Hyphenation refresh failed: "+t.getClass().getSimpleName());
                Toast.makeText(owner,"Correction saved. Reopen book to refresh.",Toast.LENGTH_LONG).show();
            }
            diag("Hyphenation correction saved: "+(entire?"book":"occurrence"));
        } catch(Throwable t) {
            diag("Hyphenation save failed: "+t.getClass().getSimpleName());
            Toast.makeText(owner,"Unable to save correction",Toast.LENGTH_SHORT).show();
        }
    }

    private void initPrefs(Context context) {
        if(prefs==null) prefs=context.getApplicationContext().getSharedPreferences("smartbook_phrase_hyphenation_v1",Context.MODE_PRIVATE);
    }
    private List<HyphenationPolicy.Rule> rules(String key) throws Exception {
        String json=prefs.getString(key,"[]");
        Cached cached=cache.get(key);
        if(cached!=null && cached.json.equals(json)) return cached.rules;
        JSONArray array=new JSONArray(json);
        List<HyphenationPolicy.Rule> list=new ArrayList<>();
        for(int i=0;i<array.length();i++) {
            JSONObject o=array.getJSONObject(i);
            list.add(new HyphenationPolicy.Rule(o.getString("from"),o.getString("to"),
                o.has("chapter")?o.getString("chapter"):null,o.optInt("paragraph",-1),
                o.optString("fingerprint",null),o.optInt("offset",-1)));
        }
        List<HyphenationPolicy.Rule> result=Collections.unmodifiableList(list);
        cache.put(key,new Cached(json,result));
        return result;
    }
    private static String hash(String text) throws Exception {
        byte[] bytes=MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder out=new StringBuilder(64);
        for(byte b:bytes){int v=b&255;out.append(Character.forDigit(v>>>4,16)).append(Character.forDigit(v&15,16));}
        return out.toString();
    }
    private static Activity activity(Context c) {
        for(int i=0;c!=null&&i<32;i++) {
            if(c instanceof Activity)return (Activity)c;
            if(!(c instanceof ContextWrapper))return null;
            Context next=((ContextWrapper)c).getBaseContext(); if(next==c)return null;c=next;
        }
        return null;
    }
    private static Field field(Class<?> owner,String name)throws Exception {
        Field f=owner.getDeclaredField(name);f.setAccessible(true);return f;
    }
    private void diag(String message) {
        if(diagnostics.getAndIncrement()<100)XposedBridge.log("[SmartBookPhrase] "+message);
    }
}
