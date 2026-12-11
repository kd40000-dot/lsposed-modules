package io.github.smartbookphrase;

import android.content.Context;
import android.content.ContextWrapper;
import android.view.View;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** Version-pinned reader-only override of the native learned-button eligibility check. */
public final class PhraseModule implements IXposedHookLoadPackage {
    private static final String PKG = "com.kursx.smartbook";
    private static final String READER = PKG + ".reader.ReaderActivity";
    private static final String DEX_HASH = "d8fc523b4a6257822c75c8fa86c2947c6dc216e313b3cdc09fe61e4a70e9e0c3";
    private static final String EXTRA = "smartbookphrase.previousScope";
    private final ThreadLocal<String> active = new ThreadLocal<>();

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!PKG.equals(lp.packageName) || !PKG.equals(lp.processName)) return;
        XC_MethodHook.Unhook predicateHook = null;
        try {
            if (lp.appInfo == null || !matchesDex(lp.appInfo.sourceDir)) {
                log("Unsupported APK fingerprint; no hooks installed"); return;
            }
            ClassLoader loader = lp.classLoader;
            Class<?> binderClass = Class.forName("n75", false, loader);
            Class<?> itemClass = Class.forName("o75", false, loader);
            Class<?> predicateClass = Class.forName("jmb", false, loader);
            Class<?> readerClass = Class.forName(READER, false, loader);
            final Field selected = itemClass.getDeclaredField("transient");
            selected.setAccessible(true);
            final Field itemView = findField(binderClass, "itemView");
            Method bind = binderClass.getDeclaredMethod("transient", itemClass);
            Method predicate = predicateClass.getDeclaredMethod("transient", String.class);
            if (selected.getType() != String.class || !View.class.isAssignableFrom(itemView.getType()) ||
                    bind.getReturnType() != void.class || predicate.getReturnType() != boolean.class ||
                    !Modifier.isStatic(predicate.getModifiers())) {
                log("Unexpected hook signatures; no hooks installed"); return;
            }
            predicateHook = XposedBridge.hookMethod(predicate, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    String target = active.get();
                    if (target != null && target.equals(p.args[0]) && !p.hasThrowable()
                            && Boolean.FALSE.equals(p.getResult())) p.setResult(true);
                }
            });
            XposedBridge.hookMethod(bind, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    p.setObjectExtra(EXTRA, active.get());
                    active.remove();
                    try {
                        if (p.args[0] == null) return;
                        View view = (View) itemView.get(p.thisObject);
                        if (view == null || !isReader(view.getContext(), readerClass)) return;
                        String text = (String) selected.get(p.args[0]);
                        if (PhrasePolicy.isPhrase(text)) active.set(text);
                    } catch (Throwable t) {
                        active.remove();
                        log("Reader binding not modified: " + t.getClass().getSimpleName());
                    }
                }
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    String previous = (String) p.getObjectExtra(EXTRA);
                    if (previous == null) active.remove(); else active.set(previous);
                }
            });
            log("Alpha 1 hooks installed (Smart Book 3.6 / 1804)");
        } catch (Throwable t) {
            if (predicateHook != null) predicateHook.unhook();
            log("Hook installation failed: " + t);
        }
    }

    private static Field findField(Class<?> c, String name) throws NoSuchFieldException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try { Field f = k.getDeclaredField(name); f.setAccessible(true); return f; }
            catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(name);
    }

    private static boolean isReader(Context context, Class<?> readerClass) {
        for (int i = 0; context != null && i < 32; i++) {
            if (readerClass.isInstance(context)) return true;
            if (!(context instanceof ContextWrapper)) break;
            Context next = ((ContextWrapper) context).getBaseContext();
            if (next == context) break;
            context = next;
        }
        return false;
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

    private static void log(String message) { XposedBridge.log("[SmartBookPhrase] " + message); }
}
