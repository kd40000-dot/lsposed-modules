package io.github.smartbookphrase;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.View;
import android.widget.TextView;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipFile;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Reader-only dictionary-first translation for the verified Smart Book build.
 * Uses the active native SQLDelight query and adapter; never writes vocabulary,
 * opens a separate DB, or inserts saved definitions into remote translation history.
 */
final class SavedDefinitions {
    private static final String MANUAL="Generate AI translation";
    private static final String PREFER="prefer_saved_definitions";
    private static final String SETTINGS="smartbook_phrase_reader_v1";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicInteger diagnostics=new AtomicInteger();
    private volatile WeakReference<Object> provider=new WeakReference<>(null);
    // All UI and request maps are main-thread confined.
    private final WeakHashMap<View,Request> current=new WeakHashMap<>();
    private final WeakHashMap<Object,Request> savedAdapters=new WeakHashMap<>();
    private final Class<?> reader,custom,dao,bodyHolder;
    private final Method dispatch, selected, selectedText, requestData, fragmentActivity, fragmentView,
        adapterFactory, setRows, setAdapter, getAdapter, providerGet, getQueries, execute, withTranslations;
    private final Field repoProvider,tabPairs,pairFirst,pager,pages,modeId,customTitle,
        requestLanguage,sourceLanguage,targetLanguage,wrapperDb,wordQueries,
        cardWord,cardSource,cardTarget,cardDeleted,cardContext,cardContextTranslation,
        joinedTranslations,translationText,translationContext,bodyText,adapterHeader,adapterRows;
    private final Constructor<?> queryConstructor,mapperConstructor;

    private static final class Request {
        final WeakReference<Object> fragment;
        final WeakReference<View> page, root;
        final WeakReference<Object> adapter;
        final Object providerChoice,selection,mode;
        final int index;
        final String word,source,target;
        boolean completed;
        Request(Object fragment,View page,View root,Object adapter,Object providerChoice,Object selection,Object mode,
                int index,String word,String source,String target) {
            this.fragment=new WeakReference<>(fragment);
            this.page=new WeakReference<>(page);
            this.root=new WeakReference<>(root);
            this.adapter=new WeakReference<>(adapter);
            this.providerChoice=providerChoice;this.selection=selection;this.mode=mode;
            this.index=index;this.word=word;this.source=source;this.target=target;
        }
    }

    static void install(ClassLoader loader, String apk) {
        List<XC_MethodHook.Unhook> hooks=new ArrayList<>();
        try {
            // Mapper case 29 and query executor are in different DEX files.
            if(!checkDex(apk,"classes.dex","35c34cb6a0e95c0a1bb90807599c9bc7df89f67b4c1e8c902ab26af2949e80ed") ||
               !checkDex(apk,"classes4.dex","02e8ed32f6378e912997661a8753a8475419193de4efa4d70084a59a74813ce5")) {
                XposedBridge.log("[SmartBookPhrase] Saved definitions disabled: extra DEX fingerprint mismatch");
                return;
            }
            SavedDefinitions feature=new SavedDefinitions(loader);
            Class<?> repository=type(loader,"nnd"), env=type(loader,"eg9");
            Field envRepo=field(env,"continue");
            XC_MethodHook capture=new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object repo=repository.isInstance(p.thisObject)?p.thisObject:envRepo.get(p.thisObject);
                        if(repository.isInstance(repo))feature.provider=new WeakReference<>(feature.repoProvider.get(repo));
                    }catch(Throwable t){feature.log("Dictionary provider capture failed: "+t.getClass().getSimpleName());}
                }
            };
            hooks.addAll(XposedBridge.hookAllConstructors(repository,capture));
            hooks.addAll(XposedBridge.hookAllConstructors(env,capture));
            hooks.add(XposedBridge.hookMethod(feature.dispatch,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try{feature.intercept(p);}catch(Throwable t){feature.log("Dictionary-first fallback: "+t.getClass().getSimpleName());}
                }
            }));
            Method bind=method(type(loader,"pl"),"onBindViewHolder",type(loader,"androidx.recyclerview.widget.COM3"),int.class);
            hooks.add(XposedBridge.hookMethod(bind,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    try{feature.bindSavedRow(p);}catch(Throwable t){feature.log("Saved row binding skipped: "+t.getClass().getSimpleName());}
                }
            }));
            XposedBridge.log("[SmartBookPhrase] Alpha 12 dictionary-first translation hooks installed");
        }catch(Throwable t){
            for(int i=hooks.size()-1;i>=0;i--)try{hooks.get(i).unhook();}catch(Throwable ignored){}
            XposedBridge.log("[SmartBookPhrase] Saved definitions unavailable: "+t.getClass().getSimpleName());
        }
    }

    private SavedDefinitions(ClassLoader l)throws Exception{
        Class<?> fragment=type(l,"dlc"),mode=type(l,"ml9"),providerType=type(l,"jq2"),
            selection=type(l,"nxa"),request=type(l,"tmc"),lang=type(l,"gb3"),pair=type(l,"tl8"),
            pagerType=type(l,"rad"),recycler=type(l,"androidx.recyclerview.widget.RecyclerView"),
            adapter=type(l,"androidx.recyclerview.widget.LpT7"),pl=type(l,"pl"),
            dbProvider=type(l,"pp2"),nativeRepo=type(l,"nnd"),queries=type(l,"wkd"),db=type(l,"tab"),
            queryContainer=type(l,"cu0"),query=type(l,"iid"),mapper=type(l,"g5d"),
            card=type(l,"vhd"),joined=type(l,"ujd"),translation=type(l,"omd");
        reader=type(l,"com.kursx.smartbook.reader.ReaderActivity");
        custom=type(l,"wk9");dao=type(l,"d23");bodyHolder=type(l,"f3c");
        dispatch=method(fragment,"companion",providerType,int.class);
        selected=method(fragment,"protected");selectedText=method(selection,"transient");
        requestData=method(fragment,"new");
        fragmentActivity=fragment.getMethod("getActivity");fragmentView=fragment.getMethod("getView");
        adapterFactory=method(fragment,"super",int.class,mode);setRows=method(pl,"record",List.class);
        setAdapter=recycler.getMethod("setAdapter",adapter);getAdapter=recycler.getMethod("getAdapter");
        repoProvider=field(nativeRepo,"transient");providerGet=method(dbProvider,"get");
        getQueries=method(dao,"public");wrapperDb=field(queries,"transient");wordQueries=field(db,"goto");
        queryConstructor=query.getDeclaredConstructor(queryContainer,String.class,String.class,mapper);
        queryConstructor.setAccessible(true);
        mapperConstructor=mapper.getDeclaredConstructor(byte.class);mapperConstructor.setAccessible(true);
        execute=method(type(l,"q9f"),"else");withTranslations=method(queries,"continue",card);
        tabPairs=field(fragment,"goto");pairFirst=field(pair,"inline");pager=field(fragment,"package");
        pages=field(pagerType,"transient");modeId=field(mode,"transient");customTitle=field(custom,"fun");
        requestLanguage=field(request,"fun");sourceLanguage=field(lang,"transient");targetLanguage=field(lang,"record");
        cardWord=field(card,"record");cardSource=field(card,"where");cardTarget=field(card,"public");
        cardDeleted=field(card,"default");cardContext=field(card,"lateinit");cardContextTranslation=field(card,"assert");
        joinedTranslations=field(joined,"record");translationText=field(translation,"record");translationContext=field(translation,"null");
        bodyText=field(bodyHolder,"return");adapterHeader=field(pl,"this");adapterRows=field(pl,"import");
        if(dispatch.getReturnType()!=void.class || adapterFactory.getReturnType()!=pl ||
            getQueries.getReturnType()!=queries || execute.getReturnType()!=List.class ||
            withTranslations.getReturnType()!=joined || !View.class.isAssignableFrom(recycler) ||
            wordQueries.getType()!=queryContainer || wrapperDb.getType()!=db ||
            repoProvider.getType()!=dbProvider || cardDeleted.getType()!=long.class ||
            adapterHeader.getType()!=boolean.class || bodyText.getType()!=TextView.class)
            throw new IllegalStateException("Dictionary signatures changed");
    }

    private void intercept(XC_MethodHook.MethodHookParam p)throws Throwable{
        if(Looper.myLooper()!=Looper.getMainLooper())return;
        Object fragment=p.thisObject;
        Activity owner=(Activity)fragmentActivity.invoke(fragment);
        if(owner==null || !reader.isInstance(owner) || owner.isFinishing() || owner.isDestroyed())return;
        Object choice=p.args[0];
        // Don't intercept share/external actions, or any of the nontranslation tabs.
        if(!(choice instanceof Enum) || "Share".equals(((Enum<?>)choice).name()) ||
                "External".equals(((Enum<?>)choice).name()))return;
        int index=(Integer)p.args[1];
        List<?> pairs=(List<?>)tabPairs.get(fragment);
        List<?> recyclers=(List<?>)pages.get(pager.get(fragment));
        if(index<0 || index>=pairs.size() || index>=recyclers.size())return;
        Object mode=pairFirst.get(pairs.get(index));
        if(mode==null)return;
        String id=(String)modeId.get(mode);
        String title=custom.isInstance(mode)?(String)customTitle.get(mode):null;
        if(!SavedDefinitionPolicy.translationTab(id,title))return;
        View page=(View)recyclers.get(index), root=(View)fragmentView.invoke(fragment);
        if(page==null || root==null)return;
        // A newly dispatched request always invalidates an older pending one for this page.
        current.remove(page);
        SharedPreferences prefs=owner.getSharedPreferences(SETTINGS,Context.MODE_PRIVATE);
        if(!prefs.getBoolean(PREFER,true))return;
        Object activeProvider=provider.get();
        if(activeProvider==null){log("Dictionary-first: native dictionary provider unavailable");return;}
        Object selection=selected.invoke(fragment);
        if(selection==null)return;
        String word=(String)selectedText.invoke(selection);
        Object languages=requestLanguage.get(requestData.invoke(fragment));
        String source=(String)sourceLanguage.get(languages), target=(String)targetLanguage.get(languages);
        if(SavedDefinitionPolicy.key(word).isEmpty() || word.length()>3000 || source==null || target==null)return;
        Object loading=adapterFactory.invoke(fragment,index,mode);
        setRows.invoke(loading,Collections.singletonList(""));
        setAdapter.invoke(page,loading);
        Request r=new Request(fragment,page,root,loading,choice,selection,mode,index,word,source,target);
        current.put(page,r);
        p.setResult(null);
        // Timeout is a fallback, not a second request; late lookups cannot update a newer page.
        main.postDelayed(()->finish(r,Collections.emptyList(),"lookup timeout"),2500);
        worker.execute(()->{
            List<String> rows=Collections.emptyList();String reason="not saved";
            try{
                Object activeDao=providerGet.invoke(activeProvider);
                if(dao.isInstance(activeDao)){rows=lookup(activeDao,r);if(!rows.isEmpty())reason="saved";}
                else reason="unsupported dictionary backend";
            }catch(Throwable t){reason="lookup failed: "+t.getClass().getSimpleName();}
            final List<String> found=rows;final String resultReason=reason;
            main.post(()->finish(r,found,resultReason));
        });
    }

    private List<String> lookup(Object activeDao,Request request)throws Exception{
        Object queries=getQueries.invoke(activeDao);
        Object container=wordQueries.get(wrapperDb.get(queries));
        // Reuse the exact selectByTextSourceLanguage query and mapper from d23.extends.
        Object query=queryConstructor.newInstance(container,request.source,
                SavedDefinitionPolicy.key(request.word),mapperConstructor.newInstance((byte)29));
        List<?> cards=(List<?>)execute.invoke(query);
        List<SavedDefinitionPolicy.Entry> entries=new ArrayList<>();
        for(Object card:cards){
            if(!SavedDefinitionPolicy.matches(request.word,request.source,request.target,
                (String)cardWord.get(card),(String)cardSource.get(card),(String)cardTarget.get(card),
                cardDeleted.getLong(card)!=0))continue;
            Object joined=withTranslations.invoke(queries,card);
            String context=(String)cardContext.get(card), contextTranslation=(String)cardContextTranslation.get(card);
            for(Object tr:(List<?>)joinedTranslations.get(joined)){
                String definition=(String)translationText.get(tr);
                // The native DTO uses the translation's examples column as context.
                String example=(String)translationContext.get(tr);
                if(example==null || example.trim().isEmpty()){
                    example=context;
                    if(example!=null && !example.trim().isEmpty() && contextTranslation!=null &&
                        !contextTranslation.trim().isEmpty())example+="\n"+contextTranslation;
                }
                entries.add(new SavedDefinitionPolicy.Entry(definition,example));
            }
        }
        return SavedDefinitionPolicy.rows(entries);
    }

    private boolean stillCurrent(Request r)throws Exception{
        Object fragment=r.fragment.get(), adapter=r.adapter.get();
        View page=r.page.get(), root=r.root.get();
        if(fragment==null || page==null || root==null || adapter==null || current.get(page)!=r ||
            fragmentView.invoke(fragment)!=root || getAdapter.invoke(page)!=adapter)return false;
        Activity owner=(Activity)fragmentActivity.invoke(fragment);
        if(owner==null || !reader.isInstance(owner) || owner.isFinishing() || owner.isDestroyed())return false;
        Object now=selected.invoke(fragment);
        return now==r.selection && r.word.equals(selectedText.invoke(now));
    }

    private void finish(Request r,List<String> rows,String reason){
        if(r.completed)return;r.completed=true;
        try{
            if(!stillCurrent(r))return;
            if(rows.isEmpty()){log("Dictionary-first fallback: "+reason);nativeTranslation(r);return;}
            List<CharSequence> display=new ArrayList<>();
            display.add("Saved dictionary definition"+(rows.size()>1?"s":""));
            display.addAll(rows);display.add(MANUAL);
            Object adapter=r.adapter.get();
            savedAdapters.put(adapter,r);
            setRows.invoke(adapter,display);
            log("Dictionary-first: saved definitions displayed");
        }catch(Throwable t){
            log("Dictionary-first presentation failed: "+t.getClass().getSimpleName());
            try{if(stillCurrent(r))nativeTranslation(r);}catch(Throwable ignored){}
        }
    }

    private void nativeTranslation(Request r)throws Throwable{
        View page=r.page.get();Object fragment=r.fragment.get(),adapter=r.adapter.get();
        if(page==null || fragment==null)return;
        current.remove(page);
        if(adapter!=null)savedAdapters.remove(adapter);
        // Bypass only this interception. Original provider selection and native cache
        // behavior remain in effect. Does not write any dictionary data.
        XposedBridge.invokeOriginalMethod(dispatch,fragment,new Object[]{r.providerChoice,r.index});
    }

    private void bindSavedRow(XC_MethodHook.MethodHookParam p)throws Exception{
        Request r=savedAdapters.get(p.thisObject);
        if(r==null || p.hasThrowable() || !bodyHolder.isInstance(p.args[0]))return;
        int index=(Integer)p.args[1]-(adapterHeader.getBoolean(p.thisObject)?1:0);
        List<?> rows=(List<?>)adapterRows.get(p.thisObject);
        if(index<0 || index>=rows.size())return;
        TextView view=(TextView)bodyText.get(p.args[0]);
        if(index!=rows.size()-1){
            // Preserve exact saved spelling/punctuation rather than running markdown
            // or an AI parser over user-entered text.
            view.setText((CharSequence)rows.get(index));
            return;
        }
        SpannableString link=new SpannableString(MANUAL);
        link.setSpan(new ClickableSpan(){
            @Override public void onClick(View clicked){
                try{if(stillCurrent(r))nativeTranslation(r);}
                catch(Throwable t){log("Manual translation failed: "+t.getClass().getSimpleName());}
            }
        },0,link.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(link);view.setMovementMethod(LinkMovementMethod.getInstance());
    }

    private static boolean checkDex(String apk,String entry,String hash)throws Exception{
        try(ZipFile zip=new ZipFile(apk);InputStream in=zip.getInputStream(zip.getEntry(entry))){
            MessageDigest md=MessageDigest.getInstance("SHA-256");byte[] b=new byte[32768];int n;
            while((n=in.read(b))!=-1)md.update(b,0,n);
            StringBuilder out=new StringBuilder();for(byte v:md.digest())out.append(String.format(Locale.ROOT,"%02x",v&255));
            return hash.equals(out.toString());
        }
    }
    private static Class<?> type(ClassLoader l,String name)throws ClassNotFoundException{return Class.forName(name,false,l);}
    private static Field field(Class<?> owner,String name)throws Exception{
        Field f=owner.getDeclaredField(name);f.setAccessible(true);return f;
    }
    private static Method method(Class<?> owner,String name,Class<?>...args)throws Exception{
        Method m=owner.getDeclaredMethod(name,args);m.setAccessible(true);return m;
    }
    private void log(String message){if(diagnostics.getAndIncrement()<120)XposedBridge.log("[SmartBookPhrase] "+message);}
}
