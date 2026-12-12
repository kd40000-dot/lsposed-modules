package io.github.smartbookphrase;

import android.os.Handler;
import android.os.Looper;
import android.text.Spannable;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.text.style.UpdateAppearance;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Alpha 16: presentation-only overlay for spaced and hyphenated learned compounds. */
final class PhraseHighlights {
    private final Map<TextView, Rendered> visible = new WeakHashMap<>();
    // Views drawn by native dictionary spans may not have a usable overlay snapshot.
    // Main-thread only, weak keys, no selected text retained.
    private final Map<TextView, Boolean> nativePaintViews = new WeakHashMap<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean refreshQueued = new AtomicBoolean();
    private final AtomicInteger diagnostics = new AtomicInteger();
    private final AtomicInteger paintDiagnostics = new AtomicInteger();
    private final AtomicInteger changeDiagnostics = new AtomicInteger();
    private final Field holder, readerText, environment, repository, languageProvider,
            readerState, readerColors, learnedColor, words, changedText;
    private final Method language, learnedState;
    private final Class<?> repoType, nativeWordSpan;
    private final Field nativeWordKey;

    private static final class Rendered {
        final WeakReference<CharSequence> text;
        final WeakReference<Object> repo, colors;
        final Object language;
        Rendered(CharSequence text, Object repo, Object colors, Object language) {
            this.text = new WeakReference<>(text);
            this.repo = new WeakReference<>(repo);
            this.colors = new WeakReference<>(colors);
            this.language = language;
        }
    }

    // Only our own spans are removed. A draw-only span leaves all native
    // ClickableSpans, selection offsets, book data and other styling intact.
    private static final class LearnedPhraseSpan extends CharacterStyle implements UpdateAppearance {
        private final int color;
        LearnedPhraseSpan(int color) { this.color = color; }
        @Override public void updateDrawState(TextPaint paint) { paint.setColor(color); }
    }

    private PhraseHighlights(ClassLoader loader) throws Exception {
        Class<?> render = Class.forName("bn8", false, loader);
        Class<?> readerHolder = Class.forName("cn8", false, loader);
        Class<?> env = Class.forName("eg9", false, loader);
        Class<?> dm = Class.forName("dm1", false, loader);
        Class<?> lang = Class.forName("gb3", false, loader);
        Class<?> state = Class.forName("kf9", false, loader);
        Class<?> palette = Class.forName("om8", false, loader);
        Class<?> change = Class.forName("p86", false, loader);
        repoType = Class.forName("x86", false, loader);
        nativeWordSpan = Class.forName("bg9", false, loader);
        nativeWordKey = field(nativeWordSpan, "return");
        if (!android.text.style.ClickableSpan.class.isAssignableFrom(nativeWordSpan) ||
                nativeWordKey.getType()!=String.class)
            throw new IllegalStateException("Native word span signature changed");
        holder = field(render, "return");
        readerText = field(readerHolder, "class");
        environment = field(readerHolder, "goto");
        repository = field(env, "instanceof");
        languageProvider = field(env, "public");
        readerState = field(readerHolder, "val");
        readerColors = field(state, "package");
        // om8.abstract is initialized by jw1.transient(boolean), which reads
        // LEARNT_COLOR / NIGHT_LEARNT_COLOR. om8.continue is ordinary text.
        learnedColor = field(palette, "abstract");
        words = field(repoType, "null");
        changedText = field(change, "var");
        language = dm.getDeclaredMethod("transient");
        language.setAccessible(true);
        learnedState = repoType.getDeclaredMethod("extends", lang, String.class);
        learnedState.setAccessible(true);
        if (holder.getType() != readerHolder ||
                !TextView.class.isAssignableFrom(readerText.getType()) ||
                environment.getType() != env || languageProvider.getType() != dm ||
                readerState.getType() != state || readerColors.getType() != palette ||
                learnedColor.getType() != int.class || !Map.class.isAssignableFrom(words.getType()) ||
                changedText.getType() != String.class || language.getReturnType() != lang ||
                learnedState.getReturnType() != Boolean.class)
            throw new IllegalStateException("Highlight signatures changed");
    }

    static void install(ClassLoader loader) {
        List<XC_MethodHook.Unhook> hooks = new ArrayList<>();
        try {
            PhraseHighlights p = new PhraseHighlights(loader);
            Class<?> render = Class.forName("bn8", false, loader);
            Class<?> change = Class.forName("p86", false, loader);
            hooks.add(XposedBridge.hookMethod(render.getDeclaredMethod("invokeSuspend", Object.class), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable()) p.onRender(param.thisObject);
                }
            }));
            hooks.add(XposedBridge.hookMethod(change.getDeclaredMethod("invokeSuspend", Object.class), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.hasThrowable()) return;
                    try {
                        if (PhraseHighlightPolicy.isHighlightable((String) p.changedText.get(param.thisObject)) ||
                            ConstructionPolicy.isKey((String) p.changedText.get(param.thisObject))) {
                            p.queueRefresh();
                            // p86 returns tyc only after updating x86.null and publishing
                            // the native learned-state event. A suspended invocation is
                            // not a completed write; the final resume queues another refresh.
                            if (param.getResult()!=null && "tyc".equals(param.getResult().getClass().getName()) &&
                                    p.changeDiagnostics.getAndIncrement()<100)
                                XposedBridge.log("[SmartBookPhrase] Native compound color: learned-state write completed");
                        }
                    } catch (Throwable t) { p.diag("Learned refresh inspection failed: " + t.getClass().getSimpleName()); }
                }
            }));
            hooks.add(XposedBridge.hookMethod(p.repoType.getDeclaredMethod("transient", boolean.class), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable()) p.queueRefresh();
                }
            }));
            XposedBridge.log("[SmartBookPhrase] Alpha 18 compound highlighting hooks installed");
            p.installNativeDictionaryColor(loader);
        } catch (Throwable t) {
            for (int i = hooks.size() - 1; i >= 0; i--)
                try { hooks.get(i).unhook(); } catch (Throwable ignored) {}
            // Alpha 3 learned-entry behavior remains installed if highlighting fails.
            XposedBridge.log("[SmartBookPhrase] Highlight hooks not installed: " + t);
        }
    }

    /**
     * Native cn8.transient's dictionary-match branch constructs bg9 with ag9.var
     * before the ordinary word learned-state check. Keep its selection/category,
     * typeface and underline behavior, but use the native learned color when its
     * exact selection key is learned. No alias, mutation or additional vocabulary.
     */
    private void installNativeDictionaryColor(ClassLoader loader) {
        try {
            Class<?> adapter=Class.forName("kf9",false,loader);
            Class<?> env=Class.forName("eg9",false,loader);
            Class<?> category=Class.forName("ag9",false,loader);
            Class<?> reader=Class.forName("com.kursx.smartbook.shared.ReaderText",false,loader);
            Field spanAdapter=field(nativeWordSpan,"enum"), spanView=field(nativeWordSpan,"class"),
                spanCategory=field(nativeWordSpan,"tailrec"), spanColors=field(nativeWordSpan,"this"),
                adapterEnv=field(adapter,"class");
            Object dictionaryCategory=field(category,"var").get(null);
            Method draw=nativeWordSpan.getDeclaredMethod("updateDrawState",TextPaint.class);
            if(spanAdapter.getType()!=adapter || !TextView.class.isAssignableFrom(spanView.getType()) ||
                    spanCategory.getType()!=category || spanColors.getType()!=learnedColor.getDeclaringClass() ||
                    adapterEnv.getType()!=env || dictionaryCategory==null || draw.getReturnType()!=void.class)
                throw new IllegalStateException("Native dictionary draw signatures changed");
            XposedBridge.hookMethod(draw,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(p.hasThrowable() || Looper.myLooper()!=Looper.getMainLooper())return;
                    try{
                        Object span=p.thisObject;
                        if(spanCategory.get(span)!=dictionaryCategory)return;
                        String key=(String)nativeWordKey.get(span);
                        if(!PhraseHighlightPolicy.isHighlightable(key))return;
                        Object view=spanView.get(span);
                        if(!reader.isInstance(view))return;
                        Object nativeAdapter=spanAdapter.get(span);
                        if(!adapter.isInstance(nativeAdapter))return;
                        Object environment=adapterEnv.get(nativeAdapter);
                        if(environment==null)return;
                        Object repo=repository.get(environment);
                        Object lang=language.invoke(languageProvider.get(environment));
                        Object palette=spanColors.get(span);
                        if(!repoType.isInstance(repo) || lang==null || palette==null)return;
                        // Register both learned and unlearned views so both transitions
                        // repaint even when no presentation-only overlay was installed.
                        nativePaintViews.put((TextView)view,Boolean.TRUE);
                        Boolean learned=(Boolean)learnedState.invoke(repo,lang,key);
                        if(Boolean.TRUE.equals(learned))
                            ((TextPaint)p.args[0]).setColor(learnedColor.getInt(palette));
                        // False/null intentionally leaves the exact native dictionary color.
                        if(paintDiagnostics.getAndIncrement()<60)
                            XposedBridge.log("[SmartBookPhrase] Native compound color: dictionary span learned="+learned);
                    }catch(Throwable t){diag("Native compound color fallback: "+t.getClass().getSimpleName());}
                }
            });
            XposedBridge.log("[SmartBookPhrase] Alpha 18 native dictionary color precedence hook installed");
        }catch(Throwable t){
            // Preserve earlier phrase highlighting even if this optional hook fails.
            XposedBridge.log("[SmartBookPhrase] Native dictionary color hook unavailable: "+t.getClass().getSimpleName());
        }
    }

    private void onRender(Object coroutine) {
        // bn8 publishes the finished reader paragraph on the UI dispatcher.
        // Never mutate a TextView from an unexpected background thread.
        if (Looper.myLooper() != Looper.getMainLooper()) {
            diag("Reader highlight skipped: non-main render");
            return;
        }
        try {
            Object h = holder.get(coroutine);
            TextView view = (TextView) readerText.get(h);
            if (view == null) return;
            CharSequence text = view.getText();
            Object env = environment.get(h);
            Object repo = repository.get(env);
            Object lang = language.invoke(languageProvider.get(env));
            Object colors = readerColors.get(readerState.get(h));
            if (!(text instanceof Spannable) || !repoType.isInstance(repo) || lang == null || colors == null) {
                visible.remove(view);
                diag("Reader highlight skipped: missing native text/state");
                return;
            }
            Rendered r = new Rendered(text, repo, colors, lang);
            visible.put(view, r);
            apply(view, r);
        } catch (Throwable t) { diag("Reader highlight failed: " + t.getClass().getSimpleName()); }
    }

    private void queueRefresh() {
        if (!refreshQueued.compareAndSet(false, true)) return;
        main.post(() -> {
            refreshQueued.set(false);
            // Re-evaluate the currently published paragraphs against the actual native
            // set. The coroutine may suspend before the write, then emit again at completion.
            for (TextView view : new ArrayList<>(nativePaintViews.keySet())) {
                if (view!=null && view.isAttachedToWindow()) view.invalidate();
            }
            for (Map.Entry<TextView, Rendered> e : new ArrayList<>(visible.entrySet())) {
                TextView view = e.getKey();
                Rendered r = e.getValue();
                if (view == null || r == null) continue;
                if (view.getText() != r.text.get()) { visible.remove(view); continue; }
                try { apply(view, r); }
                catch (Throwable t) { diag("Reader refresh failed: " + t.getClass().getSimpleName()); }
            }
        });
    }

    private void apply(TextView view, Rendered r) throws Exception {
        CharSequence current = view.getText();
        if (current != r.text.get() || !(current instanceof Spannable)) return;
        Spannable text = (Spannable) current;
        Object repo = r.repo.get(), colors = r.colors.get();
        if (repo == null || colors == null) return;
        Object map = words.get(repo);
        Object set = map instanceof Map ? ((Map<?, ?>) map).get(r.language) : null;
        Object[] snapshot = set instanceof Set ? ((Set<?>) set).toArray() : new Object[0];
        String plain = text.toString();
        List<PhraseHighlightPolicy.Match> matches = PhraseHighlightPolicy.find(plain, snapshot);
        List<PhraseHighlightPolicy.Match> valid = new ArrayList<>();
        for (PhraseHighlightPolicy.Match m : matches) {
            // Native state returns null when learned highlighting is disabled.
            // Re-check the actual displayed spelling and language before coloring.
            if (Boolean.TRUE.equals(learnedState.invoke(repo, r.language, plain.substring(m.start, m.end))))
                valid.add(m);
        }
        // Native dictionary spans may render a different separator than their own
        // selection key. Validate that exact key against the native learned state;
        // never guess an alias or mark the individual syllables as learned.
        int nativeMatches=0;
        for (Object span : text.getSpans(0, text.length(), nativeWordSpan)) {
            int start=text.getSpanStart(span), end=text.getSpanEnd(span);
            String key=(String)nativeWordKey.get(span);
            if (!PhraseHighlightPolicy.matchesNativeRange(plain,start,end,key)) continue;
            if (!Boolean.TRUE.equals(learnedState.invoke(repo,r.language,key))) continue;
            boolean duplicate=false;
            for (PhraseHighlightPolicy.Match m:valid) {
                if (m.start==start && m.end==end) {duplicate=true;break;}
            }
            if (!duplicate) {
                valid.add(new PhraseHighlightPolicy.Match(start,end));
                nativeMatches++;
            }
        }
        int color = learnedColor.getInt(colors);
        LearnedPhraseSpan[] old = text.getSpans(0, text.length(), LearnedPhraseSpan.class);
        for (LearnedPhraseSpan s : old) text.removeSpan(s);
        for (PhraseHighlightPolicy.Match m : valid) {
            // Add after native spans, at standard priority; do not replace their behavior.
            text.setSpan(new LearnedPhraseSpan(color), m.start, m.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (old.length != 0 || !valid.isEmpty()) view.invalidate();
        ConstructionLearning.render(view,repo,r.language,color,learnedState);
        if (!valid.isEmpty() || old.length != 0) diag("Reader compound highlights: " + valid.size() + ", native-key ranges="+nativeMatches+", color=0x" + Integer.toHexString(color));
    }

    private static Field field(Class<?> owner, String name) throws Exception {
        Field f = owner.getDeclaredField(name); f.setAccessible(true); return f;
    }
    private void diag(String message) {
        if (diagnostics.getAndIncrement() < 80) XposedBridge.log("[SmartBookPhrase] " + message);
    }
}
