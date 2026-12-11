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

/** Alpha 2: reader-scoped eligibility override, with native-control fallback and bounded diagnostics. */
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
                        if (!PhrasePolicy.isPhrase(text)) return;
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
            log("Alpha 2 hooks installed (Smart Book 3.6 / 1804)");
        } catch (Throwable t) {
            for (int i = hooks.size() - 1; i >= 0; i--) {
                try { hooks.get(i).unhook(); } catch (Throwable ignored) {}
            }
            log("Hook installation failed: " + t);
        }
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
