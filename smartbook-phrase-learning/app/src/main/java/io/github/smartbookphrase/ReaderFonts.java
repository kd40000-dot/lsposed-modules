package io.github.smartbookphrase;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Looper;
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
    private WeakReference<TextView> settingsStyle=new WeakReference<>(null);
    private android.app.Dialog fontSheet;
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
            XposedBridge.log("[SmartBookPhrase] Alpha 28 separate reader font hooks installed");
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
    static void openSettings(Activity a,TextView style,Runnable nativeFontPicker){
        ReaderFonts f=installed;
        if(f==null){nativeFontPicker.run();return;}
        f.nativePicker=nativeFontPicker;
        f.settingsStyle=new WeakReference<>(style);
        f.showSettings(a);
    }
    private static final String[] SAMPLES={"Tôi là người Việt Nam.","tìm-thấy","Find, discover, perceive.","Settings · Translation · Summary"};
    private String selectedLabel(Context c,int role){
        String mode=choice(c,role);
        if("custom".equals(mode))return prefs(c).getString(key(role)+"_name","Imported font");
        return label(mode);
    }
    private void dismissSheet(){
        if(fontSheet!=null){fontSheet.dismiss();fontSheet=null;}
    }
    private int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    private Context sheetContext(Activity a){
        TextView style=settingsStyle.get();
        return style!=null?style.getContext():a;
    }
    private TextView styledText(Context c,String text,boolean secondary){
        TextView v=new TextView(c);
        TextView style=settingsStyle.get();
        if(style!=null){
            v.setTypeface(style.getTypeface());v.setTextColor(style.getTextColors());
            v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,style.getTextSize());
            v.setLetterSpacing(style.getLetterSpacing());
            if(secondary){
                v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,style.getTextSize()*.84f);
                v.setTextColor((style.getCurrentTextColor()&0xffffff)|0xb3000000);
            }
        }else v.setTextSize(secondary?14:16);
        v.setText(text);return v;
    }
    private int backgroundColor(Context c){
        TextView style=settingsStyle.get();
        for(View v=style;v!=null;v=v.getParent() instanceof View?(View)v.getParent():null){
            if(v.getBackground() instanceof android.graphics.drawable.ColorDrawable){
                int color=((android.graphics.drawable.ColorDrawable)v.getBackground()).getColor();
                if(android.graphics.Color.alpha(color)==255)return color;
            }
        }
        android.util.TypedValue value=new android.util.TypedValue();
        if(c.getTheme().resolveAttribute(android.R.attr.colorBackground,value,true)){
            if(value.resourceId!=0)try{return c.getColor(value.resourceId);}catch(Exception ignored){}
            if(value.type>=android.util.TypedValue.TYPE_FIRST_COLOR_INT && value.type<=android.util.TypedValue.TYPE_LAST_COLOR_INT)return value.data;
        }
        return (c.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES?0xff202124:0xfffafafa;
    }
    private void ripple(View view){
        android.util.TypedValue value=new android.util.TypedValue();
        if(view.getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground,value,true) && value.resourceId!=0)
            view.setBackgroundResource(value.resourceId);
    }
    private android.widget.LinearLayout sheet(Activity a,String title,Runnable back){
        dismissSheet();
        Context c=sheetContext(a);
        android.app.Dialog dialog=new android.app.Dialog(c);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        android.widget.LinearLayout frame=new android.widget.LinearLayout(c);
        frame.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable surface=new android.graphics.drawable.GradientDrawable();
        surface.setColor(backgroundColor(c));float radius=dp(c,20);
        surface.setCornerRadii(new float[]{radius,radius,radius,radius,0,0,0,0});
        frame.setBackground(surface);
        int pad=dp(c,16);
        frame.setPadding(0,dp(c,8),0,pad);
        View handle=new View(c);
        android.graphics.drawable.GradientDrawable grip=new android.graphics.drawable.GradientDrawable();
        grip.setColor(0x66888888);grip.setCornerRadius(dp(c,3));handle.setBackground(grip);
        android.widget.LinearLayout.LayoutParams hp=new android.widget.LinearLayout.LayoutParams(dp(c,32),dp(c,4));hp.gravity=android.view.Gravity.CENTER_HORIZONTAL;frame.addView(handle,hp);
        android.widget.LinearLayout top=new android.widget.LinearLayout(c);
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);top.setPadding(pad,dp(c,8),pad,dp(c,8));
        TextView left=styledText(c,back==null?"×":"‹",false);left.setTextSize(26);
        left.setContentDescription(back==null?"Close":"Back");left.setGravity(android.view.Gravity.CENTER);ripple(left);
        left.setOnClickListener(v->{dismissSheet();if(back!=null)back.run();});
        top.addView(left,new android.widget.LinearLayout.LayoutParams(dp(c,40),dp(c,48)));
        TextView heading=styledText(c,title,false);heading.setTypeface(heading.getTypeface(),Typeface.BOLD);
        top.addView(heading,new android.widget.LinearLayout.LayoutParams(0,-2,1));frame.addView(top);
        android.widget.ScrollView scroll=new android.widget.ScrollView(c);scroll.setFillViewport(false);
        android.widget.LinearLayout body=new android.widget.LinearLayout(c);body.setOrientation(android.widget.LinearLayout.VERTICAL);
        scroll.addView(body,new android.widget.ScrollView.LayoutParams(-1,-2));
        frame.addView(scroll,new android.widget.LinearLayout.LayoutParams(-1,-2));
        dialog.setContentView(frame);
        android.view.Window w=dialog.getWindow();
        if(w!=null){w.setBackgroundDrawableResource(android.R.color.transparent);w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);w.setDimAmount(.32f);w.setGravity(android.view.Gravity.BOTTOM);}
        fontSheet=dialog;
        dialog.setOnDismissListener(d->{if(fontSheet==dialog)fontSheet=null;});
        dialog.show();
        if(w!=null)w.setLayout(-1,-2);
        // Keep tall lists inside the current window rather than covering the status bar.
        frame.post(()->{int max=Math.round(a.getResources().getDisplayMetrics().heightPixels*.82f);
            if(frame.getHeight()>max){scroll.getLayoutParams().height=Math.max(dp(c,100),max-top.getHeight()-dp(c,36));scroll.requestLayout();}});
        return body;
    }
    private void row(android.widget.LinearLayout list,String title,String subtitle,String sample,Typeface sampleFace,String end,Runnable action){
        Context c=list.getContext();
        android.widget.LinearLayout line=new android.widget.LinearLayout(c);
        line.setGravity(android.view.Gravity.CENTER_VERTICAL);line.setPadding(dp(c,20),dp(c,12),dp(c,20),dp(c,12));
        line.setMinimumHeight(dp(c,56));ripple(line);
        android.widget.LinearLayout labels=new android.widget.LinearLayout(c);labels.setOrientation(android.widget.LinearLayout.VERTICAL);
        labels.addView(styledText(c,title,false),new android.widget.LinearLayout.LayoutParams(-1,-2));
        if(subtitle!=null)labels.addView(styledText(c,subtitle,true),new android.widget.LinearLayout.LayoutParams(-1,-2));
        if(sample!=null){TextView preview=styledText(c,sample,false);if(sampleFace!=null)preview.setTypeface(sampleFace);preview.setTextSize(20);
            android.widget.LinearLayout.LayoutParams lp=new android.widget.LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(c,5);labels.addView(preview,lp);}
        line.addView(labels,new android.widget.LinearLayout.LayoutParams(0,-2,1));
        TextView indicator=styledText(c,end,false);indicator.setGravity(android.view.Gravity.CENTER);line.addView(indicator,new android.widget.LinearLayout.LayoutParams(dp(c,32),-2));
        line.setFocusable(true);line.setClickable(true);line.setOnClickListener(v->action.run());list.addView(line,new android.widget.LinearLayout.LayoutParams(-1,-2));
    }
    private void showSettings(Activity a){
        if(a.isDestroyed()||a.isFinishing())return;
        android.widget.LinearLayout list=sheet(a,"Font",null);
        for(int role=0;role<ROLES.length;role++){
            final int index=role;
            Typeface nativeFace=role==BOOK||role==HEAD?bookNative:null;
            if(nativeFace==null)nativeFace=Typeface.DEFAULT;
            row(list,ROLES[role],selectedLabel(a,role),SAMPLES[role],face(a,role,nativeFace),"›",()->showRole(a,index));
        }
        row(list,"Smart Book font picker","Original reading font setting",null,null,"›",()->{
            Runnable action=nativePicker;dismissSheet();if(action!=null)action.run();
        });
    }
    private void showRole(Activity a,int role){
        android.widget.LinearLayout list=sheet(a,ROLES[role],()->showSettings(a));
        String[] modes=role==HEAD?new String[]{"book","native","sans-serif","serif","monospace"}:
            new String[]{"native","sans-serif","serif","monospace"};
        String current=choice(a,role);
        for(String mode:modes){
            Typeface preview;
            if("native".equals(mode))preview=role==BOOK||role==HEAD?bookNative:Typeface.DEFAULT;
            else if("book".equals(mode))preview=face(a,BOOK,bookNative!=null?bookNative:Typeface.DEFAULT);
            else preview=Typeface.create(mode,Typeface.NORMAL);
            row(list,label(mode),null,SAMPLES[role],preview,mode.equals(current)?"✓":"",()->selectMode(a,role,mode));
        }
        if(!prefs(a).getString(key(role)+"_file","").isEmpty())
            row(list,prefs(a).getString(key(role)+"_name","Imported font"),"Previously imported font",null,null,"custom".equals(current)?"✓":"",()->selectMode(a,role,"custom"));
        row(list,"Import font file…","TTF or OTF",null,null,"+",()->{
            dismissSheet();
            try{
                Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
                ensureResultHook(a);pendingPickers.put(a,role);
                try{a.startActivityForResult(intent,REQUEST_BASE+role);}catch(Throwable t){pendingPickers.remove(a);throw t;}
            }catch(Throwable t){Toast.makeText(a,"Font picker unavailable",Toast.LENGTH_SHORT).show();}
        });
    }
    private void selectMode(Activity a,int role,String mode){
        prefs(a).edit().putString(key(role),mode).apply();refresh(a);showSettings(a);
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
                String displayName="Imported font";
                try(android.database.Cursor cursor=c.getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
                    if(cursor!=null && cursor.moveToFirst() && !cursor.isNull(0)){String n=cursor.getString(0);if(n!=null && !n.trim().isEmpty())displayName=n.substring(0,Math.min(n.length(),160));}
                }catch(Exception ignored){}
                String name="font_"+java.util.UUID.randomUUID()+".ttf";
                destination=new File(c.getFilesDir(),name);
                Files.move(temp.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE);
                String old=prefs(c).getString(key(role)+"_file","");
                if(!prefs(c).edit().putString(key(role)+"_file",name).putString(key(role)+"_name",displayName).putString(key(role),"custom").commit())
                    throw new IllegalStateException("Could not save font");
                if(old.matches("font_[0-9a-f-]+\\.ttf"))new File(c.getFilesDir(),old).delete();
                Activity current=owner.get();
                if(current!=null)current.runOnUiThread(()->{
                    fontCache.remove(old);if(!current.isDestroyed()&&!current.isFinishing()){refresh(current);Toast.makeText(current,"Font imported",Toast.LENGTH_SHORT).show();showSettings(current);}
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
