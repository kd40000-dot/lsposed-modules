package io.github.smartbookphrase;

import android.app.Activity;
import android.os.Looper;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Treat explicit hyphenated compounds as words at the native reader segmentation boundary. */
final class NativeCompoundWords {
    private final ThreadLocal<Integer> renderDepth=new ThreadLocal<>();
    private volatile WeakReference<Activity> foreground=new WeakReference<>(null);
    private final AtomicInteger diagnostics=new AtomicInteger();
    private final Class<?> reader,segment;
    private final Field text,isWord;
    private final Constructor<?> constructor;
    private final Method tokenize,predicate,render;
    private static final String DEPTH="smartbookphrase.compoundDepth";

    private NativeCompoundWords(ClassLoader loader)throws Exception{
        reader=Class.forName("com.kursx.smartbook.reader.ReaderActivity",false,loader);
        segment=Class.forName("h3c",false,loader);
        text=field(segment,"transient");isWord=field(segment,"record");
        constructor=segment.getDeclaredConstructor(String.class,String.class,String.class,boolean.class);
        constructor.setAccessible(true);
        tokenize=Class.forName("i3c",false,loader).getDeclaredMethod("fun",String.class,String.class);
        predicate=Class.forName("jmb",false,loader).getDeclaredMethod("transient",String.class);
        render=Class.forName("zy1",false,loader).getDeclaredMethod("invokeSuspend",Object.class);
        if(text.getType()!=String.class || isWord.getType()!=boolean.class ||
            tokenize.getReturnType()!=List.class || predicate.getReturnType()!=boolean.class ||
            !java.lang.reflect.Modifier.isStatic(tokenize.getModifiers()) ||
            !java.lang.reflect.Modifier.isStatic(predicate.getModifiers()))
            throw new IllegalStateException("Native word signatures changed");
    }
    static void install(ClassLoader loader){
        List<XC_MethodHook.Unhook> hooks=new ArrayList<>();
        try{
            NativeCompoundWords n=new NativeCompoundWords(loader);
            hooks.add(XposedBridge.hookMethod(Activity.class.getDeclaredMethod("onResume"),new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    Activity a=(Activity)p.thisObject;
                    n.foreground=new WeakReference<>(n.reader.isInstance(a)?a:null);
                }
            }));
            hooks.add(XposedBridge.hookMethod(Activity.class.getDeclaredMethod("onPause"),new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    if(n.foreground.get()==p.thisObject)n.foreground=new WeakReference<>(null);
                }
            }));
            hooks.add(XposedBridge.hookMethod(n.render,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    Integer previous=n.renderDepth.get();
                    p.setObjectExtra(DEPTH,previous);
                    n.renderDepth.set(previous==null?1:previous+1);
                }
                @Override protected void afterHookedMethod(MethodHookParam p){
                    Integer previous=(Integer)p.getObjectExtra(DEPTH);
                    if(previous==null)n.renderDepth.remove();else n.renderDepth.set(previous);
                }
            }));
            hooks.add(XposedBridge.hookMethod(n.predicate,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(p.hasThrowable() || !Boolean.FALSE.equals(p.getResult()))return;
                    Activity a=n.foreground.get();
                    boolean readerUi=Looper.myLooper()==Looper.getMainLooper() && a!=null &&
                        !a.isFinishing() && !a.isDestroyed();
                    if((n.renderDepth.get()!=null || readerUi) && NativeCompoundPolicy.isWord((String)p.args[0])){
                        p.setResult(true);
                        n.log("Native compound word predicate accepted");
                    }
                }
            }));
            hooks.add(XposedBridge.hookMethod(n.tokenize,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(p.hasThrowable() || n.renderDepth.get()==null)return;
                    try{n.normalize(p);}catch(Throwable t){n.log("Native compound segmentation fallback: "+t.getClass().getSimpleName());}
                }
            }));
            XposedBridge.log("[SmartBookPhrase] Alpha 17 native compound segmentation hooks installed");
        }catch(Throwable t){
            for(int i=hooks.size()-1;i>=0;i--)try{hooks.get(i).unhook();}catch(Throwable ignored){}
            XposedBridge.log("[SmartBookPhrase] Native compound segmentation unavailable: "+t.getClass().getSimpleName());
        }
    }

    private void normalize(XC_MethodHook.MethodHookParam p)throws Exception{
        String input=(String)p.args[1];
        if(input==null || (input.indexOf('-')<0 && input.indexOf('\u2010')<0 && input.indexOf('\u2011')<0) ||
            !(p.getResult() instanceof List))return;
        List<?> nativeSegments=(List<?>)p.getResult();
        List<String> texts=new ArrayList<>();
        List<Boolean> flags=new ArrayList<>();
        int nativeCompounds=0;
        for(Object item:nativeSegments){
            if(!segment.isInstance(item))return;
            String value=(String)text.get(item);
            boolean word=isWord.getBoolean(item);
            texts.add(value);flags.add(word);
            if(word && NativeCompoundPolicy.isWord(value))nativeCompounds++;
        }
        List<NativeCompoundPolicy.Merge> changes=NativeCompoundPolicy.plan(input,texts,flags);
        if(changes.isEmpty()){
            log("Native compound segments already valid="+nativeCompounds);
            return;
        }
        List<Object> out=new ArrayList<>(nativeSegments.size());
        int cursor=0;
        for(NativeCompoundPolicy.Merge merge:changes){
            while(cursor<merge.first)out.add(nativeSegments.get(cursor++));
            // Native fallback uses h3c(text,null,null,isWord). Do not carry a component's
            // lemma or reading into the combined word. Unchanged native segments keep theirs.
            out.add(constructor.newInstance(merge.text,null,null,true));
            cursor=merge.end;
        }
        while(cursor<nativeSegments.size())out.add(nativeSegments.get(cursor++));
        p.setResult(out);
        log("Native compound segments normalized="+changes.size()+"; existing="+nativeCompounds);
    }
    private static Field field(Class<?> owner,String name)throws Exception{
        Field f=owner.getDeclaredField(name);f.setAccessible(true);return f;
    }
    private void log(String s){if(diagnostics.getAndIncrement()<120)XposedBridge.log("[SmartBookPhrase] "+s);}
}
