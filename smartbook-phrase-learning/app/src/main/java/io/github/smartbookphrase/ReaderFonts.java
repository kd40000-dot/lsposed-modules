package io.github.smartbookphrase;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.Executors;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Reader-only font roles, isolated from the native text, spans and learning state. */
final class ReaderFonts {
    private static final String PREF="smartbook_phrase_fonts_v1";
    private static final int REQUEST_BASE=0x5a24;
    private static final long MAX_BYTES=64L*1024*1024;
    private static final String[] ROLES={"Book text","Dictionary headword","Translations and definitions","Reader interface"};
    private static final int BOOK=0, HEAD=1, BODY=2, UI=3;
    private final Class<?> reader,header,recycler;
    private final Field readerText,headerRoot,selected,learned,itemView;
    private final Map<Object,Boolean> panelAdapters=Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<TextView,Applied> visible=new WeakHashMap<>();
    private final Map<String,Typeface> fontCache=new HashMap<>();
    private final java.util.concurrent.Executor worker=Executors.newSingleThreadExecutor();
    private WeakReference<Activity> active=new WeakReference<>(null);
    private Typeface bookNative;
    private boolean applying;
    private static ReaderFonts installed;
    private final Map<Activity,Integer> pendingPickers=new WeakHashMap<>();
    private final java.util.Set<Method> resultHooks=new java.util.HashSet<>();
    private Runnable nativePicker;
    private static class Applied {
        final int role; final Typeface original, applied;
        Applied(int role,Typeface original,Typeface applied){this.role=role;this.original=original;this.applied=applied;}
    }
    private ReaderFonts(ClassLoader l)throws Exception{
        reader=type(l,"com.kursx.smartbook.reader.ReaderActivity");
        header=type(l,"n75");
        recycler=type(l,"androidx.recyclerview.widget.RecyclerView");
        readerText=field(type(l,"cn8"),"class");
        headerRoot=field(header,"itemView");
        learned=field(header,"infix");
        selected=field(type(l,"o75"),"transient");
        itemView=field(type(l,"androidx.recyclerview.widget.COM3"),"itemView");
        if(!TextView.class.isAssignableFrom(readerText.getType()) || !View.class.isAssignableFrom(headerRoot.getType())
           || !TextView.class.isAssignableFrom(learned.getType()) || selected.getType()!=String.class
           || !View.class.isAssignableFrom(itemView.getType())) throw new IllegalStateException("Font binding signatures changed");
    }
    static void install(ClassLoader l){
        ArrayList<XC_MethodHook.Unhook> hooks=new ArrayList<>();
        try{
            ReaderFonts f=new ReaderFonts(l);
            Class<?> fragment=type(l,"dlc"), holder=type(l,"androidx.recyclerview.widget.COM3");
            Class<?>[] adapters={type(l,"v3c"),type(l,"xm"),type(l,"pl")};
            Method render=method(type(l,"cn8"),"null",String.class,boolean.class,int.class,Object.class);
            Method bindHeader=method(f.header,"transient",type(l,"o75"));
            Method opened=method(fragment,"onViewCreated",View.class,Bundle.class);
            if(render.getReturnType()!=void.class || bindHeader.getReturnType()!=void.class)
                throw new IllegalStateException("Font method signatures changed");
            hooks.add(XposedBridge.hookMethod(Activity.class.getDeclaredMethod("onResume"),new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(f.reader.isInstance(p.thisObject)){
                        Activity a=(Activity)p.thisObject; f.active=new WeakReference<>(a);
                        f.refresh(a);
                    }else f.active=new WeakReference<>(null);
                }
            }));
            hooks.add(XposedBridge.hookMethod(render,new XC_MethodHook(XC_MethodHook.PRIORITY_LOWEST){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    try{ if(!p.hasThrowable()) f.apply((TextView)f.readerText.get(p.thisObject),BOOK); }
                    catch(Throwable t){log("Book font skipped",t);}
                }
            }));
            hooks.add(XposedBridge.hookMethod(bindHeader,new XC_MethodHook(XC_MethodHook.PRIORITY_HIGHEST){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    try{
                        if(p.hasThrowable() || f.active.get()==null || p.args[0]==null)return;
                        f.applyHeader((View)f.headerRoot.get(p.thisObject),(String)f.selected.get(p.args[0]),(TextView)f.learned.get(p.thisObject));
                    }catch(Throwable t){log("Headword font skipped",t);}
                }
            }));
            for(Method m:fragment.getDeclaredMethods()){
                for(Class<?> adapter:adapters)if(m.getReturnType()==adapter){
                    hooks.add(XposedBridge.hookMethod(m,new XC_MethodHook(){
                        @Override protected void afterHookedMethod(MethodHookParam p){
                            if(!p.hasThrowable() && p.getResult()!=null && f.active.get()!=null)f.panelAdapters.put(p.getResult(),true);
                        }
                    }));
                    break;
                }
            }
            for(Class<?> adapter:adapters){
                hooks.add(XposedBridge.hookMethod(method(adapter,"onBindViewHolder",holder,int.class),
                    new XC_MethodHook(XC_MethodHook.PRIORITY_HIGHEST){
                        @Override protected void afterHookedMethod(MethodHookParam p){
                            try{
                                if(p.hasThrowable() || f.active.get()==null || !f.panelAdapters.containsKey(p.thisObject)
                                   || f.header.isInstance(p.args[0]))return;
                                // Apply to text-bearing rows, never change text or spans.
                                f.applyBody((View)f.itemView.get(p.args[0]));
                            }catch(Throwable t){log("Definition font skipped",t);}
                        }
                    }));
            }
            hooks.add(XposedBridge.hookMethod(opened,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    Activity a=f.active.get();if(a!=null && !p.hasThrowable())f.applyChrome((View)p.args[0],a);
                }
            }));
            installed=f;
            SettingsPlacement.install(l);
            XposedBridge.log("[SmartBookPhrase] Alpha 25 separate reader font hooks installed");
        }catch(Throwable t){
            for(int i=hooks.size()-1;i>=0;i--)try{hooks.get(i).unhook();}catch(Throwable ignored){}
            log("Separate fonts unavailable",t);
        }
    }
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    private static String key(int role){return "role_"+role;}
    private String choice(Context c,int role){
        return prefs(c).getString(key(role),role==BODY?"serif":role==HEAD?"book":"native");
    }
    private static String label(String s){
        switch(s){case "native":return "Smart Book default";case "book":return "Same as book text";
            case "sans-serif":return "System sans-serif";case "serif":return "System serif";
            case "monospace":return "System monospace";case "custom":return "Imported font";default:return s;}
    }
    private Typeface face(Context c,int role,Typeface original){
        String mode=choice(c,role);
        if("native".equals(mode))return original;
        if("book".equals(mode) && role==HEAD)return face(c,BOOK,bookNative!=null?bookNative:original);
        Typeface base;
        if("custom".equals(mode)){
            String name=prefs(c).getString(key(role)+"_file","");
            if(!name.matches("font_[0-9a-f-]+\\.ttf"))return original;
            File file=new File(c.getFilesDir(),name);
            if(!file.isFile())return original;
            base=fontCache.get(name);
            if(base==null){try{base=Typeface.createFromFile(file);fontCache.put(name,base);}catch(RuntimeException e){return original;}}
        }else base=Typeface.create(mode,Typeface.NORMAL);
        return Typeface.create(base,original==null?Typeface.NORMAL:original.getStyle());
    }
    private void apply(TextView view,int role){
        if(view==null || view instanceof EditText || applying || Looper.myLooper()!=Looper.getMainLooper())return;
        Activity owner=active.get();
        if(owner==null || owner.isDestroyed())return;
        Typeface current=view.getTypeface();
        Applied old=visible.get(view);
        Typeface original=old!=null && current==old.applied?old.original:current;
        if(role==BOOK)bookNative=original;
        Typeface target=face(owner,role,original);
        // Keep the original text, native clickable spans, colors and movement method.
        applying=true;
        try{if(current!=target && (current==null || !current.equals(target)))view.setTypeface(target);}
        finally{applying=false;}
        visible.put(view,new Applied(role,original,view.getTypeface()));
    }
    private void applyHeader(View root,String text,TextView learnedView){
        if(root==null || text==null)return;
        if(root instanceof TextView){
            TextView v=(TextView)root;
            if(v==learnedView)apply(v,UI);
            else if(normal(v.getText().toString()).equals(normal(text)))apply(v,HEAD);
            else apply(v,UI);
        }else if(root instanceof ViewGroup){
            ViewGroup g=(ViewGroup)root;
            for(int i=0;i<g.getChildCount();i++)applyHeader(g.getChildAt(i),text,learnedView);
        }
    }
    private static String normal(String s){return s.trim().replace('-',' ').replaceAll("\\s+"," ");}
    private void applyBody(View root){
        if(root instanceof TextView){
            TextView v=(TextView)root;
            // Action buttons retain their interface role; body text uses the chosen definition face.
            apply(v,v instanceof android.widget.Button?UI:BODY);
        }else if(root instanceof ViewGroup){
            ViewGroup g=(ViewGroup)root;
            for(int i=0;i<g.getChildCount();i++)applyBody(g.getChildAt(i));
        }
    }
    private void applyChrome(View root,Activity owner){
        if(root==null || recycler.isInstance(root))return;
        if(root instanceof TextView){
            TextView v=(TextView)root;
            Applied old=visible.get(v);
            if(old==null || old.role==UI)apply(v,UI);
        }else if(root instanceof ViewGroup){
            ViewGroup g=(ViewGroup)root;
            for(int i=0;i<g.getChildCount();i++)applyChrome(g.getChildAt(i),owner);
        }
    }
    private void refresh(Activity a){
        if(active.get()!=a)return;
        for(Map.Entry<TextView,Applied> e:new ArrayList<>(visible.entrySet()))
            if(e.getKey()!=null && e.getKey().isAttachedToWindow())apply(e.getKey(),e.getValue().role);
        applyChrome(a.getWindow().getDecorView(),a);
    }
    static boolean available(){return installed!=null;}
    static void openSettings(Activity a,Runnable nativeFontPicker){
        ReaderFonts f=installed;
        if(f==null){nativeFontPicker.run();return;}
        f.nativePicker=nativeFontPicker;
        f.showSettings(a);
    }
    private void showSettings(Activity a){
        String[] rows=new String[ROLES.length];
        for(int i=0;i<rows.length;i++)rows[i]=ROLES[i]+": "+label(choice(a,i));
        new AlertDialog.Builder(a).setTitle("Separate fonts").setItems(rows,(d,i)->showRole(a,i))
            .setNeutralButton("Original font picker",(d,i)->{Runnable action=nativePicker;nativePicker=null;if(action!=null)action.run();})
            .setNegativeButton("Close",null).show();
    }
    private void showRole(Activity a,int role){
        String[] modes=role==HEAD?new String[]{"book","native","sans-serif","serif","monospace","custom"}:
            new String[]{"native","sans-serif","serif","monospace","custom"};
        String[] labels=new String[modes.length];int chosen=-1;
        for(int i=0;i<modes.length;i++){labels[i]=label(modes[i]);if(modes[i].equals(choice(a,role)))chosen=i;}
        labels[labels.length-1]="Import font file…";
        new AlertDialog.Builder(a).setTitle(ROLES[role]).setSingleChoiceItems(labels,chosen,(d,i)->{
            d.dismiss();
            if("custom".equals(modes[i])){
                try{
                    Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
                    ensureResultHook(a);
                    pendingPickers.put(a,role);
                    try{a.startActivityForResult(intent,REQUEST_BASE+role);}
                    catch(Throwable t){pendingPickers.remove(a);throw t;}
                }catch(Throwable t){Toast.makeText(a,"Font picker unavailable",Toast.LENGTH_SHORT).show();}
            }else{
                prefs(a).edit().putString(key(role),modes[i]).apply();refresh(a);showSettings(a);
            }
        }).setNegativeButton("Back",(d,i)->showSettings(a)).show();
    }
    private void ensureResultHook(Activity a)throws Exception{
        Method result=method(a.getClass(),"onActivityResult",int.class,int.class,Intent.class);
        if(resultHooks.contains(result))return;
        XposedBridge.hookMethod(result,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                Activity owner=(Activity)p.thisObject;
                Integer role=pendingPickers.get(owner);
                if(role==null || (Integer)p.args[0]!=REQUEST_BASE+role)return;
                pendingPickers.remove(owner);
                p.setResult(null);
                if((Integer)p.args[1]==Activity.RESULT_OK && p.args[2] instanceof Intent)
                    importFont(owner,role,(Intent)p.args[2]);
            }
        });
        resultHooks.add(result);
    }
    private void importFont(Activity a,int role,Intent result){
        if(result.getData()==null)return;
        android.net.Uri uri=result.getData();Context c=a.getApplicationContext();
        WeakReference<Activity> owner=new WeakReference<>(a);
        worker.execute(()->{
            File temp=null, destination=null;
            try{
                temp=File.createTempFile("font_import_",".tmp",c.getFilesDir());
                try(InputStream in=c.getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(temp)){
                    if(in==null)throw new IllegalArgumentException("No font stream");
                    byte[] buf=new byte[32768];long total=0;int n;
                    while((n=in.read(buf))!=-1){total+=n;if(total>MAX_BYTES)throw new IllegalArgumentException("Font too large");out.write(buf,0,n);}
                    if(total==0)throw new IllegalArgumentException("Empty font");
                }
                Typeface.createFromFile(temp); // validate before changing stored preferences
                String name="font_"+java.util.UUID.randomUUID()+".ttf";
                destination=new File(c.getFilesDir(),name);
                Files.move(temp.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE);
                String old=prefs(c).getString(key(role)+"_file","");
                if(!prefs(c).edit().putString(key(role)+"_file",name).putString(key(role),"custom").commit())
                    throw new IllegalStateException("Could not save font");
                if(old.matches("font_[0-9a-f-]+\\.ttf"))new File(c.getFilesDir(),old).delete();
                Activity current=owner.get();
                if(current!=null)current.runOnUiThread(()->{
                    fontCache.remove(old);if(!current.isDestroyed()){refresh(current);Toast.makeText(current,"Font imported",Toast.LENGTH_SHORT).show();}
                });
            }catch(Throwable t){
                if(destination!=null)destination.delete();
                Activity current=owner.get();
                if(current!=null)current.runOnUiThread(()->Toast.makeText(current,"Unable to import font",Toast.LENGTH_LONG).show());
                log("Font import failed",t);
            }finally{if(temp!=null)temp.delete();}
        });
    }
    private static Class<?> type(ClassLoader l,String n)throws ClassNotFoundException{return Class.forName(n,false,l);}
    private static Field field(Class<?> c,String n)throws NoSuchFieldException{
        for(Class<?> k=c;k!=null;k=k.getSuperclass())try{Field f=k.getDeclaredField(n);f.setAccessible(true);return f;}catch(NoSuchFieldException ignored){}
        throw new NoSuchFieldException(n);
    }
    private static Method method(Class<?> c,String n,Class<?>... types)throws NoSuchMethodException{
        for(Class<?> k=c;k!=null;k=k.getSuperclass())try{Method m=k.getDeclaredMethod(n,types);m.setAccessible(true);return m;}catch(NoSuchMethodException ignored){}
        throw new NoSuchMethodException(n);
    }
    private static void log(String message,Throwable t){XposedBridge.log("[SmartBookPhrase] "+message+": "+t.getClass().getSimpleName());}
}
