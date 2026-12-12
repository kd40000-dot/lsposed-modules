package io.github.smartbookphrase;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.TextPaint;
import android.text.style.RelativeSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.text.method.MovementMethod;
import android.os.SystemClock;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.View;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.Toast;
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
    private static volatile SavedDefinitions activeConstructionLookup;
    static long constructionEpoch(){
        SavedDefinitions f=activeConstructionLookup;
        return f==null?-1:f.dictionaryEpoch.get();
    }
    // Called only on the construction worker. Return null if native data is unavailable.
    static Boolean hasConstructionCard(String key,String source,String target)throws Exception{
        SavedDefinitions f=activeConstructionLookup;
        if(f==null || !ConstructionPolicy.isKey(key))return null;
        Object provider=f.provider.get();
        if(provider==null)return null;
        Object dao=f.providerGet.invoke(provider);
        if(!f.dao.isInstance(dao))return null;
        Object queries=f.getQueries.invoke(dao);
        Object container=f.wordQueries.get(f.wrapperDb.get(queries));
        Object query=f.queryConstructor.newInstance(container,source,
            SavedDefinitionPolicy.key(key),f.mapperConstructor.newInstance((byte)29));
        for(Object card:(List<?>)f.execute.invoke(query)){
            if(SavedDefinitionPolicy.matches(key,source,target,(String)f.cardWord.get(card),
                (String)f.cardSource.get(card),(String)f.cardTarget.get(card),
                f.cardDeleted.getLong(card)!=0))return true;
        }
        return false;
    }
    private static final String MANUAL="Generate AI translation";
    private static final String PREFER="prefer_saved_definitions";
    private static final String SETTINGS="smartbook_phrase_reader_v1";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicInteger diagnostics=new AtomicInteger();
    private final AtomicInteger localBypasses=new AtomicInteger(), nativeTranslatorEntries=new AtomicInteger();
    private final int preferenceMenuId=View.generateViewId();
    private volatile WeakReference<Object> provider=new WeakReference<>(null);
    // Only the early native result identity is shared across threads. No persistent dictionary cache.
    private volatile WeakReference<Activity> foregroundReader=new WeakReference<>(null);
    private final Map<Object,Handoff> handoffs=Collections.synchronizedMap(new WeakHashMap<>());
    private final AtomicLong dictionaryEpoch=new AtomicLong();
    private final Map<String,Long> manualBypass=new ConcurrentHashMap<>();
    private final WeakHashMap<TextView,MovementMethod> movement=new WeakHashMap<>();
    private final WeakHashMap<Object,Set<Integer>> manualTabs=new WeakHashMap<>();
    private static final long HANDOFF_MS=2000;
    private static final class Handoff {
        final String word,source,target;
        final List<SavedDefinitionPolicy.Entry> entries;
        final long epoch,time;
        Handoff(String w,String s,String t,List<SavedDefinitionPolicy.Entry> e,long epoch){
            word=w;source=s;target=t;entries=e;this.epoch=epoch;time=SystemClock.elapsedRealtime();
        }
        boolean valid(String w,String s,String t,long generation){
            return epoch==generation && SystemClock.elapsedRealtime()-time<=HANDOFF_MS &&
                SavedDefinitionPolicy.key(word).equals(SavedDefinitionPolicy.key(w)) && source.equals(s) && target.equals(t);
        }
    }
    // All UI and request maps are main-thread confined.
    private final WeakHashMap<View,Request> current=new WeakHashMap<>();
    private final WeakHashMap<Object,Request> savedAdapters=new WeakHashMap<>();
    private final Class<?> reader,custom,dao,bodyHolder,panelAdapter,providerType;
    private final Method dispatch, selected, selectedText, requestData, fragmentActivity, fragmentView,
        adapterFactory, setRows, setAdapter, getAdapter, providerGet, getQueries, execute, withTranslations;
    private final Field repoProvider,tabPairs,pairFirst,pairSecond,pager,pages,modeId,customTitle,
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
        final boolean nativeSuppressed;
        boolean completed;
        List<CharSequence> savedRows;
        List<SavedDefinitionPolicy.Entry> entries=Collections.emptyList();
        final Set<Integer> expanded=new HashSet<>();
        final long started=SystemClock.elapsedRealtime();
        long epoch;
        boolean earlyResult;
        Request(Object fragment,View page,View root,Object adapter,Object providerChoice,Object selection,Object mode,
                int index,String word,String source,String target,boolean nativeSuppressed) {
            this.fragment=new WeakReference<>(fragment);
            this.page=new WeakReference<>(page);
            this.root=new WeakReference<>(root);
            this.adapter=new WeakReference<>(adapter);
            this.providerChoice=providerChoice;this.selection=selection;this.mode=mode;
            this.index=index;this.word=word;this.source=source;this.target=target;this.nativeSuppressed=nativeSuppressed;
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
                        if(repository.isInstance(repo)){
                            Object candidate=feature.repoProvider.get(repo);
                            if(candidate!=null){feature.provider=new WeakReference<>(candidate);feature.log("Dictionary-first: native provider captured");}
                        }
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
            // A preloaded translation can be installed directly in onViewCreated
            // without calling companion; keep its native rows until a lookup hits.
            Method opened=method(type(loader,"dlc"),"onViewCreated",View.class,android.os.Bundle.class);
            hooks.add(XposedBridge.hookMethod(opened,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(p.hasThrowable())return;
                    try{feature.initialPages(p.thisObject);}
                    catch(Throwable t){feature.log("Dictionary-first initial panel failed: "+t.getClass().getSimpleName());}
                }
            }));
            hooks.add(XposedBridge.hookMethod(feature.setRows,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    // Ignore late native result updates only for a still-current
                    // saved adapter. Manual override removes the guard first.
                    try{feature.keepSavedRows(p);}
                    catch(Throwable t){feature.log("Dictionary-first row guard failed: "+t.getClass().getSimpleName());}
                }
            }));
            Method bind=method(type(loader,"pl"),"onBindViewHolder",type(loader,"androidx.recyclerview.widget.COM3"),int.class);
            hooks.add(XposedBridge.hookMethod(bind,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    try{feature.restoreMovement(p);}catch(Throwable ignored){}
                }
                @Override protected void afterHookedMethod(MethodHookParam p){
                    try{feature.bindSavedRow(p);}catch(Throwable t){feature.log("Saved row binding skipped: "+t.getClass().getSimpleName());}
                }
            }));
            XposedBridge.log("[SmartBookPhrase] Alpha 15 dictionary-first translation hooks installed");
            // Optional integrations are isolated: never remove the proven dictionary hooks if one fails.
            feature.installEarly(loader);
            feature.installReaderPreference();
            feature.installTranslatorAudit(loader);
            feature.installNativeAccent();
            activeConstructionLookup=feature;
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
        custom=type(l,"wk9");dao=type(l,"d23");bodyHolder=type(l,"f3c");panelAdapter=pl;this.providerType=providerType;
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
        tabPairs=field(fragment,"goto");pairFirst=field(pair,"inline");pairSecond=field(pair,"return");pager=field(fragment,"package");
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

    private volatile Field nativeActionText;

    private void installNativeAccent(){
        try{
            Field f=field(bodyHolder,"var");
            if(f.getType()!=TextView.class)throw new IllegalStateException("Native action signature");
            nativeActionText=f;
        }catch(Throwable t){log("Dictionary-first native accent unavailable: "+t.getClass().getSimpleName());}
    }

    private boolean preference(Context owner){
        return owner.getSharedPreferences(SETTINGS,Context.MODE_PRIVATE).getBoolean(PREFER,true);
    }

    private void installReaderPreference(){
        try{
            Method menu=method(reader,"onCreateOptionsMenu",Menu.class);
            if(menu.getReturnType()!=boolean.class)throw new IllegalStateException("Reader menu signature");
            XposedBridge.hookMethod(menu,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    try{
                        if(p.hasThrowable() || !Boolean.TRUE.equals(p.getResult()))return;
                        Activity owner=(Activity)p.thisObject;
                        Menu items=(Menu)p.args[0];
                        if(items==null)return;
                        MenuItem toggle=items.findItem(preferenceMenuId);
                        if(toggle==null)toggle=items.add(Menu.NONE,preferenceMenuId,Menu.NONE,
                            "Prefer saved dictionary definitions");
                        toggle.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                        toggle.setCheckable(true).setChecked(preference(owner));
                        toggle.setOnMenuItemClickListener(item->{
                            try{
                                boolean next=!preference(owner);
                                owner.getSharedPreferences(SETTINGS,Context.MODE_PRIVATE).edit().putBoolean(PREFER,next).apply();
                                invalidate();
                                manualBypass.clear();
                                manualTabs.clear();
                                item.setChecked(next);
                                // The reader's current panel can hold a synthetic early result.
                                // Apply the setting to the next selection rather than mutating its adapter.
                                Toast.makeText(owner,next?"Saved definitions enabled for next selection":
                                    "Native translation enabled for next selection",Toast.LENGTH_SHORT).show();
                                log("Dictionary-first preference: "+(next?"enabled":"disabled"));
                            }catch(Throwable t){log("Dictionary-first preference update failed: "+t.getClass().getSimpleName());}
                            return true;
                        });
                    }catch(Throwable t){log("Dictionary-first reader menu failed: "+t.getClass().getSimpleName());}
                }
            });
            log("Dictionary-first reader preference installed");
        }catch(Throwable t){log("Dictionary-first reader preference unavailable: "+t.getClass().getSimpleName());}
    }

    private void installTranslatorAudit(ClassLoader l){
        try{
            // The native translation coroutine calls h05.protected for its provider request.
            // Observe entry only; this may resolve from a native cache and is not a token counter.
            Class<?> scope=type(l,"anc"),mode=type(l,"ml9");
            Method entry=method(type(l,"h05"),"protected",String.class,type(l,"gb3"),type(l,"bnc"),
                String.class,String.class,mode,scope,String.class,type(l,"dd2"));
            if(entry.getReturnType()!=Object.class)throw new IllegalStateException("Translator entry signature");
            XposedBridge.hookMethod(entry,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    try{
                        Activity owner=foregroundReader.get();
                        Object m=p.args[5],kind=p.args[6];
                        if(owner==null || owner.isFinishing() || owner.isDestroyed() || m==null ||
                                !(kind instanceof Enum))return;
                        String name=((Enum<?>)kind).name();
                        if(!"Word".equals(name)&&!"Selection".equals(name))return;
                        if(!SavedDefinitionPolicy.translationTab((String)modeId.get(m),
                                custom.isInstance(m)?(String)customTitle.get(m):null))return;
                        XposedBridge.log("[SmartBookPhrase] Dictionary-first audit: native provider entry #"+
                            nativeTranslatorEntries.incrementAndGet()+"; local bypasses="+localBypasses.get()+
                            "; preference="+preference(owner));
                    }catch(Throwable t){log("Dictionary-first audit skipped: "+t.getClass().getSimpleName());}
                }
            });
            log("Dictionary-first native translator audit installed");
        }catch(Throwable t){log("Dictionary-first native translator audit unavailable: "+t.getClass().getSimpleName());}
    }

    private void installEarly(ClassLoader l){
        List<XC_MethodHook.Unhook> early=new ArrayList<>();
        try{
            Class<?> task=type(l,"dmc"), result=type(l,"nxa"), payload=type(l,"h4c"),
                format=type(l,"r4c"), nativeFormat=type(l,"fnc"), action=type(l,"anc");
            Field state=field(task,"crossinline"), word=field(task,"val"), languages=field(task,"goto"),
                modes=field(task,"when"), scope=field(task,"switch"), choices=field(task,"typealias");
            Method mapProvider=method(type(l,"ey3"),"case",nativeFormat), id=format.getMethod("getId");
            Constructor<?> makePayload=payload.getDeclaredConstructor(String.class,format);
            Constructor<?> makeResult=result.getDeclaredConstructor(Object.class,String.class,String.class);
            makePayload.setAccessible(true);makeResult.setAccessible(true);
            if(state.getType()!=byte.class || word.getType()!=String.class || scope.getType()!=action ||
                !List.class.isAssignableFrom(choices.getType()) || mapProvider.getReturnType()!=providerType)
                throw new IllegalStateException("Early signatures changed");
            early.add(XposedBridge.hookMethod(Activity.class.getDeclaredMethod("onResume"),new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    Activity a=(Activity)p.thisObject;
                    foregroundReader=new WeakReference<>(reader.isInstance(a)?a:null);
                }
            }));
            early.add(XposedBridge.hookMethod(Activity.class.getDeclaredMethod("onPause"),new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    if(foregroundReader.get()==p.thisObject)foregroundReader=new WeakReference<>(null);
                }
            }));
            // Invalidate handoffs on known native dictionary writes, including coroutine resumes.
            for(Method m:dao.getDeclaredMethods()){
                String n=m.getName();
                if(n.equals("fun") || n.equals("strictfp") || n.equals("transient") || n.equals("continue") ||
                    n.equals("permits") || n.equals("abstract") || n.equals("assert")){
                    early.add(XposedBridge.hookMethod(m,new XC_MethodHook(){
                        @Override protected void beforeHookedMethod(MethodHookParam p){invalidate();}
                        @Override protected void afterHookedMethod(MethodHookParam p){invalidate();}
                    }));
                }
            }
            early.add(XposedBridge.hookMethod(method(task,"invokeSuspend",Object.class),new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    try{
                        // dmc is the native IO translation coroutine. Never do DB work on the UI thread
                        // or replace a suspended/resuming native request.
                        if(Looper.myLooper()==Looper.getMainLooper() || state.getByte(p.thisObject)!=0)return;
                        Activity owner=foregroundReader.get();
                        if(owner==null || owner.isFinishing() || owner.isDestroyed() ||
                            !preference(owner))return;
                        Object kind=scope.get(p.thisObject), mode=modes.get(p.thisObject);
                        if(!(kind instanceof Enum) || mode==null)return;
                        String scopeName=((Enum<?>)kind).name();
                        if(!"Word".equals(scopeName) && !"Selection".equals(scopeName))return;
                        if(!SavedDefinitionPolicy.translationTab((String)modeId.get(mode),
                                custom.isInstance(mode)?(String)customTitle.get(mode):null))return;
                        String w=(String)word.get(p.thisObject);
                        Object pair=languages.get(p.thisObject);
                        if(pair==null || SavedDefinitionPolicy.key(w).isEmpty() || w.length()>3000)return;
                        String s=(String)sourceLanguage.get(pair),t=(String)targetLanguage.get(pair);
                        if(s==null || t==null)return;
                        if(bypassActive(w,s,t)){log("Dictionary-first early: manual override");return;}
                        List<?> providers=(List<?>)choices.get(p.thisObject);
                        if(providers==null || providers.isEmpty())return;
                        Object first=providers.get(0);
                        if(!providerType.isInstance(first))return;
                        String name=((Enum<?>)first).name();
                        if("Share".equals(name)||"External".equals(name)||"CustomAi".equals(name))return;
                        Object selectedFormat=null;
                        for(Object f:format.getEnumConstants()){
                            if(mapProvider.invoke(null,f)==first){selectedFormat=f;break;}
                        }
                        if(selectedFormat==null){log("Dictionary-first early: no native provider format");return;}
                        Object nativeProvider=provider.get();
                        if(nativeProvider==null)return;
                        long start=SystemClock.elapsedRealtime(), generation=dictionaryEpoch.get();
                        Object activeDao=providerGet.invoke(nativeProvider);
                        if(!dao.isInstance(activeDao))return;
                        List<SavedDefinitionPolicy.Entry> entries=lookup(activeDao,w,s,t);
                        if(entries.isEmpty() || generation!=dictionaryEpoch.get() || foregroundReader.get()!=owner ||
                            bypassActive(w,s,t) || !preference(owner))return;
                        // Use the provider's actual native result format, verified by the app's own mapper.
                        // dmc normally returns nxa and writes remote history inside its body; we bypass
                        // that body on a local hit. The result is only passed to native reader UI state.
                        String text=SavedDefinitionPolicy.definitionText(entries);
                        Object nativeResult=makeResult.newInstance(makePayload.newInstance(text,selectedFormat),
                            w,(String)id.invoke(selectedFormat));
                        handoffs.put(nativeResult,new Handoff(w,s,t,entries,generation));
                        p.setResult(nativeResult);
                        XposedBridge.log("[SmartBookPhrase] Dictionary-first audit: local bypass #"+
                            localBypasses.incrementAndGet()+"; native provider entries="+nativeTranslatorEntries.get()+
                            "; queryMs="+(SystemClock.elapsedRealtime()-start));
                        log("Dictionary-first early: local hit before native translation; queryMs="+
                            (SystemClock.elapsedRealtime()-start));
                    }catch(Throwable t){log("Dictionary-first early fallback: "+t.getClass().getSimpleName());}
                }
            }));
            log("Dictionary-first early IO path installed");
        }catch(Throwable t){
            for(int i=early.size()-1;i>=0;i--)try{early.get(i).unhook();}catch(Throwable ignored){}
            log("Dictionary-first early path unavailable: "+t.getClass().getSimpleName());
        }
    }

    private void invalidate(){
        dictionaryEpoch.incrementAndGet();
        ConstructionLearning.refreshAll();
        // Keep weak identity markers so a superseded early result can be recognized and re-queried.
    }

    private static String bypassKey(String w,String s,String t){
        return s+"\u0000"+t+"\u0000"+SavedDefinitionPolicy.key(w);
    }

    private boolean bypassActive(String w,String s,String t){
        String key=bypassKey(w,s,t);
        Long until=manualBypass.get(key);
        if(until==null)return false;
        if(until>=SystemClock.elapsedRealtime())return true;
        manualBypass.remove(key,until);return false;
    }

    private void intercept(XC_MethodHook.MethodHookParam p)throws Throwable{
        log("Dictionary-first: dispatch entered");
        if(begin(p.thisObject,p.args[0],(Integer)p.args[1],true))p.setResult(null);
    }

    private void initialPages(Object fragment)throws Throwable{
        if(Looper.myLooper()!=Looper.getMainLooper()){log("Dictionary-first: initial panel off main thread");return;}
        List<?> pairs=(List<?>)tabPairs.get(fragment);
        if(pairs==null){log("Dictionary-first: initial tabs unavailable");return;}
        log("Dictionary-first: initial panel opened; tabs="+pairs.size());
        for(int i=0;i<pairs.size();i++){
            try{begin(fragment,pairSecond.get(pairs.get(i)),i,false);}
            catch(Throwable t){log("Dictionary-first initial tab failed: "+t.getClass().getSimpleName());}
        }
    }

    private boolean begin(Object fragment,Object choice,int index,boolean suppressNative)throws Throwable{
        String path=suppressNative?"dispatch":"initial";
        if(Looper.myLooper()!=Looper.getMainLooper()){log("Dictionary-first "+path+": off main thread");return false;}
        Activity owner=(Activity)fragmentActivity.invoke(fragment);
        if(owner==null || !reader.isInstance(owner) || owner.isFinishing() || owner.isDestroyed()){
            log("Dictionary-first "+path+": not active reader ("+(owner==null?"null":owner.getClass().getSimpleName())+")");return false;
        }
        List<?> pairs=(List<?>)tabPairs.get(fragment);
        Object nativePager=pager.get(fragment);
        List<?> recyclers=nativePager==null?null:(List<?>)pages.get(nativePager);
        if(pairs==null || recyclers==null || index<0 || index>=pairs.size() || index>=recyclers.size()){
            log("Dictionary-first "+path+": page unavailable");return false;
        }
        Object mode=pairFirst.get(pairs.get(index));
        if(mode==null){log("Dictionary-first "+path+": no tab mode");return false;}
        String id=(String)modeId.get(mode);
        String title=custom.isInstance(mode)?(String)customTitle.get(mode):null;
        if(!SavedDefinitionPolicy.translationTab(id,title)){
            // Do not log custom prompt contents or titles.
            log("Dictionary-first "+path+": skipped nontranslation tab "+index+" (custom="+custom.isInstance(mode)+")");return false;
        }
        log("Dictionary-first "+path+": eligible translation tab "+index);
        if(!providerType.isInstance(choice) || "Share".equals(((Enum<?>)choice).name()) ||
                "External".equals(((Enum<?>)choice).name())){
            log("Dictionary-first "+path+": unsupported translation provider");return false;
        }
        View page=(View)recyclers.get(index), root=(View)fragmentView.invoke(fragment);
        if(page==null || root==null){log("Dictionary-first "+path+": view unavailable");return false;}
        if(!preference(owner)){log("Dictionary-first "+path+": preference off");return false;}
        Object activeProvider=provider.get();
        if(activeProvider==null){log("Dictionary-first "+path+": native dictionary provider unavailable");return false;}
        Object selection=selected.invoke(fragment);
        if(selection==null){log("Dictionary-first "+path+": selection unavailable");return false;}
        String word=(String)selectedText.invoke(selection);
        Object data=requestData.invoke(fragment);
        Object languages=data==null?null:requestLanguage.get(data);
        String source=languages==null?null:(String)sourceLanguage.get(languages);
        String target=languages==null?null:(String)targetLanguage.get(languages);
        if(SavedDefinitionPolicy.key(word).isEmpty() || word.length()>3000 || source==null || target==null){
            log("Dictionary-first "+path+": invalid selection or languages");return false;
        }
        // A manual override stays native on this selection/tab. Explicit provider dispatch
        // is allowed to switch back to native; a new selection object resets the override.
        Set<Integer> bypass=manualTabs.get(selection);
        if(bypass!=null && bypass.contains(index)){log("Dictionary-first "+path+": manual tab bypass");return false;}
        Object existing=getAdapter.invoke(page);
        Request previous=current.get(page);
        if(!suppressNative && previous!=null && stillCurrent(previous)){
            log("Dictionary-first initial: existing request retained");return false;
        }
        Object loading;
        if(suppressNative){
            loading=adapterFactory.invoke(fragment,index,mode);
            setRows.invoke(loading,Collections.singletonList(""));
            setAdapter.invoke(page,loading);
        }else{
            // Initial native pages can use a non-pl adapter: don't replace their UI.
            if(!panelAdapter.isInstance(existing)){
                log("Dictionary-first initial: unsupported panel adapter");return false;
            }
            loading=existing;
        }
        if(previous!=null){
            Object old=previous.adapter.get();if(old!=null)savedAdapters.remove(old);
        }
        Request r=new Request(fragment,page,root,loading,choice,selection,mode,index,word,source,target,suppressNative);
        current.put(page,r);
        r.epoch=dictionaryEpoch.get();
        Handoff handoff=handoffs.get(selection);
        r.earlyResult=handoff!=null;
        if(handoff!=null && handoff.valid(word,source,target,r.epoch)){
            finish(r,handoff.entries,"early handoff");
            return true;
        }
        log("Dictionary-first "+path+": lookup scheduled");
        main.postDelayed(()->finish(r,Collections.emptyList(),"lookup timeout"),2500);
        worker.execute(()->{
            List<SavedDefinitionPolicy.Entry> rows=Collections.emptyList();String reason="not saved";
            long start=SystemClock.elapsedRealtime();
            try{
                Object activeDao=providerGet.invoke(activeProvider);
                if(dao.isInstance(activeDao)){rows=lookup(activeDao,r.word,r.source,r.target);if(!rows.isEmpty())reason="saved";}
                else reason="unsupported dictionary backend";
            }catch(Throwable t){reason="lookup failed: "+t.getClass().getSimpleName();}
            final List<SavedDefinitionPolicy.Entry> found=rows;final String resultReason=reason;
            log("Dictionary-first: queryMs="+(SystemClock.elapsedRealtime()-start));
            main.post(()->finish(r,found,resultReason));
        });
        return true;
    }

    private void keepSavedRows(XC_MethodHook.MethodHookParam p)throws Exception{
        if(Looper.myLooper()!=Looper.getMainLooper())return;
        Request r=savedAdapters.get(p.thisObject);
        if(r==null || r.savedRows==null || p.args[0]==r.savedRows)return;
        if(stillCurrent(r)){
            p.setResult(null);
            log("Dictionary-first: ignored late native rows");
        }else savedAdapters.remove(p.thisObject);
    }

    private List<SavedDefinitionPolicy.Entry> lookup(Object activeDao,String word,String source,String target)throws Exception{
        Object queries=getQueries.invoke(activeDao);
        Object container=wordQueries.get(wrapperDb.get(queries));
        // Reuse the exact selectByTextSourceLanguage query and mapper from d23.extends.
        Object query=queryConstructor.newInstance(container,source,
                SavedDefinitionPolicy.key(word),mapperConstructor.newInstance((byte)29));
        List<?> cards=(List<?>)execute.invoke(query);
        List<SavedDefinitionPolicy.Entry> entries=new ArrayList<>();
        for(Object card:cards){
            if(!SavedDefinitionPolicy.matches(word,source,target,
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
        return SavedDefinitionPolicy.distinctEntries(entries);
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

    private void finish(Request r,List<SavedDefinitionPolicy.Entry> rows,String reason){
        if(r.completed)return;r.completed=true;
        try{
            if(!stillCurrent(r)){log("Dictionary-first: stale lookup discarded");return;}
            if(rows.isEmpty()){log("Dictionary-first fallback: "+reason);fallback(r);return;}
            Object fragment=r.fragment.get();
            Activity owner=fragment==null?null:(Activity)fragmentActivity.invoke(fragment);
            if(owner==null || !preference(owner) || r.epoch!=dictionaryEpoch.get()){
                log("Dictionary-first: preference or dictionary changed during lookup");fallback(r);return;
            }
            r.entries=rows;
            // A single native body row avoids the repeated row padding and full-size labels.
            List<CharSequence> display=Collections.singletonList(SavedDefinitionPolicy.definitionText(rows));
            Object adapter=r.adapter.get();
            r.savedRows=display;
            savedAdapters.put(adapter,r);
            setRows.invoke(adapter,display);
            log("Dictionary-first: saved definitions displayed; path="+reason+
                "; panelMs="+(SystemClock.elapsedRealtime()-r.started));
        }catch(Throwable t){
            log("Dictionary-first presentation failed: "+t.getClass().getSimpleName());
            try{if(stillCurrent(r))fallback(r);}catch(Throwable ignored){}
        }
    }

    private void fallback(Request r)throws Throwable{
        if(r.nativeSuppressed || r.earlyResult){nativeTranslation(r,false);return;}
        View page=r.page.get();Object adapter=r.adapter.get();
        if(page!=null && current.get(page)==r)current.remove(page);
        if(adapter!=null)savedAdapters.remove(adapter);
        // Initial path already has its original native rows; never duplicate its request.
    }

    private void nativeTranslation(Request r,boolean manual)throws Throwable{
        View page=r.page.get();Object fragment=r.fragment.get(),adapter=r.adapter.get();
        if(page==null || fragment==null)return;
        current.remove(page);
        if(adapter!=null)savedAdapters.remove(adapter);
        // The native request is asynchronous, so a thread-local bypass would not work.
        // Mark this exact word/language pair briefly; expire rather than keep a dictionary cache.
        if(manual){
            manualTabs.computeIfAbsent(r.selection,k->new HashSet<>()).add(r.index);
            XposedBridge.log("[SmartBookPhrase] Dictionary-first audit: manual native translation requested");
        }
        long now=SystemClock.elapsedRealtime();
        manualBypass.entrySet().removeIf(e->e.getValue()<now);
        manualBypass.put(bypassKey(r.word,r.source,r.target),now+15000);
        XposedBridge.invokeOriginalMethod(dispatch,fragment,new Object[]{r.providerChoice,r.index});
    }

    private void restoreMovement(XC_MethodHook.MethodHookParam p)throws Exception{
        if(!bodyHolder.isInstance(p.args[0]))return;
        TextView view=(TextView)bodyText.get(p.args[0]);
        if(movement.containsKey(view))view.setMovementMethod(movement.remove(view));
    }

    private void bindSavedRow(XC_MethodHook.MethodHookParam p)throws Exception{
        Request r=savedAdapters.get(p.thisObject);
        if(r==null || p.hasThrowable() || !bodyHolder.isInstance(p.args[0]) || !stillCurrent(r))return;
        int index=(Integer)p.args[1]-(adapterHeader.getBoolean(p.thisObject)?1:0);
        if(index!=0)return;
        TextView view=(TextView)bodyText.get(p.args[0]);
        int accent=nativeAccent(view,p.args[0]);
        renderSaved(view,r,accent);
    }

    private int nativeAccent(TextView view,Object holder){
        int body=view.getCurrentTextColor(), link=view.getLinkTextColors().getDefaultColor();
        try{
            Field f=nativeActionText;
            if(f!=null){
                TextView action=(TextView)f.get(holder);
                if(action!=null && action.getCurrentTextColor()!=body)return action.getCurrentTextColor();
            }
            // Some variants use the normal text color for links; resolve the
            // actual app theme accent instead of assuming white or hardcoding cyan.
            if(link==body){
                android.util.TypedValue value=new android.util.TypedValue();
                int attr=view.getResources().getIdentifier("colorAccent","attr",view.getContext().getPackageName());
                if(attr==0)attr=android.R.attr.colorAccent;
                if(view.getContext().getTheme().resolveAttribute(attr,value,true)){
                    if(value.resourceId!=0)return view.getContext().getColor(value.resourceId);
                    if(value.type>=android.util.TypedValue.TYPE_FIRST_COLOR_INT &&
                            value.type<=android.util.TypedValue.TYPE_LAST_COLOR_INT)return value.data;
                }
            }
        }catch(Throwable t){log("Dictionary-first action color fallback: "+t.getClass().getSimpleName());}
        return link;
    }

    private void renderSaved(TextView view,Request r,int accent){
        SpannableStringBuilder text=new SpannableStringBuilder();
        int captionColor=view.getTextColors().getDefaultColor();
        int muted=(captionColor&0x00ffffff)|0xaa000000;
        int start=text.length();
        text.append(r.entries.size()>1?"Saved dictionary definitions":"Saved dictionary definition");
        small(text,start,muted,0.64f);
        for(int i=0;i<r.entries.size();i++){
            SavedDefinitionPolicy.Entry entry=r.entries.get(i);
            text.append("\n\n");
            if(r.entries.size()>1)text.append(Integer.toString(i+1)).append(". ");
            text.append(entry.definition);
            if(entry.context!=null && !entry.context.trim().isEmpty()){
                text.append("\n");start=text.length();
                final int item=i;
                boolean open=r.expanded.contains(item);
                text.append(open?"Saved context ▴":"Saved context ▾");
                action(text,start,accent,()->{
                    try{
                        if(!stillCurrent(r))return;
                        if(!r.expanded.remove(item))r.expanded.add(item);
                        renderSaved(view,r,accent);
                    }catch(Throwable t){log("Saved context toggle failed: "+t.getClass().getSimpleName());}
                });
                if(open){
                    text.append("\n");start=text.length();
                    text.append(entry.context);small(text,start,muted,0.78f);
                }
            }
        }
        text.append("\n\n");start=text.length();text.append(MANUAL);
        action(text,start,accent,()->{
            try{if(stillCurrent(r))nativeTranslation(r,true);}
            catch(Throwable t){log("Manual translation failed: "+t.getClass().getSimpleName());}
        });
        if(!movement.containsKey(view))movement.put(view,view.getMovementMethod());
        view.setText(text);view.setMovementMethod(LinkMovementMethod.getInstance());
    }

    private static void small(SpannableStringBuilder text,int start,int color,float scale){
        text.setSpan(new RelativeSizeSpan(scale),start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(color),start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static void action(SpannableStringBuilder text,int start,int color,Runnable click){
        small(text,start,color,0.72f);
        text.setSpan(new ClickableSpan(){
            @Override public void onClick(View clicked){click.run();}
            @Override public void updateDrawState(TextPaint ds){ds.setColor(color);ds.setUnderlineText(false);}
        },start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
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
    private void log(String message){if(diagnostics.getAndIncrement()<500)XposedBridge.log("[SmartBookPhrase] "+message);}
}
