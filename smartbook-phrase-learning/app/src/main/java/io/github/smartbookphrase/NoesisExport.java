package io.github.smartbookphrase;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Add a destination to the native dictionary export list, preserving native selection/filters.
 * Transfer selected entries to the module-owned, explicitly authorized Noesis API exporter. */
final class NoesisExport {
    private static final String LABEL="Export to Noesis Dev", MARKER="SmartBookPhraseNoesisDev";
    private static final String EXTRA="io.github.smartbookphrase.NOESIS_DEV_EXPORT";
    private static final String PREFIX="smart-book-noesis-direct-";
    private static final String SCOPE="smartbookphrase.noesisExportScope";
    private final ThreadLocal<Object> dictionaryMenu=new ThreadLocal<>();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Class<?> dictionary,exportScreen,pair,card,translation,nativeList;
    private final Field menuFragment,first,second,callbackFirst,callbackSecond,viewModelFilters,filtersValue,exportButton;
    private final Method menuClick,freezeList,callback,route,viewModel,arguments,setArguments,onView,
        activity,router,exportModel,selectedCards,binding,word,translations,definition,shareUri;
    private final Constructor<?> pairCtor,eventCtor;
    private final Object txt,excel,unit;

    private NoesisExport(ClassLoader l)throws Exception{
        dictionary=type(l,"com.kursx.smartbook.dictionary.DictionaryFragment");
        exportScreen=type(l,"vy3");
        Class<?> menu=type(l,"w73"),lists=type(l,"t58"),list=type(l,"yv6"),
            cb=type(l,"wn6"),format=type(l,"yy3"),fragment=type(l,"androidx.fragment.app.Fragment"),
            model=type(l,"y93"),filter=type(l,"la3"),routeType=type(l,"e6a"),
            routeBase=type(l,"p4d"),filterDto=type(l,"com.kursx.smartbook.shared.dto.DictionaryOrderAndFiltersDto"),
            nativeEvent=type(l,"c6a"),exportState=type(l,"zy3"),screenBinding=type(l,"z71");
        nativeList=list;
        pair=type(l,"tl8");
        card=type(l,"com.kursx.smartbook.shared.dto.WordCardDto");
        translation=type(l,"com.kursx.smartbook.shared.dto.WordCardDto$Translation");
        menuFragment=field(menu,"record");first=field(pair,"inline");second=field(pair,"return");
        callbackFirst=field(cb,"return");callbackSecond=field(cb,"class");
        viewModelFilters=field(model,"false");filtersValue=field(filter,"record");
        exportButton=field(screenBinding,"fun");
        menuClick=method(menu,"onMenuItemClick",MenuItem.class);
        freezeList=method(lists,"default",List.class);
        callback=method(cb,"invoke",Object.class,Object.class,Object.class);
        route=method(routeType,"public",routeType,routeBase);
        router=method(dictionary,"synchronized");viewModel=method(dictionary,"const");
        arguments=method(fragment,"getArguments");setArguments=method(fragment,"setArguments",Bundle.class);
        activity=method(fragment,"getActivity");
        onView=method(exportScreen,"onViewCreated",View.class,Bundle.class);
        exportModel=method(exportScreen,"default");selectedCards=method(exportState,"public");
        binding=method(exportScreen,"sealed");word=method(card,"permits");
        translations=method(card,"continue");definition=method(translation,"record");
        shareUri=method(routeBase,"vararg",Context.class,File.class);
        pairCtor=pair.getDeclaredConstructor(Object.class,Object.class);
        eventCtor=nativeEvent.getDeclaredConstructor(String.class,filterDto);
        pairCtor.setAccessible(true);eventCtor.setAccessible(true);
        // Verified enum clinit: inline=Txt, return=Excel. Select by name as well as type.
        txt=Enum.valueOf((Class)format,"Txt");excel=Enum.valueOf((Class)format,"Excel");
        unit=field(type(l,"tyc"),"transient").get(null);
        if(menuFragment.getType()!=dictionary || !List.class.isAssignableFrom(list) ||
            freezeList.getReturnType()!=list || !Modifier.isStatic(freezeList.getModifiers()) ||
            !routeBase.isAssignableFrom(nativeEvent) ||
            route.getReturnType()!=void.class || !Modifier.isStatic(route.getModifiers()) ||
            router.getReturnType()!=routeType || viewModel.getReturnType()!=model ||
            viewModelFilters.getType()!=filter || filtersValue.getType()!=filterDto ||
            !fragment.isAssignableFrom(exportScreen) || exportModel.getReturnType()!=exportState ||
            selectedCards.getReturnType()!=ArrayList.class || binding.getReturnType()!=screenBinding ||
            exportButton.getType()!=Button.class || word.getReturnType()!=String.class ||
            translations.getReturnType()!=List.class || definition.getReturnType()!=String.class ||
            shareUri.getReturnType()!=Uri.class || !Modifier.isStatic(shareUri.getModifiers()) ||
            !"Txt".equals(((Enum<?>)txt).name()) || !"Excel".equals(((Enum<?>)excel).name()) || unit==null)
            throw new IllegalStateException("Export signatures changed");
    }
    static void install(ClassLoader loader,String apk){
        List<XC_MethodHook.Unhook> hooks=new ArrayList<>();
        try{
            if(!SavedDefinitions.checkDex(apk,"classes.dex","35c34cb6a0e95c0a1bb90807599c9bc7df89f67b4c1e8c902ab26af2949e80ed") ||
               !SavedDefinitions.checkDex(apk,"classes4.dex","02e8ed32f6378e912997661a8753a8475419193de4efa4d70084a59a74813ce5")){
                log("Noesis export disabled: DEX mismatch");return;
            }
            NoesisExport n=new NoesisExport(loader);
            hooks.add(XposedBridge.hookMethod(n.callback,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    try{n.selectDestination(p);}catch(Throwable t){log("Noesis menu callback failed: "+t.getClass().getSimpleName());}
                }
            }));
            hooks.add(XposedBridge.hookMethod(n.setArguments,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    if(!n.exportScreen.isInstance(p.thisObject) || !(p.args[0] instanceof Bundle))return;
                    Bundle args=(Bundle)p.args[0];
                    if(!MARKER.equals(args.getString("type_arg_key")))return;
                    Bundle copy=new Bundle(args);
                    copy.putString("type_arg_key","Txt");
                    copy.putBoolean(EXTRA,true);
                    p.args[0]=copy;
                }
            }));
            hooks.add(XposedBridge.hookMethod(n.onView,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(p.hasThrowable())return;
                    try{n.bindExport(p.thisObject);}catch(Throwable t){
                        log("Noesis export screen failed: "+t.getClass().getSimpleName());
                        // Never let a marked screen silently export elsewhere.
                        try{
                            Bundle args=(Bundle)n.arguments.invoke(p.thisObject);
                            if(args!=null && args.getBoolean(EXTRA)){
                                Button button=(Button)n.exportButton.get(n.binding.invoke(p.thisObject));
                                button.setEnabled(false);button.setText("Noesis export unavailable");
                            }
                        }catch(Throwable ignored){}
                    }
                }
            }));
            hooks.add(XposedBridge.hookMethod(n.menuClick,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    p.setObjectExtra(SCOPE,n.dictionaryMenu.get());
                    try{n.dictionaryMenu.set(n.menuFragment.get(p.thisObject));}
                    catch(Throwable t){n.dictionaryMenu.remove();}
                }
                @Override protected void afterHookedMethod(MethodHookParam p){
                    Object previous=p.getObjectExtra(SCOPE);
                    if(previous==null)n.dictionaryMenu.remove();else n.dictionaryMenu.set(previous);
                }
            }));
            hooks.add(XposedBridge.hookMethod(n.freezeList,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    try{n.addDestination(p);}catch(Throwable t){log("Noesis menu insertion skipped: "+t.getClass().getSimpleName());}
                }
            }));
            log("Alpha 23 direct Noesis Dev export hooks installed");
        }catch(Throwable t){
            for(int i=hooks.size()-1;i>=0;i--)try{hooks.get(i).unhook();}catch(Throwable ignored){}
            log("Noesis export unavailable: "+t);
        }
    }
    @SuppressWarnings("unchecked")
    private void addDestination(XC_MethodHook.MethodHookParam p)throws Exception{
        if(!dictionary.isInstance(dictionaryMenu.get()) || !nativeList.isInstance(p.args[0]))return;
        List<Object> options=(List<Object>)p.args[0];
        boolean hasTxt=false,hasExcel=false;
        for(Object option:options){
            if(!pair.isInstance(option) || !(first.get(option) instanceof String))return;
            if(LABEL.equals(first.get(option)))return;
            Object format=second.get(option);
            hasTxt|=format==txt;hasExcel|=format==excel;
        }
        // Only the native export options builder has both formats.
        if(hasTxt && hasExcel){
            // t58.default casts its argument to yv6 and freezes the builder in place.
            // w73 has already populated this same mutable native builder using yv6.add.
            // Do not substitute any other List implementation, even if it is mutable.
            Object option=pairCtor.newInstance(LABEL,txt);
            if(NoesisMenuPolicy.appendNative(p.args[0],nativeList,option))
                log("Noesis Dev destination added to native list");
        }
    }
    private void selectDestination(XC_MethodHook.MethodHookParam p)throws Exception{
        if(!(p.args[1] instanceof Integer))return;
        Object owner=callbackFirst.get(p.thisObject),items=callbackSecond.get(p.thisObject);
        if(!dictionary.isInstance(owner) || !(items instanceof List)){
            Object tmp=owner;owner=items;items=tmp;
        }
        if(!dictionary.isInstance(owner) || !(items instanceof List))return;
        List<?> choices=(List<?>)items;int index=(Integer)p.args[1];
        if(index<0 || index>=choices.size())return;
        Object item=choices.get(index);
        if(!pair.isInstance(item) || !LABEL.equals(first.get(item)) || second.get(item)!=txt)return;
        // Consume only our extra row. Even a routing error must not trigger TXT/Anki.
        p.setResult(unit);
        Activity a=(Activity)activity.invoke(owner);
        if(a==null || a.isFinishing() || a.isDestroyed())return;
        try{
            Object filters=filtersValue.get(viewModelFilters.get(viewModel.invoke(owner)));
            Object event=eventCtor.newInstance(MARKER,filters);
            route.invoke(null,router.invoke(owner),event);
        }catch(Throwable t){toast(a,"Unable to open Noesis Dev export");log("Noesis route failed: "+t.getClass().getSimpleName());}
    }
    private void bindExport(Object screen)throws Exception{
        Bundle args=(Bundle)arguments.invoke(screen);
        if(args==null || !args.getBoolean(EXTRA))return;
        Button button=(Button)exportButton.get(binding.invoke(screen));
        button.setText(LABEL);
        button.setOnClickListener(v->export(screen,button));
    }
    private void export(Object screen,Button button){
        Activity owner=null;
        try{
            owner=(Activity)activity.invoke(screen);
            if(owner==null || owner.isFinishing() || owner.isDestroyed())return;
            List<?> selected=(List<?>)selectedCards.invoke(exportModel.invoke(screen));
            if(selected==null || selected.isEmpty()){toast(owner,"Select words to export");return;}
            List<NoesisCsvPolicy.Row> rows=new ArrayList<>();
            int skipped=0;
            for(Object dto:selected){
                if(!card.isInstance(dto))throw new IllegalStateException("Unexpected export entry");
                List<String> meanings=new ArrayList<>();
                Object all=translations.invoke(dto);
                if(all instanceof List)for(Object meaning:(List<?>)all){
                    if(!translation.isInstance(meaning))throw new IllegalStateException("Unexpected translation");
                    meanings.add((String)definition.invoke(meaning));
                }
                NoesisCsvPolicy.Row row=NoesisCsvPolicy.row((String)word.invoke(dto),meanings);
                if(row!=null)rows.add(row);else skipped++;
            }
            if(rows.isEmpty()){toast(owner,"Selected words have no saved definitions");return;}
            final int skippedCount=skipped;
            final Activity a=owner;
            button.setEnabled(false);
            worker.execute(()->{
                File file=null;
                try{
                    File cache=a.getCacheDir();
                    // Only clean previous exports created by this module, not native files.
                    File[] prior=cache.listFiles();
                    long cutoff=System.currentTimeMillis()-24L*60*60*1000;
                    if(prior!=null)for(File f:prior)if(f.isFile() && f.getName().startsWith(PREFIX) &&
                        f.getName().endsWith(".json") && f.lastModified()<cutoff)f.delete();
                    file=File.createTempFile(PREFIX,".json",cache);
                    try(Writer out=new OutputStreamWriter(new FileOutputStream(file),StandardCharsets.UTF_8)){
                        org.json.JSONArray data=new org.json.JSONArray();
                        for(NoesisCsvPolicy.Row row:rows){
                            org.json.JSONObject entry=new org.json.JSONObject();
                            entry.put("front",row.front);entry.put("back",row.back);data.put(entry);
                        }
                        out.write(data.toString());
                    }
                    Uri uri=(Uri)shareUri.invoke(null,a,file);
                    if(uri==null || !"content".equals(uri.getScheme()))throw new IllegalStateException("No share URI");
                    final File exported=file;
                    main.post(()->{
                        button.setEnabled(true);
                        if(a.isFinishing() || a.isDestroyed() || !button.isAttachedToWindow()){exported.delete();return;}
                        Intent intent=new Intent("io.github.smartbookphrase.EXPORT_NOESIS_DEV");
                        intent.setClassName("io.github.smartbookphrase","io.github.smartbookphrase.NoesisDirectExportActivity");
                        intent.setDataAndType(uri,"application/json");
                        intent.setClipData(ClipData.newRawUri("Smart Book vocabulary",uri));
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        try{
                            a.startActivityForResult(intent,0x4e44);
                            if(skippedCount>0)toast(a,skippedCount+" entries without definitions skipped");
                            log("Noesis direct exporter handoff: rows="+rows.size()+"; skipped="+skippedCount);
                        }catch(ActivityNotFoundException missing){
                            exported.delete();toast(a,"Update the Smart Book Phrase Learning module");
                        }catch(Throwable failure){
                            exported.delete();toast(a,"Unable to open Noesis Dev");log("Noesis import handoff failed: "+failure.getClass().getSimpleName());
                        }
                    });
                }catch(Throwable t){
                    if(file!=null)file.delete();
                    main.post(()->{button.setEnabled(true);if(!a.isDestroyed())toast(a,"Unable to prepare Noesis export");});
                    log("Noesis payload preparation failed: "+t.getClass().getSimpleName());
                }
            });
        }catch(Throwable t){
            button.setEnabled(true);
            if(owner!=null)toast(owner,"Unable to read selected dictionary entries");
            log("Noesis export selection failed: "+t.getClass().getSimpleName());
        }
    }
    private static Class<?> type(ClassLoader l,String n)throws Exception{return Class.forName(n,false,l);}
    private static Field field(Class<?> owner,String n)throws Exception{Field f=owner.getDeclaredField(n);f.setAccessible(true);return f;}
    private static Method method(Class<?> owner,String n,Class<?>...args)throws Exception{Method m=owner.getDeclaredMethod(n,args);m.setAccessible(true);return m;}
    private static void toast(Context c,String s){Toast.makeText(c,s,Toast.LENGTH_LONG).show();}
    private static void log(String s){XposedBridge.log("[SmartBookPhrase] "+s);}
}
