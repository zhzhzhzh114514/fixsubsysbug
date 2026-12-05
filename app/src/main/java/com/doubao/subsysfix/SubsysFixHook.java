package com.doubao.subsysfix;

import java.lang.reflect.Method;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 针对 com.oplus.subsys 启动崩溃循环的遮盖式修复。
 *
 * 崩溃：
 *   java.lang.NoSuchFieldError: No field OPLUS_FEATURE_QOE_DATASTALL_YOUTUBE_LIVE_LITE
 *     of type Z in class Lcom/oplus/feature/TelephonyFeature;
 *   at com.oplus.subsys.LiteFeaturePlugin.<clinit>(LiteFeaturePlugin.java:39)
 *   at com.oplus.subsys.PluginManager.loadConfigPlugin(PluginManager.java:96)
 *   at com.oplus.subsys.PluginManager.loadPlugins(PluginManager.java:20)
 *   at com.oplus.subsys.SubsystemService.makeComponents(SubsystemService.java:162)
 */
public class SubsysFixHook implements IXposedHookLoadPackage {

    private static final String TAG = "SubsysFix";
    private static final String TARGET_PKG = "com.oplus.subsys";
    private static final String BAD_PLUGIN = "LiteFeaturePlugin";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!TARGET_PKG.equals(lp.packageName)) return;
        if (!lp.isFirstApplication) return;

        XposedBridge.log(TAG + ": attached to " + lp.processName);

        hookSkipBadPlugin(lp);
        hookSwallowInitFailure(lp);
    }

    /** 方案 A：不构造 LiteFeaturePlugin，静态初始化就不会执行，异常也就不会抛。 */
    private void hookSkipBadPlugin(XC_LoadPackage.LoadPackageParam lp) {
        try {
            Class<?> pluginManager = XposedHelpers.findClass(
                    "com.oplus.subsys.PluginManager", lp.classLoader);

            XposedBridge.hookAllMethods(pluginManager, "loadConfigPlugin", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    String cls = classNameOf(param.args);
                    if (cls != null && cls.endsWith(BAD_PLUGIN)) {
                        XposedBridge.log(TAG + ": skip bad plugin -> " + cls);
                        param.setResult(null);
                    }
                }
            });
            XposedBridge.log(TAG + ": hook loadConfigPlugin OK");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook loadConfigPlugin failed: " + t);
        }
    }

    /** 方案 B：兜底，初始化过程中的任何异常都不再杀进程。 */
    private void hookSwallowInitFailure(XC_LoadPackage.LoadPackageParam lp) {
        try {
            Class<?> service = XposedHelpers.findClass(
                    "com.oplus.subsys.SubsystemService", lp.classLoader);

            XposedBridge.hookAllMethods(service, "makeComponents", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(XposedBridge.invokeOriginalMethod(
                                (Method) param.method, param.thisObject, param.args));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + ": makeComponents threw, swallowed: " + t);
                        param.setResult(null);
                    }
                }
            });
            XposedBridge.log(TAG + ": hook makeComponents OK");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook makeComponents failed: " + t);
        }
    }

    private static String classNameOf(Object[] args) {
        if (args == null) return null;
        for (Object a : args) {
            if (a instanceof Class) return ((Class<?>) a).getName();
            if (a instanceof String) return (String) a;
        }
        return null;
    }
}
