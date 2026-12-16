package io.github.smartbookphrase;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.view.Gravity;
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
    private final Map<View,Pinned> pinned=new WeakHashMap<>();
    private static final class Pinned {
        final FrameLayout frame;
        final View body;
        final Switch toggle;
        final int originalBottom;
        final int addedHeight;
        Pinned(FrameLayout frame,View body,Switch toggle,int originalBottom,int addedHeight){
            this.frame=frame;this.body=body;this.toggle=toggle;this.originalBottom=originalBottom;this.addedHeight=addedHeight;
        }
    }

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
            XposedBridge.log("[SmartBookPhrase] Alpha 26 settings placement installed");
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
            removePinned(root);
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
        // A scrolling settings list may detach rows, so do not require two
        // specific settings to be simultaneously visible.
        boolean heading=find(root,"Book settings")!=null || title(a,"Book settings");
        if(!heading)return false;
        return pinned.containsKey(root) || find(root,"Common settings")!=null
            || find(root,"Online Translator")!=null || find(root,"Translation reading")!=null
            || find(root,"Pronunciation settings")!=null || find(root,"Paragraph pronunciation")!=null
            || find(root,"Hide paragraph translation buttons")!=null;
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
        if(v==null || v.getVisibility()!=View.VISIBLE)return null;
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
        if(anchor==null || underRecycler(anchor)){
            addPinned(a,root,anchor);
            return;
        }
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
            addPinned(a,root,anchor);
            return;
        }
        if(inserted.containsKey(list))return;
        Switch toggle=makeToggle(a,anchor);
        list.addView(toggle,index,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        inserted.put(list,true);
        XposedBridge.log("[SmartBookPhrase] Book settings saved-definition switch inserted");
    }
    private Switch makeToggle(Activity a,TextView anchor){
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
        return toggle;
    }
    // A RecyclerView or constrained settings layout cannot safely accept an
    // arbitrary child. Reserve space at the bottom of the native content frame
    // instead, without reparenting views, modifying adapters or obscuring rows.
    private void addPinned(Activity a,View root,TextView anchor){
        if(pinned.containsKey(root))return;
        if(root!=a.getWindow().getDecorView())return;
        View content=root.findViewById(android.R.id.content);
        if(!(content instanceof FrameLayout))return;
        FrameLayout frame=(FrameLayout)content;
        if(frame.getChildCount()!=1){
            reportStructure(root,"content child count="+frame.getChildCount());
            return;
        }
        View body=frame.getChildAt(0);
        if(!(body.getLayoutParams() instanceof FrameLayout.LayoutParams)){
            reportStructure(root,"content layout params="+body.getLayoutParams().getClass().getName());
            return;
        }
        FrameLayout.LayoutParams original=(FrameLayout.LayoutParams)body.getLayoutParams();
        if(original.height!=ViewGroup.LayoutParams.MATCH_PARENT){
            reportStructure(root,"content height="+original.height);
            return;
        }
        if(anchor==null)anchor=find(root,"Translation reading");
        if(anchor==null)anchor=find(root,"Paragraph pronunciation");
        if(anchor==null)anchor=find(root,"Book settings");
        if(anchor==null)return;
        Switch toggle=makeToggle(a,anchor);
        android.util.TypedValue bg=new android.util.TypedValue();
        if(a.getTheme().resolveAttribute(android.R.attr.colorBackground,bg,true)){
            if(bg.resourceId!=0)toggle.setBackgroundResource(bg.resourceId);
            else if(bg.type>=android.util.TypedValue.TYPE_FIRST_COLOR_INT && bg.type<=android.util.TypedValue.TYPE_LAST_COLOR_INT)
                toggle.setBackgroundColor(bg.data);
        }
        int height=Math.round(76*frame.getResources().getDisplayMetrics().density);
        FrameLayout.LayoutParams bar=new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,height,Gravity.BOTTOM);
        FrameLayout.LayoutParams reserved=new FrameLayout.LayoutParams(original);
        reserved.bottomMargin+=height;
        Pinned state=new Pinned(frame,body,toggle,original.bottomMargin,height);
        pinned.put(root,state);
        try{
            body.setLayoutParams(reserved);
            frame.addView(toggle,bar);
            XposedBridge.log("[SmartBookPhrase] Book settings saved-definition switch inserted in reserved bottom row");
        }catch(Throwable t){
            pinned.remove(root);
            body.setLayoutParams(original);
            if(toggle.getParent()==frame)frame.removeView(toggle);
            log("Book settings fallback insertion failed",t);
        }
    }
    private void removePinned(View root){
        Pinned state=pinned.remove(root);
        if(state==null)return;
        if(state.toggle.getParent()==state.frame)state.frame.removeView(state.toggle);
        if(state.body.getParent()==state.frame && state.body.getLayoutParams() instanceof FrameLayout.LayoutParams){
            FrameLayout.LayoutParams current=(FrameLayout.LayoutParams)state.body.getLayoutParams();
            if(current.bottomMargin==state.originalBottom+state.addedHeight){
                FrameLayout.LayoutParams restored=new FrameLayout.LayoutParams(current);
                restored.bottomMargin=state.originalBottom;
                state.body.setLayoutParams(restored);
            }
        }
    }
    private void reportStructure(View root,String reason){
        XposedBridge.log("[SmartBookPhrase] Book settings fallback unavailable: "+reason);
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
