package io.github.smartbookphrase;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Place module controls on host settings screens only. The reader's options
 * menu is no longer extended. Fail closed if the exact anchors or a safe
 * insertion container are unavailable; never replace a native settings row.
 */
final class SettingsPlacement {
    private static final String PKG="com.kursx.smartbook";
    private static final String PREF_LABEL="Prefer saved dictionary definitions";
    private final Class<?> recycler;
    private final Map<View,Boolean> watched=new WeakHashMap<>();
    private final Map<View,WeakReference<Activity>> fontRows=new WeakHashMap<>();
    private final Map<View,Boolean> inserted=new WeakHashMap<>();
    private final ThreadLocal<Boolean> nativeClick=new ThreadLocal<>();
    private final Map<View,Boolean> reported=new WeakHashMap<>();

    private SettingsPlacement(ClassLoader loader)throws Exception{
        recycler=Class.forName("androidx.recyclerview.widget.RecyclerView",false,loader);
    }
    static void install(ClassLoader loader){
        ArrayList<XC_MethodHook.Unhook> hooks=new ArrayList<>();
        try{
            SettingsPlacement f=new SettingsPlacement(loader);
            hooks.add(XposedBridge.hookMethod(Activity.class.getDeclaredMethod("onResume"),new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    try{
                        Activity a=(Activity)p.thisObject;
                        if(PKG.equals(a.getPackageName()))f.watch(a,a.getWindow().getDecorView());
                    }catch(Throwable t){log("Settings screen watch skipped",t);}
                }
            }));
            hooks.add(XposedBridge.hookMethod(android.app.Dialog.class.getDeclaredMethod("show"),new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    try{
                        android.app.Dialog d=(android.app.Dialog)p.thisObject;
                        Activity a=activity(d.getContext());
                        if(a!=null && PKG.equals(a.getPackageName()) && d.getWindow()!=null)
                            f.watch(a,d.getWindow().getDecorView());
                    }catch(Throwable t){log("Settings dialog watch skipped",t);}
                }
            }));
            // Scope to a verified native Font row, not all buttons or text views.
            for(String name:new String[]{"performClick","callOnClick"}){
                hooks.add(XposedBridge.hookMethod(View.class.getDeclaredMethod(name),new XC_MethodHook(){
                    @Override protected void beforeHookedMethod(MethodHookParam p){
                        if(Boolean.TRUE.equals(f.nativeClick.get()))return;
                        View row=(View)p.thisObject;
                        WeakReference<Activity> ref=f.fontRows.get(row);
                        Activity a=ref==null?null:ref.get();
                        if(a==null || a.isDestroyed() || !row.isAttachedToWindow() || !ReaderFonts.available())return;
                        View root=row.getRootView();
                        if(!f.isInterface(root,a) || find(row,"Font")==null)return;
                        try{
                            ReaderFonts.openSettings(a,()->{
                                if(!row.isAttachedToWindow())return;
                                f.nativeClick.set(true);
                                try{row.performClick();}finally{f.nativeClick.remove();}
                            });
                            p.setResult(true);
                        }catch(Throwable t){log("Font settings open skipped",t);}
                    }
                }));
            }
            XposedBridge.log("[SmartBookPhrase] Alpha 25 settings placement installed");
        }catch(Throwable t){
            for(int i=hooks.size()-1;i>=0;i--)try{hooks.get(i).unhook();}catch(Throwable ignored){}
            log("Settings placement unavailable",t);
        }
    }
    private void watch(Activity a,View root){
        if(root==null || watched.containsKey(root))return;
        watched.put(root,true);
        WeakReference<Activity> owner=new WeakReference<>(a);
        root.getViewTreeObserver().addOnGlobalLayoutListener(()->{
            Activity current=owner.get();
            if(current!=null && !current.isDestroyed())inspect(current,root);
        });
        root.post(()->{Activity current=owner.get();if(current!=null && !current.isDestroyed())inspect(current,root);});
    }
    private void inspect(Activity a,View root){
        try{
            if(isBook(root,a)){
                addBookPreference(a,root);
                return;
            }
            if(isInterface(root,a)){
                TextView font=find(root,"Font");
                if(font==null)return;
                View row=clickableRow(font);
                if(row!=null && !fontRows.containsKey(row)){
                    fontRows.put(row,new WeakReference<>(a));
                    XposedBridge.log("[SmartBookPhrase] Interface Font row recognized");
                }else if(row==null && !reported.containsKey(root)){
                    reported.put(root,true);
                    XposedBridge.log("[SmartBookPhrase] Interface Font label found but no clickable row");
                }
            }
        }catch(Throwable t){log("Settings placement skipped",t);}
    }
    private boolean isBook(View root,Activity a){
        return (find(root,"Book settings")!=null || title(a,"Book settings"))
            && find(root,"Common settings")!=null && find(root,"Online Translator")!=null;
    }
    private boolean isInterface(View root,Activity a){
        return (find(root,"Interface")!=null || title(a,"Interface") || find(root,"Interface settings")!=null
                || title(a,"Interface settings"))
            && find(root,"Font")!=null && find(root,"Book settings")==null;
    }
    private static boolean title(Activity a,String label){
        return a.getTitle()!=null && label.equalsIgnoreCase(a.getTitle().toString().trim());
    }
    private static TextView find(View v,String label){
        if(v instanceof TextView && label.equalsIgnoreCase(((TextView)v).getText().toString().trim()))
            return (TextView)v;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){
                TextView found=find(group.getChildAt(i),label);if(found!=null)return found;
            }
        }
        return null;
    }
    private static View clickableRow(TextView text){
        View current=text;
        for(int i=0;i<5 && current!=null;i++){
            if(current.isClickable() && current.hasOnClickListeners())return current;
            ViewParent p=current.getParent();
            current=p instanceof View?(View)p:null;
        }
        return null;
    }
    private boolean underRecycler(View v){
        for(ViewParent p=v.getParent();p instanceof View;p=p.getParent())
            if(recycler.isInstance(p))return true;
        return false;
    }
    private void addBookPreference(Activity a,View root){
        if(find(root,PREF_LABEL)!=null)return;
        TextView anchor=find(root,"Online Translator");
        if(anchor==null || underRecycler(anchor))return;
        // Locate a vertical list containing a complete native setting row,
        // not an inner label container. Use the Advanced settings heading
        // and Translation reading as additional structural guards.
        View child=anchor;
        LinearLayout list=null;int index=-1;
        for(int i=0;i<8;i++){
            ViewParent parent=child.getParent();
            if(!(parent instanceof ViewGroup))break;
            if(parent instanceof LinearLayout){
                LinearLayout candidate=(LinearLayout)parent;
                if(candidate.getOrientation()==LinearLayout.VERTICAL
                   && find(candidate,"Translation reading")!=null
                   && find(child,"Translation reading")==null){
                    list=candidate;index=list.indexOfChild(child)+1;break;
                }
            }
            child=(View)parent;
        }
        if(list==null || index<1){
            if(!reported.containsKey(root)){
                reported.put(root,true);
                XposedBridge.log("[SmartBookPhrase] Book settings recognized; safe vertical insertion unavailable");
            }
            return;
        }
        if(inserted.containsKey(list))return;
        Switch toggle=new Switch(anchor.getContext());
        toggle.setText(PREF_LABEL);
        toggle.setTextColor(anchor.getTextColors());
        toggle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,anchor.getTextSize());
        toggle.setTypeface(anchor.getTypeface());
        toggle.setChecked(SavedDefinitions.preferSaved(a));
        toggle.setContentDescription(PREF_LABEL);
        int px=Math.round(16*anchor.getResources().getDisplayMetrics().density);
        toggle.setPadding(px,px,px,px);
        toggle.setMinHeight(px*3);
        toggle.setOnCheckedChangeListener((button,checked)->SavedDefinitions.setPreferSaved(a,checked));
        list.addView(toggle,index,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        inserted.put(list,true);
        XposedBridge.log("[SmartBookPhrase] Book settings saved-definition switch inserted");
    }
    private static Activity activity(Context c){
        for(int i=0;c!=null && i<24;i++){
            if(c instanceof Activity)return (Activity)c;
            if(!(c instanceof ContextWrapper))break;
            Context next=((ContextWrapper)c).getBaseContext();if(next==c)break;c=next;
        }
        return null;
    }
    private static void log(String message,Throwable t){
        XposedBridge.log("[SmartBookPhrase] "+message+": "+t.getClass().getSimpleName());
    }
}
