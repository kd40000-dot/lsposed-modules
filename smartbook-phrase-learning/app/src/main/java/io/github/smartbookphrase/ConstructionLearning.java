package io.github.smartbookphrase;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.Spannable;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.text.style.UpdateAppearance;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;
import android.graphics.drawable.BitmapDrawable;
import java.lang.ref.WeakReference;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Native dictionary entries with a metadata-only list of discontinuous pattern keys. */
final class ConstructionLearning {
    private static final int DRACULA_RED=0xffff5555;
    private static final String PREFS="smartbook_phrase_constructions_v1";
    private static volatile ConstructionLearning active;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicInteger diagnostics=new AtomicInteger();
    private final Map<TextView,Rendered> visible=new WeakHashMap<>();
    // Worker-only cache of native dictionary presence. Never persists definitions/status.
    private final Map<String,Boolean> presence=new HashMap<>();
    private long presenceEpoch=Long.MIN_VALUE;
    private boolean refreshPosted;
    private final Class<?> reader,custom,callback;
    private final Field popupManager,managerEnv,managerSheet,managerMode,selectionParagraph,
        selectionContext,modeId,customTitle,source,target;
    private final Method environmentLanguage,openTranslation,clearSelection,popupShow;
    private final Constructor<?> actionCtor,requestCtor;
    private final Object unit,selectionScope,defaultTranslation;

    private static final class Rendered {
        final WeakReference<CharSequence> text;
        final WeakReference<Object> repo;
        final Object language;
        final int green;
        final Method learnedState;
        long revision;
        Rendered(CharSequence text,Object repo,Object lang,int green,Method learned){
            this.text=new WeakReference<>(text);this.repo=new WeakReference<>(repo);
            language=lang;this.green=green;learnedState=learned;
        }
    }
    private static final class Colored extends CharacterStyle implements UpdateAppearance {
        final int color;
        Colored(int c){color=c;}
        @Override public void updateDrawState(TextPaint p){p.setColor(color);}
    }
    private static final class Found {
        final ConstructionPolicy.Match match;
        final boolean learned;
        Found(ConstructionPolicy.Match match,boolean learned){this.match=match;this.learned=learned;}
    }
    private ConstructionLearning(ClassLoader l)throws Exception{
        reader=type(l,"com.kursx.smartbook.reader.ReaderActivity");
        Class<?> popup=type(l,"lsa"),manager=type(l,"mkc"),env=type(l,"eg9"),
            j3c=type(l,"j3c"),sheet=type(l,"s81"),mode=type(l,"ml9"),lang=type(l,"gb3"),
            request=type(l,"tmc"),scope=type(l,"anc"),action=type(l,"jsa");
        custom=type(l,"wk9");callback=type(l,"qn4");
        popupManager=field(popup,"record");managerEnv=field(manager,"fun");
        managerSheet=field(manager,"public");managerMode=field(manager,"default");
        selectionParagraph=field(j3c,"public");selectionContext=field(j3c,"strictfp");
        modeId=field(mode,"transient");customTitle=field(custom,"fun");
        source=field(lang,"transient");target=field(lang,"record");
        environmentLanguage=method(env,"record");
        openTranslation=method(sheet,"abstract",request,mode);
        clearSelection=method(manager,"public");
        popupShow=method(popup,"public",type(l,"com.kursx.smartbook.shared.ReaderText"),j3c,ArrayList.class);
        actionCtor=action.getDeclaredConstructor(String.class,BitmapDrawable.class,callback,int.class);
        requestCtor=request.getDeclaredConstructor(String.class,scope,lang,String.class,String.class,List.class,List.class,String.class);
        actionCtor.setAccessible(true);requestCtor.setAccessible(true);
        unit=field(type(l,"tyc"),"transient").get(null);
        selectionScope=field(scope,"var").get(null);
        defaultTranslation=field(type(l,"ll9"),"INSTANCE").get(null);
        if(popupManager.getType()!=manager || managerEnv.getType()!=env || managerSheet.getType()!=sheet ||
            managerMode.getType()!=mode || environmentLanguage.getReturnType()!=lang ||
            source.getType()!=String.class || target.getType()!=String.class ||
            selectionParagraph.getType()!=String.class || selectionContext.getType()!=String.class ||
            !callback.isInterface() || !mode.isInstance(defaultTranslation) ||
            !(selectionScope instanceof Enum) || !"Selection".equals(((Enum<?>)selectionScope).name()) ||
            !type(l,"jz5").equals(openTranslation.getReturnType()) || clearSelection.getReturnType()!=void.class ||
            popupShow.getReturnType()!=void.class || unit==null)throw new IllegalStateException("Construction signatures changed");
    }
    static void install(ClassLoader loader){
        try{
            ConstructionLearning c=new ConstructionLearning(loader);
            XposedBridge.hookMethod(c.popupShow,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    try{c.addActions(p);}catch(Throwable t){c.log("Construction menu fallback: "+t.getClass().getSimpleName());}
                }
            });
            active=c;
            XposedBridge.log("[SmartBookPhrase] Alpha 20 construction selection hooks installed");
        }catch(Throwable t){XposedBridge.log("[SmartBookPhrase] Construction feature unavailable: "+t.getClass().getSimpleName());}
    }
    private SharedPreferences prefs(Context c){return c.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE);}
    private String pair(Object lang)throws Exception{
        String s=(String)source.get(lang),t=(String)target.get(lang);
        return s==null || t==null?null:s+" -> "+t;
    }
    private Set<String> keys(Context context,Object lang)throws Exception{
        String pair=pair(lang);
        return pair==null?Collections.emptySet():new TreeSet<>(prefs(context).getStringSet(pair,Collections.emptySet()));
    }
    private void register(Context context,Object lang,String key)throws Exception{
        String pair=pair(lang);
        if(pair==null)throw new IllegalStateException("No language pair");
        Set<String> next=new HashSet<>(prefs(context).getStringSet(pair,Collections.emptySet()));
        if(next.add(key))prefs(context).edit().putStringSet(pair,next).apply();
        refreshAll();
    }
    private void addActions(XC_MethodHook.MethodHookParam p)throws Exception{
        if(Looper.myLooper()!=Looper.getMainLooper() || !(p.args[0] instanceof TextView) ||
                !(p.args[2] instanceof ArrayList) || p.args[1]==null)return;
        TextView view=(TextView)p.args[0];
        Activity owner=activity(view.getContext());
        if(owner==null || !reader.isInstance(owner) || owner.isFinishing() || owner.isDestroyed())return;
        Object manager=popupManager.get(p.thisObject);
        Object lang=environmentLanguage.invoke(managerEnv.get(manager));
        if(lang==null || pair(lang)==null)return;
        String paragraph=view.getText().toString();
        int a=Math.min(view.getSelectionStart(),view.getSelectionEnd()),
            z=Math.max(view.getSelectionStart(),view.getSelectionEnd());
        if(!ConstructionPolicy.completeSelection(paragraph,a,z))return;
        String selected=paragraph.substring(a,z);
        List<ConstructionPolicy.Token> words=ConstructionPolicy.tokens(selected);
        // Keep the entire paragraph as translation context, never a fabricated
        // contiguous selection of the separated components.
        String context=paragraph.equals(selectionParagraph.get(p.args[1]))?
            (String)selectionContext.get(p.args[1]):paragraph;
        if(context==null || context.isEmpty())context=paragraph;
        final String capturedContext=context;
        ArrayList<Object> actions=new ArrayList<>((ArrayList<?>)p.args[2]);
        WeakReference<Activity> weakOwner=new WeakReference<>(owner);
        WeakReference<TextView> weakView=new WeakReference<>(view);
        WeakReference<Object> weakManager=new WeakReference<>(manager);
        if(words.size()>=3 && words.size()<=ConstructionPolicy.MAX_SELECTION_WORDS){
            actions.add(action("Construction",()->{
                Activity o=weakOwner.get();TextView v=weakView.get();Object m=weakManager.get();
                if(!current(o,v,m,paragraph))return;
                ((PopupWindow)p.thisObject).dismiss();
                v.post(()->choose(o,v,m,lang,paragraph,capturedContext,selected,words));
            }));
        }
        List<String> related=new ArrayList<>();
        for(String key:keys(owner,lang)){
            for(ConstructionPolicy.Match match:ConstructionPolicy.find(paragraph,key)){
                boolean overlaps=false;
                for(ConstructionPolicy.Range range:match.parts)if(a<range.end && z>range.start){overlaps=true;break;}
                if(overlaps){related.add(key);break;}
            }
        }
        if(!related.isEmpty()){
            actions.add(action("Open construction",()->{
                Activity o=weakOwner.get();TextView v=weakView.get();Object m=weakManager.get();
                if(!current(o,v,m,paragraph))return;
                ((PopupWindow)p.thisObject).dismiss();
                v.post(()->{
                    if(!current(o,v,m,paragraph))return;
                    if(related.size()==1)open(o,m,lang,related.get(0),capturedContext,paragraph);
                    else new AlertDialog.Builder(o).setTitle("Open construction")
                        .setItems(related.toArray(new String[0]),(d,i)->{
                            if(current(o,v,m,paragraph))open(o,m,lang,related.get(i),capturedContext,paragraph);
                        }).show();
                });
            }));
        }
        if(actions.size()!=((ArrayList<?>)p.args[2]).size())p.args[2]=actions;
    }
    private Object action(String label,Runnable run)throws Exception{
        Object proxy=Proxy.newProxyInstance(callback.getClassLoader(),new Class<?>[]{callback},(p,m,a)->{
            switch(m.getName()){
                case "invoke":run.run();return unit;
                case "hashCode":return System.identityHashCode(p);
                case "equals":return a!=null && a.length==1 && p==a[0];
                case "toString":return "SmartBookPhrase construction action";
                default:return null;
            }
        });
        return actionCtor.newInstance(label,null,proxy,2);
    }
    private boolean current(Activity owner,TextView view,Object manager,String paragraph){
        return owner!=null && view!=null && manager!=null && !owner.isFinishing() &&
            !owner.isDestroyed() && view.isAttachedToWindow() && paragraph.equals(view.getText().toString());
    }
    private void choose(Activity owner,TextView view,Object manager,Object lang,String paragraph,
            String context,String selected,List<ConstructionPolicy.Token> words){
        if(!current(owner,view,manager,paragraph))return;
        String[] labels=new String[words.size()];
        for(int i=0;i<labels.length;i++)labels[i]=words.get(i).text;
        boolean[] chosen=new boolean[labels.length];
        AlertDialog dialog=new AlertDialog.Builder(owner)
            .setTitle("Select construction components")
            .setMultiChoiceItems(labels,chosen,(d,i,on)->{
                chosen[i]=on;
                String key=ConstructionPolicy.key(selected,chosen);
                AlertDialog a=(AlertDialog)d;
                a.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(key!=null);
                a.setTitle(key==null?"Select separated components":key);
            })
            .setPositiveButton("Translate",(d,w)->{
                String key=ConstructionPolicy.key(selected,chosen);
                if(key!=null && current(owner,view,manager,paragraph))open(owner,manager,lang,key,context,paragraph);
            }).setNegativeButton(android.R.string.cancel,null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
    }
    private void open(Activity owner,Object manager,Object lang,String key,String context,String paragraph){
        try{
            if(owner.isFinishing() || owner.isDestroyed() || !ConstructionPolicy.isKey(key))return;
            Object now=environmentLanguage.invoke(managerEnv.get(manager));
            if(now==null || !pair(lang).equals(pair(now)))return;
            Object mode=managerMode.get(manager);
            if(mode==null || !SavedDefinitionPolicy.translationTab((String)modeId.get(mode),
                custom.isInstance(mode)?(String)customTitle.get(mode):null))mode=defaultTranslation;
            Object req=requestCtor.newInstance(key,selectionScope,now,context,paragraph,
                new ArrayList<>(),new ArrayList<>(),null);
            register(owner,now,key);
            openTranslation.invoke(managerSheet.get(manager),req,mode);
            clearSelection.invoke(manager);
            log("Construction opened through native translation");
        }catch(Throwable t){
            log("Construction translation fallback: "+t.getClass().getSimpleName());
            Toast.makeText(owner,"Unable to open construction translation",Toast.LENGTH_SHORT).show();
        }
    }
    static void render(TextView view,Object repo,Object lang,int green,Method learned){
        ConstructionLearning c=active;
        if(c==null || Looper.myLooper()!=Looper.getMainLooper())return;
        try{
            if(!(view.getText() instanceof Spannable))return;
            Rendered r=new Rendered(view.getText(),repo,lang,green,learned);
            c.visible.put(view,r);c.update(view,r);
        }catch(Throwable t){c.log("Construction render skipped: "+t.getClass().getSimpleName());}
    }
    static void refreshAll(){
        ConstructionLearning c=active;
        if(c==null)return;
        c.main.post(()->{
            if(c.refreshPosted)return;
            c.refreshPosted=true;
            c.main.postDelayed(()->{
                c.refreshPosted=false;
                for(Map.Entry<TextView,Rendered> e:new ArrayList<>(c.visible.entrySet())){
                    TextView v=e.getKey();Rendered r=e.getValue();
                    if(v==null || r==null)continue;
                    if(v.getText()!=r.text.get()){c.visible.remove(v);continue;}
                    try{c.update(v,r);}catch(Throwable t){c.log("Construction refresh skipped: "+t.getClass().getSimpleName());}
                }
            },80);
        });
    }
    private void update(TextView view,Rendered r)throws Exception{
        CharSequence text=r.text.get();Object repo=r.repo.get();
        if(text==null || text!=view.getText() || !(text instanceof Spannable) || repo==null)return;
        long revision=++r.revision;
        String s=(String)source.get(r.language),t=(String)target.get(r.language);
        if(s==null || t==null)return;
        List<Found> found=new ArrayList<>();
        Set<String> registered=keys(view.getContext(),r.language);
        for(String key:registered){
            List<ConstructionPolicy.Match> matches=ConstructionPolicy.find(text.toString(),key);
            if(matches.isEmpty())continue;
            boolean learned=Boolean.TRUE.equals(r.learnedState.invoke(repo,r.language,key));
            for(ConstructionPolicy.Match m:matches)found.add(new Found(m,learned));
        }
        if(found.isEmpty()){paint(view,r,Collections.emptyList(),Collections.emptySet());return;}
        long epoch=SavedDefinitions.constructionEpoch();
        WeakReference<TextView> ref=new WeakReference<>(view);
        worker.execute(()->{
            Set<String> red=new HashSet<>();
            try{
                if(presenceEpoch!=epoch){presence.clear();presenceEpoch=epoch;}
                for(Found f:found){
                    if(f.learned)continue;
                    String key=f.match.key,cacheKey=s+"\u0000"+t+"\u0000"+key;
                    Boolean has=presence.get(cacheKey);
                    if(has==null){
                        has=SavedDefinitions.hasConstructionCard(key,s,t);
                        if(has!=null)presence.put(cacheKey,has);
                    }
                    if(Boolean.TRUE.equals(has))red.add(key);
                }
            }catch(Throwable failure){log("Construction dictionary lookup skipped: "+failure.getClass().getSimpleName());}
            main.post(()->{
                TextView v=ref.get();
                if(v==null || visible.get(v)!=r || v.getText()!=r.text.get() || r.revision!=revision)return;
                if(epoch!=SavedDefinitions.constructionEpoch()){refreshAll();return;}
                paint(v,r,found,red);
            });
        });
    }
    private void paint(TextView view,Rendered r,List<Found> found,Set<String> red){
        if(visible.get(view)!=r || view.getText()!=r.text.get() || !(view.getText() instanceof Spannable))return;
        Spannable text=(Spannable)view.getText();
        Colored[] old=text.getSpans(0,text.length(),Colored.class);
        for(Colored c:old)text.removeSpan(c);
        boolean painted=false;
        // Green takes precedence if learned and unlearned constructions overlap.
        for(boolean learned:new boolean[]{false,true})for(Found f:found){
            if(f.learned!=learned || !learned && !red.contains(f.match.key))continue;
            for(ConstructionPolicy.Range range:f.match.parts){
                text.setSpan(new Colored(learned?r.green:DRACULA_RED),range.start,range.end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                painted=true;
            }
        }
        if(painted || old.length>0)view.invalidate();
    }
    private static Class<?> type(ClassLoader l,String n)throws Exception{return Class.forName(n,false,l);}
    private static Field field(Class<?> owner,String n)throws Exception{Field f=owner.getDeclaredField(n);f.setAccessible(true);return f;}
    private static Method method(Class<?> owner,String n,Class<?>...args)throws Exception{Method m=owner.getDeclaredMethod(n,args);m.setAccessible(true);return m;}
    private static Activity activity(Context c){
        for(int i=0;c!=null&&i<32;i++){
            if(c instanceof Activity)return (Activity)c;
            if(!(c instanceof ContextWrapper))return null;
            Context next=((ContextWrapper)c).getBaseContext();if(next==c)return null;c=next;
        }
        return null;
    }
    private void log(String s){if(diagnostics.getAndIncrement()<150)XposedBridge.log("[SmartBookPhrase] "+s);}
}
