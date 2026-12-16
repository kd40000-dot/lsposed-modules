package io.github.smartbookphrase;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Insert a native-styled setting immediately before Online Translator. No footer. */
final class InlineBookPreference {
    static final String LABEL="Prefer saved dictionary definitions";
    private static final String DESCRIPTION="Use saved dictionary definitions before requesting a new translation.";
    private final Class<?> recycler;
    private final Map<ViewGroup,Expansion> expanded=new WeakHashMap<>();
    private final Map<View,WeakReference<View>> direct=new WeakHashMap<>();
    private final Set<Method> hooks=new HashSet<>();
    private final Set<Class<?>> hookedAdapters=new HashSet<>();
    private final Set<String> diagnostics=new HashSet<>();
    InlineBookPreference(Class<?> recycler){this.recycler=recycler;}

    void inspect(Activity a,View root,boolean book){
        // Recycled views must not carry the added control to unrelated rows.
        for(ViewGroup host:new ArrayList<>(expanded.keySet())){
            if(host!=null && host.getRootView()==root && (!book || find(host,"Online Translator")==null))remove(host);
        }
        for(Map.Entry<View,WeakReference<View>> entry:new ArrayList<>(direct.entrySet())){
            View row=entry.getKey(), added=entry.getValue().get();
            if(row==null || added==null)continue;
            if(added.getRootView()==root && (!book || find(row,"Online Translator")==null)){
                if(added.getParent() instanceof ViewGroup)((ViewGroup)added.getParent()).removeView(added);
                direct.remove(row);
            }
        }
        if(!book || find(root,LABEL)!=null)return;
        TextView title=find(root,"Online Translator");
        if(title==null)return;
        try{
            ViewGroup nativeRow=locateRow(title);
            if(nativeRow==null){once("Native Online Translator switch row not found");return;}
            CompoundButton nativeSwitch=findSwitch(nativeRow);
            ViewGroup list=verticalList(nativeRow);
            if(list!=null){
                View anchor=nativeRow;
                while(anchor.getParent()!=list)anchor=(View)anchor.getParent();
                View copy=makeRow(a,nativeRow,title,nativeSwitch,list);
                if(copy==null)return;
                LinearLayout.LayoutParams params=anchor.getLayoutParams() instanceof LinearLayout.LayoutParams
                    ?new LinearLayout.LayoutParams((LinearLayout.LayoutParams)anchor.getLayoutParams())
                    :new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
                params.height=ViewGroup.LayoutParams.WRAP_CONTENT;params.weight=0;
                list.addView(copy,list.indexOfChild(anchor),params);
                direct.put(nativeRow,new WeakReference<>(copy));
                once("Saved-definition row inserted before Online Translator in native vertical list");
                return;
            }
            // RecyclerView owns its direct children. Expand the existing setting
            // item rather than inserting a foreign RecyclerView child or changing
            // adapter indices. The extra row scrolls with the native setting.
            ViewGroup host=findItemRoot(nativeRow);
            if(host==null)host=nativeRow;
            if(expanded.containsKey(host))return;
            if(recycler.isInstance(host))return;
            if(host.getLayoutParams()==null || host.getLayoutParams().height!=ViewGroup.LayoutParams.WRAP_CONTENT){
                once("Inline row unavailable: native item is not wrap-content ("+host.getClass().getName()+")");
                return;
            }
            View copy=makeRow(a,nativeRow,title,nativeSwitch,null);
            if(copy==null)return;
            hookLayout(host.getClass());
            installRebindHook(host);
            Slot slot=new Slot(host.getContext());
            slot.addView(copy,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
            Expansion e=new Expansion(slot);
            expanded.put(host,e);
            try{
                host.addView(slot,new ViewGroup.LayoutParams(0,0));
                host.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                    @Override public void onViewAttachedToWindow(View v){}
                    @Override public void onViewDetachedFromWindow(View v){
                        v.removeOnAttachStateChangeListener(this);
                        v.post(()->{if(!v.isAttachedToWindow())remove((ViewGroup)v);});
                    }
                });
                host.requestLayout();
                once("Saved-definition row integrated above Online Translator in scrolling item");
            }catch(Throwable failure){
                expanded.remove(host);
                if(slot.getParent()==host)host.removeView(slot);
                throw failure;
            }
        }catch(Throwable t){once("Inline saved-definition placement failed: "+t.getClass().getSimpleName()+": "+t.getMessage());}
    }

    private ViewGroup locateRow(TextView title){
        for(ViewParent p=title.getParent();p instanceof ViewGroup;p=p.getParent()){
            ViewGroup v=(ViewGroup)p;
            if(recycler.isInstance(v) || find(v,"Translation reading")!=null || find(v,"Advanced settings")!=null)break;
            if(findSwitch(v)!=null)return v;
        }
        return null;
    }
    private ViewGroup verticalList(ViewGroup row){
        for(ViewParent p=row.getParent();p instanceof ViewGroup;p=p.getParent()){
            ViewGroup v=(ViewGroup)p;
            if(recycler.isInstance(v))return null;
            if(v instanceof LinearLayout && ((LinearLayout)v).getOrientation()==LinearLayout.VERTICAL
               && find(v,"Translation reading")!=null)return v;
        }
        return null;
    }
    private ViewGroup findItemRoot(View row){
        View child=row;
        for(ViewParent p=row.getParent();p instanceof ViewGroup;p=p.getParent()){
            if(recycler.isInstance(p))return child instanceof ViewGroup?(ViewGroup)child:null;
            child=(View)p;
        }
        return null;
    }
    private View makeRow(Activity a,ViewGroup original,TextView title,CompoundButton nativeSwitch,ViewGroup parent)throws Exception{
        if(nativeSwitch==null)return null;
        View clone=null;
        TextView label=null,description=null;
        CompoundButton toggle=null;
        // Reinflate the exact native row resource when it is a standalone layout.
        if(Build.VERSION.SDK_INT>=29 && original.getSourceLayoutResId()!=0 && title.getId()!=View.NO_ID && nativeSwitch.getId()!=View.NO_ID){
            try{
                View candidate=LayoutInflater.from(original.getContext()).inflate(original.getSourceLayoutResId(),parent,false);
                View labelView=candidate.findViewById(title.getId());
                View switchView=candidate.findViewById(nativeSwitch.getId());
                if(candidate.getClass()==original.getClass() && labelView instanceof TextView
                   && switchView instanceof CompoundButton && switchView.getClass()==nativeSwitch.getClass()
                   && countSwitches(candidate)==1){
                    clone=candidate;label=(TextView)labelView;toggle=(CompoundButton)switchView;
                    TextView sourceDescription=description(original,title,nativeSwitch);
                    if(sourceDescription!=null && sourceDescription.getId()!=View.NO_ID){
                        View d=candidate.findViewById(sourceDescription.getId());
                        if(d instanceof TextView)description=(TextView)d;
                    }
                    if(sourceDescription==null || description==null)clone=null;
                    else{
                        copyTextStyle(title,label);
                        copyTextStyle(sourceDescription,description);
                        copySwitchStyle(nativeSwitch,toggle);
                        once("Using original native setting layout and "+toggle.getClass().getName());
                    }
                }
            }catch(Throwable e){once("Native row inflation unavailable: "+e.getClass().getSimpleName());clone=null;}
        }
        if(clone==null){
            // Some settings are built programmatically. Instantiate the exact
            // native Google/Material switch class and copy its current styling.
            // Never substitute an android.widget.Switch for a Material switch.
            toggle=(CompoundButton)nativeSwitch.getClass().getConstructor(Context.class).newInstance(nativeSwitch.getContext());
            copySwitchStyle(nativeSwitch,toggle);
            LinearLayout row=new LinearLayout(original.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(original.getPaddingLeft(),original.getPaddingTop(),original.getPaddingRight(),original.getPaddingBottom());
            row.setMinimumHeight(original.getMinimumHeight());
            if(original.getBackground()!=null && original.getBackground().getConstantState()!=null)
                row.setBackground(original.getBackground().getConstantState().newDrawable(original.getResources()).mutate());
            LinearLayout labels=new LinearLayout(original.getContext());labels.setOrientation(LinearLayout.VERTICAL);
            label=new TextView(title.getContext());copyTextStyle(title,label);
            TextView sourceDescription=description(original,title,nativeSwitch);
            description=new TextView(title.getContext());copyTextStyle(sourceDescription!=null?sourceDescription:title,description);
            labels.addView(label,new LinearLayout.LayoutParams(-1,-2));
            LinearLayout.LayoutParams desc=new LinearLayout.LayoutParams(-1,-2);
            desc.topMargin=Math.round(4*title.getResources().getDisplayMetrics().density);
            labels.addView(description,desc);
            LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-2,1);
            left.rightMargin=Math.round(16*title.getResources().getDisplayMetrics().density);
            row.addView(labels,left);
            LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(
                nativeSwitch.getLayoutParams()!=null && nativeSwitch.getLayoutParams().width>0?nativeSwitch.getLayoutParams().width:-2,
                nativeSwitch.getLayoutParams()!=null && nativeSwitch.getLayoutParams().height>0?nativeSwitch.getLayoutParams().height:-2);
            row.addView(toggle,right);clone=row;
            once("Using matching native switch class "+toggle.getClass().getName()+" with copied typography");
        }
        label.setText(LABEL);
        description.setText(DESCRIPTION);description.setVisibility(View.VISIBLE);
        final CompoundButton control=toggle;
        control.setOnCheckedChangeListener(null);control.setOnClickListener(null);
        control.setChecked(SavedDefinitions.preferSaved(a));
        control.setContentDescription(LABEL);
        control.setEnabled(true);
        control.setOnCheckedChangeListener((b,checked)->SavedDefinitions.setPreferSaved(a,checked));
        clone.setClickable(true);clone.setOnClickListener(v->control.setChecked(!control.isChecked()));
        return clone;
    }
    private static void copyTextStyle(TextView from,TextView to){
        to.setTextColor(from.getTextColors());to.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,from.getTextSize());
        to.setTypeface(from.getTypeface());to.setLetterSpacing(from.getLetterSpacing());
        to.setIncludeFontPadding(from.getIncludeFontPadding());
        to.setLineSpacing(from.getLineSpacingExtra(),from.getLineSpacingMultiplier());
        to.setGravity(from.getGravity());to.setMaxLines(Integer.MAX_VALUE);
        to.setPadding(from.getPaddingLeft(),from.getPaddingTop(),from.getPaddingRight(),from.getPaddingBottom());
    }
    private static void copySwitchStyle(CompoundButton source,CompoundButton dest){
        dest.setButtonTintList(source.getButtonTintList());
        dest.setPadding(source.getPaddingLeft(),source.getPaddingTop(),source.getPaddingRight(),source.getPaddingBottom());
        dest.setMinWidth(source.getMinWidth());dest.setMinHeight(source.getMinHeight());
        dest.setMinimumWidth(source.getMinimumWidth());dest.setMinimumHeight(source.getMinimumHeight());
        // SwitchCompat/MaterialSwitch expose these native methods. Preserve
        // their own checked/unchecked drawables and ColorStateLists.
        for(String part:new String[]{"Thumb","Track","ThumbIcon","TrackDecoration"}){
            try{
                Object value=source.getClass().getMethod("get"+part+"Drawable").invoke(source);
                if(value instanceof Drawable){
                    Drawable d=(Drawable)value;
                    if(d.getConstantState()!=null)dest.getClass().getMethod("set"+part+"Drawable",Drawable.class)
                        .invoke(dest,d.getConstantState().newDrawable(dest.getResources()).mutate());
                }
            }catch(Exception ignored){}
            try{
                Object tint=source.getClass().getMethod("get"+part+"TintList").invoke(source);
                if(tint instanceof ColorStateList)dest.getClass().getMethod("set"+part+"TintList",ColorStateList.class).invoke(dest,tint);
            }catch(Exception ignored){}
        }
        for(String metric:new String[]{"SwitchMinWidth","SwitchPadding","ThumbTextPadding"}){
            try{int n=(Integer)source.getClass().getMethod("get"+metric).invoke(source);
                dest.getClass().getMethod("set"+metric,int.class).invoke(dest,n);}catch(Exception ignored){}
        }
    }
    private static TextView description(View root,TextView title,CompoundButton toggle){
        ArrayList<TextView> all=new ArrayList<>();collectText(root,all);
        for(TextView v:all)if(v!=title && v!=toggle && v.getVisibility()==View.VISIBLE
           && v.getText()!=null && v.getText().length()>0 && !(v instanceof CompoundButton))return v;
        return null;
    }
    private static void collectText(View v,ArrayList<TextView> out){
        if(v instanceof TextView)out.add((TextView)v);
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)collectText(g.getChildAt(i),out);}
    }
    private static int countSwitches(View v){
        int n=v instanceof CompoundButton?1:0;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)n+=countSwitches(g.getChildAt(i));}
        return n;
    }
    private static CompoundButton findSwitch(View v){
        if(v instanceof CompoundButton)return (CompoundButton)v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){
            CompoundButton b=findSwitch(g.getChildAt(i));if(b!=null)return b;}}
        return null;
    }
    static TextView find(View v,String text){
        if(v==null || v.getVisibility()!=View.VISIBLE)return null;
        if(v instanceof TextView && text.equalsIgnoreCase(((TextView)v).getText().toString().trim()))return (TextView)v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){
            TextView t=find(g.getChildAt(i),text);if(t!=null)return t;}}
        return null;
    }

    // The slot reports zero size during the host's normal measurement, so
    // it does not participate in constraints or native row layout. It is
    // measured and placed explicitly above the original row.
    private static final class Slot extends FrameLayout{
        boolean explicit;
        Slot(Context c){super(c);}
        @Override protected void onMeasure(int w,int h){
            if(explicit)super.onMeasure(w,h);else setMeasuredDimension(0,0);
        }
    }
    private static final class Expansion{
        final Slot slot;int height,offset;
        Expansion(Slot slot){this.slot=slot;}
    }
    private void hookLayout(Class<?> type)throws Exception{
        Method measure=method(type,"onMeasure",int.class,int.class);
        Method layout=method(type,"onLayout",boolean.class,int.class,int.class,int.class,int.class);
        if(hooks.add(measure))XposedBridge.hookMethod(measure,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p){
                ViewGroup host=(p.thisObject instanceof ViewGroup)?(ViewGroup)p.thisObject:null;
                Expansion e=expanded.get(host);
                if(e==null || p.hasThrowable())return;
                try{
                    int width=host.getMeasuredWidth();
                    e.slot.explicit=true;e.slot.forceLayout();
                    try{e.slot.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));}
                    finally{e.slot.explicit=false;}
                    e.height=e.slot.getMeasuredHeight();
                    XposedHelpers.callMethod(host,"setMeasuredDimension",host.getMeasuredWidthAndState(),
                        (host.getMeasuredHeight()+e.height) | (host.getMeasuredHeightAndState() & View.MEASURED_STATE_MASK));
                }catch(Throwable t){once("Inline measure failed: "+t.getClass().getSimpleName());host.post(()->remove(host));}
            }
        });
        if(hooks.add(layout))XposedBridge.hookMethod(layout,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                ViewGroup host=(p.thisObject instanceof ViewGroup)?(ViewGroup)p.thisObject:null;
                Expansion e=expanded.get(host);
                if(e==null)return;
                if(e.offset!=0)shift(host,e,-e.offset);
                e.offset=0;
                p.args[4]=(Integer)p.args[4]-e.height;
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                ViewGroup host=(p.thisObject instanceof ViewGroup)?(ViewGroup)p.thisObject:null;
                Expansion e=expanded.get(host);
                if(e==null)return;
                if(p.hasThrowable()){host.post(()->remove(host));return;}
                try{
                    shift(host,e,e.height);e.offset=e.height;
                    e.slot.layout(0,0,host.getWidth(),e.height);
                }catch(Throwable t){once("Inline layout failed: "+t.getClass().getSimpleName());host.post(()->remove(host));}
            }
        });
    }
    private static void shift(ViewGroup host,Expansion e,int dy){
        for(int i=0;i<host.getChildCount();i++){
            View child=host.getChildAt(i);if(child!=e.slot && child.getVisibility()!=View.GONE)child.offsetTopAndBottom(dy);
        }
    }
    private void remove(ViewGroup host){
        Expansion e=expanded.remove(host);
        if(e==null)return;
        if(e.offset!=0)shift(host,e,-e.offset);
        if(e.slot.getParent()==host)host.removeView(e.slot);
        host.requestLayout();
    }
    private void installRebindHook(ViewGroup host)throws Exception{
        ViewParent parent=host.getParent();
        if(!(parent instanceof View) || !recycler.isInstance(parent))return;
        Object adapter=recycler.getMethod("getAdapter").invoke(parent);
        if(adapter==null || !hookedAdapters.add(adapter.getClass()))return;
        // The binding method is called before layout. Remove only our extra
        // child, preserving all native holder data and positions.
        for(Method m:adapter.getClass().getMethods()){
            Class<?>[] params=m.getParameterTypes();
            if(!m.getName().equals("onBindViewHolder") || params.length!=2 || params[1]!=int.class)continue;
            XposedBridge.hookMethod(m,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    try{
                        Object item=XposedHelpers.getObjectField(p.args[0],"itemView");
                        if(item instanceof ViewGroup && expanded.containsKey(item))remove((ViewGroup)item);
                    }catch(Throwable ignored){}
                }
            });
        }
    }
    private static Method method(Class<?> cls,String name,Class<?>... params)throws NoSuchMethodException{
        for(Class<?> c=cls;c!=null;c=c.getSuperclass())try{
            Method m=c.getDeclaredMethod(name,params);m.setAccessible(true);return m;
        }catch(NoSuchMethodException ignored){}
        throw new NoSuchMethodException(name);
    }
    private void once(String message){if(diagnostics.add(message))XposedBridge.log("[SmartBookPhrase] "+message);}
}
