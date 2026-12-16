package io.github.smartbookphrase;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** Alpha 3: reader adapter header eligibility plus native-control fallback. */
public final class PhraseModule implements IXposedHookLoadPackage {
    private static final String PKG = "com.kursx.smartbook";
    private static final String READER = PKG + ".reader.ReaderActivity";
    private static final String DEX_HASH = "d8fc523b4a6257822c75c8fa86c2947c6dc216e313b3cdc09fe61e4a70e9e0c3";
    private static final String EXTRA = "smartbookphrase.previousScope";
    private final ThreadLocal<Binding> active = new ThreadLocal<>();
    private final AtomicInteger diagnostics = new AtomicInteger();
    private volatile WeakReference<Activity> foregroundReader = new WeakReference<>(null);

    private static final class Binding {
        final String text;
        boolean stateSeen;
        Boolean learned;
        boolean predicateSeen;
        Binding(String text) { this.text = text; }
    }

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!PKG.equals(lp.packageName) || !PKG.equals(lp.processName)) return;
        List<XC_MethodHook.Unhook> hooks = new ArrayList<>();
        try {
            if (lp.appInfo == null || !matchesDex(lp.appInfo.sourceDir)) {
                log("Unsupported APK fingerprint; no hooks installed"); return;
            }
            ClassLoader loader = lp.classLoader;
            Class<?> binderClass = Class.forName("n75", false, loader);
            Class<?> itemClass = Class.forName("o75", false, loader);
            Class<?> predicateClass = Class.forName("jmb", false, loader);
            Class<?> readerClass = Class.forName(READER, false, loader);
            Class<?> stateClass = Class.forName("x86", false, loader);
            Class<?> languageClass = Class.forName("gb3", false, loader);
            final Field selected = findField(itemClass, "transient");
            final Field itemView = findField(binderClass, "itemView");
            final Field learnedView = findField(binderClass, "infix");
            final Method record = binderClass.getDeclaredMethod("record", boolean.class);
            record.setAccessible(true);
            Method bind = binderClass.getDeclaredMethod("transient", itemClass);
            Method predicate = predicateClass.getDeclaredMethod("transient", String.class);
            Method state = stateClass.getDeclaredMethod("extends", languageClass, String.class);
            if (selected.getType() != String.class || !View.class.isAssignableFrom(itemView.getType()) ||
                    !TextView.class.isAssignableFrom(learnedView.getType()) ||
                    record.getReturnType() != void.class || bind.getReturnType() != void.class ||
                    predicate.getReturnType() != boolean.class || !Modifier.isStatic(predicate.getModifiers()) ||
                    state.getReturnType() != Boolean.class) {
                log("Unexpected hook signatures; no hooks installed"); return;
            }

            // The binder may use a themed/dialog context rather than the reader itself.
            // Track resumed activity only in this app process, not in other applications.
            hooks.add(XposedBridge.hookMethod(Activity.class.getDeclaredMethod("onResume"), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Activity a = (Activity) p.thisObject;
                    if (readerClass.isInstance(a)) {
                        foregroundReader = new WeakReference<>(a);
                        diag("Reader resumed");
                    } else foregroundReader = new WeakReference<>(null);
                }
            }));
            hooks.add(XposedBridge.hookMethod(Activity.class.getDeclaredMethod("onPause"), new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (foregroundReader.get() == p.thisObject) foregroundReader = new WeakReference<>(null);
                }
            }));
            hooks.add(XposedBridge.hookMethod(state, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Binding b = active.get();
                    if (b != null && b.text.equals(p.args[1]) && !p.hasThrowable()) {
                        b.stateSeen = true;
                        b.learned = (Boolean) p.getResult();
                    }
                }
            }));
            hooks.add(XposedBridge.hookMethod(predicate, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Binding b = active.get();
                    if (b != null && b.text.equals(p.args[0]) && !p.hasThrowable()) {
                        b.predicateSeen = true;
                        if (Boolean.FALSE.equals(p.getResult())) p.setResult(true);
                    }
                }
            }));
            hooks.add(XposedBridge.hookMethod(bind, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    p.setObjectExtra(EXTRA, active.get());
                    active.remove();
                    try {
                        if (p.args[0] == null) return;
                        String text = (String) selected.get(p.args[0]);
                        boolean phrase = (PhrasePolicy.isPhrase(text) || ConstructionPolicy.isKey(text));
                        if (foregroundReader.get() != null) diag("Native binder reached: phrase=" + phrase);
                        if (!phrase) return;
                        View view = (View) itemView.get(p.thisObject);
                        Activity owner = view == null ? null : findActivity(view.getContext());
                        boolean direct = owner != null && readerClass.isInstance(owner);
                        Activity reader = foregroundReader.get();
                        boolean fallback = owner == null && reader != null && !reader.isFinishing()
                                && !reader.isDestroyed() && Looper.myLooper() == Looper.getMainLooper();
                        diag("Phrase bind: scope=" + (direct ? "reader-context" : fallback ? "foreground-reader" : "rejected"));
                        if (view != null && (direct || fallback)) active.set(new Binding(text));
                    } catch (Throwable t) {
                        active.remove();
                        diag("Reader binding not modified: " + t.getClass().getSimpleName());
                    }
                }
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Binding b = active.get();
                    try {
                        if (b == null || p.hasThrowable()) return;
                        TextView control = (TextView) learnedView.get(p.thisObject);
                        if (control == null) { diag("Learned view unavailable"); return; }
                        diag("Phrase state: predicate=" + b.predicateSeen + ", repository=" +
                                (b.stateSeen ? b.learned == null ? "null" : "valid" : "not observed") +
                                ", visibility=" + control.getVisibility() + ", listener=" + control.hasOnClickListeners());
                        // Preserve the native disabled/null state and require an existing click handler.
                        // If ART bypasses the predicate hook, the native view can still be enabled after bind.
                        if (b.stateSeen && b.learned != null && control.hasOnClickListeners()
                                && control.getVisibility() != View.VISIBLE) {
                            record.invoke(p.thisObject, b.learned.booleanValue());
                            control.setVisibility(View.VISIBLE);
                            diag("Native Learned control made visible");
                        }
                    } catch (Throwable t) {
                        diag("Learned fallback failed: " + t.getClass().getSimpleName());
                    } finally {
                        Binding previous = (Binding) p.getObjectExtra(EXTRA);
                        if (previous == null) active.remove(); else active.set(previous);
                    }
                }
            }));
            installAdapterHooks(loader, itemClass, selected, binderClass, learnedView, record,
                    languageClass, hooks);
            log("Alpha 24 reader hooks installed (Smart Book 3.6 / 1804)");
            PhraseHighlights.install(loader);
            ReaderHyphenation.install(loader);
            // Alpha 19: native compounds already work. Do not install the generic
            // segmentation/predicate override introduced experimentally in Alpha 17.
            SavedDefinitions.install(loader, lp.appInfo.sourceDir);
            ConstructionLearning.install(loader);
            NoesisExport.install(loader, lp.appInfo.sourceDir);
            ReaderFonts.install(loader);
        } catch (Throwable t) {
            for (int i = hooks.size() - 1; i >= 0; i--) {
                try { hooks.get(i).unhook(); } catch (Throwable ignored) {}
            }
            log("Hook installation failed: " + t);
        }
    }


    /**
     * dlc creates the reader's three translation-panel adapters. Both dynamic adapters
     * omit the header at the count/type stage for phrases; pl caches the same gate.
     * Register only eligible adapters created while the reader is active. Keep their
     * layout stable even when the reader temporarily pauses.
     */
    private void installAdapterHooks(ClassLoader loader, Class<?> itemClass,
            Field selected, Class<?> binderClass, Field learnedView, Method record,
            Class<?> languageClass, List<XC_MethodHook.Unhook> hooks) throws Exception {
        Class<?> fragment = Class.forName("dlc", false, loader);
        Class<?> ai = Class.forName("v3c", false, loader);
        Class<?> translation = Class.forName("xm", false, loader);
        Class<?> paragraphs = Class.forName("pl", false, loader);
        Class<?> holder = Class.forName("androidx.recyclerview.widget.COM3", false, loader);
        Class<?> repo = Class.forName("n86", false, loader);
        Class<?> settings = Class.forName("i09", false, loader);
        final Field repository = findField(binderClass, "return");
        final Field preference = findField(binderClass, "class");
        final Field language = findField(itemClass, "record");
        final java.lang.reflect.Constructor<?> langCtor = languageClass.getDeclaredConstructor(String.class, String.class);
        langCtor.setAccessible(true);
        final Method currentLanguage = settings.getDeclaredMethod("throw");
        currentLanguage.setAccessible(true);
        final Method learnedState = repo.getDeclaredMethod("extends", languageClass, String.class);
        learnedState.setAccessible(true);
        final Field aiText = findField(ai, "tailrec");
        final Field aiLazy = findField(ai, "crossinline");
        final Method lazyValue = aiLazy.getType().getDeclaredMethod("getValue");
        lazyValue.setAccessible(true);
        final Field xmItem = findField(translation, "native");
        final Field plItem = findField(paragraphs, "tailrec");
        final Field plEnabled = findField(paragraphs, "this");
        final Field aiDetails = findField(ai, "while");
        final Field aiBody = findField(ai, "false");
        final Field xmDetails = findField(translation, "while");
        final Field xmBody = findField(translation, "this");
        final Field xmOther = findField(translation, "import");
        if (aiText.getType() != String.class || xmItem.getType() != itemClass ||
                plItem.getType() != itemClass || plEnabled.getType() != boolean.class ||
                aiBody.getType() != String.class || xmBody.getType() != String.class ||
                xmOther.getType() != String.class || repository.getType() != repo ||
                preference.getType() != settings || language.getType() != String.class ||
                currentLanguage.getReturnType() != String.class ||
                learnedState.getReturnType() != Boolean.class)
            throw new IllegalStateException("Adapter field signatures changed");

        final java.util.Map<Object, String> eligible = java.util.Collections.synchronizedMap(
                new java.util.WeakHashMap<Object, String>());
        for (Method factory : fragment.getDeclaredMethods()) {
            Class<?> result = factory.getReturnType();
            if (!(result == ai && factory.getName().equals("inline")) &&
                !(result == translation && factory.getName().equals("operator")) &&
                !(result == paragraphs && factory.getName().equals("super"))) continue;
            hooks.add(XposedBridge.hookMethod(factory, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (p.hasThrowable() || p.getResult() == null) return;
                        Activity reader = foregroundReader.get();
                        if (reader == null || reader.isFinishing() || reader.isDestroyed() ||
                                Looper.myLooper() != Looper.getMainLooper()) return;
                        Object adapter = p.getResult();
                        String text = result == ai ? (String) aiText.get(adapter) :
                                (String) selected.get((result == translation ? xmItem : plItem).get(adapter));
                        boolean phrase = (PhrasePolicy.isPhrase(text) || ConstructionPolicy.isKey(text));
                        diag("Reader adapter " + result.getSimpleName() + ": phrase=" + phrase);
                        if (!phrase) return;
                        if (result == paragraphs) {
                            // pl computes its header flag in its constructor; set it
                            // before the factory returns the newly created adapter.
                            plEnabled.setBoolean(adapter, true);
                            if (!plEnabled.getBoolean(adapter)) return;
                        }
                        eligible.put(adapter, text);
                    } catch (Throwable t) { diag("Adapter registration failed: " + t.getClass().getSimpleName()); }
                }
            }));
        }
        // v3c and xm have no mutable header flag: reconstruct their exact
        // native item count and types with a header at position zero.
        for (Class<?> adapter : new Class<?>[]{ai, translation}) {
            final boolean isAi = adapter == ai;
            hooks.add(XposedBridge.hookMethod(adapter.getDeclaredMethod("getItemCount"), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || !eligible.containsKey(p.thisObject)) return;
                    try {
                        boolean details = isAi ?
                                aiDetails.get(p.thisObject) != null && nonempty(aiBody.get(p.thisObject)) :
                                xmDetails.get(p.thisObject) != null &&
                                    (nonempty(xmBody.get(p.thisObject)) || nonempty(xmOther.get(p.thisObject)));
                        p.setResult(HeaderPolicy.count(details));
                    } catch (Throwable t) { diag("Header count failed: " + t.getClass().getSimpleName()); }
                }
            }));
            hooks.add(XposedBridge.hookMethod(adapter.getDeclaredMethod("getItemViewType", int.class), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || !eligible.containsKey(p.thisObject)) return;
                    p.setResult(HeaderPolicy.type((Integer) p.args[0]));
                }
            }));
        }
        for (Class<?> adapter : new Class<?>[]{ai, translation, paragraphs}) {
            hooks.add(XposedBridge.hookMethod(adapter.getDeclaredMethod("onBindViewHolder", holder, int.class), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || !eligible.containsKey(p.thisObject) ||
                            (Integer) p.args[1] != 0 || !binderClass.isInstance(p.args[0])) return;
                    try {
                        Object vh = p.args[0];
                        Object item = adapter == ai ? lazyValue.invoke(aiLazy.get(p.thisObject)) :
                                (adapter == translation ? xmItem : plItem).get(p.thisObject);
                        String text = (String) selected.get(item);
                        if (!text.equals(eligible.get(p.thisObject))) return;
                        Object lang = langCtor.newInstance(language.get(item),
                                currentLanguage.invoke(preference.get(vh)));
                        Boolean value = (Boolean) learnedState.invoke(repository.get(vh), lang, text);
                        TextView control = (TextView) learnedView.get(vh);
                        // The native n75 binder installs v81 even for an ineligible
                        // phrase. Do not invent a click handler or override null state.
                        diag("Adapter header " + adapter.getSimpleName() + ": state=" +
                                (value == null ? "null" : "valid") + ", listener=" +
                                (control != null && control.hasOnClickListeners()));
                        if (value != null && control != null && control.hasOnClickListeners()) {
                            record.invoke(vh, value.booleanValue());
                            control.setVisibility(View.VISIBLE);
                            diag("Reader phrase header enabled");
                        }
                    } catch (Throwable t) { diag("Adapter header failed: " + t.getClass().getSimpleName()); }
                }
            }));
        }
        log("Reader adapter hooks installed (v3c, xm, pl)");
    }

    private static boolean nonempty(Object value) {
        return value instanceof String && !((String) value).isEmpty();
    }

    private static Field findField(Class<?> c, String name) throws NoSuchFieldException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try { Field f = k.getDeclaredField(name); f.setAccessible(true); return f; }
            catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }

    private static Activity findActivity(Context context) {
        for (int i = 0; context != null && i < 32; i++) {
            if (context instanceof Activity) return (Activity) context;
            if (!(context instanceof ContextWrapper)) break;
            Context next = ((ContextWrapper) context).getBaseContext();
            if (next == context) break;
            context = next;
        }
        return null;
    }

    private static boolean matchesDex(String source) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (ZipFile apk = new ZipFile(source)) {
            ZipEntry entry = apk.getEntry("classes3.dex");
            if (entry == null) return false;
            try (InputStream input = apk.getInputStream(entry)) {
                byte[] buffer = new byte[32768];
                int n;
                while ((n = input.read(buffer)) != -1) sha.update(buffer, 0, n);
            }
        }
        StringBuilder out = new StringBuilder(64);
        for (byte b : sha.digest()) { int v = b & 255; out.append(Character.forDigit(v >>> 4, 16)); out.append(Character.forDigit(v & 15, 16)); }
        return DEX_HASH.contentEquals(out);
    }

    // Never log selected text or book contents; limit per-process diagnostic output.
    private void diag(String message) { if (diagnostics.getAndIncrement() < 80) log(message); }
    private static void log(String message) { XposedBridge.log("[SmartBookPhrase] " + message); }
}
