package com.doubao.subsysfix;

import java.lang.reflect.Method;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 让 com.oplus.subsys 忽略“字段缺失”类错误，而不是让整个子系统初始化崩掉。
 *
 * 原始崩溃：
 *   java.lang.NoSuchFieldError: No field OPLUS_FEATURE_QOE_DATASTALL_YOUTUBE_LIVE_LITE
 *     of type Z in class Lcom/oplus/feature/TelephonyFeature;
 *     (declaration ... appears in /system_ext/framework/oplus-subsystem-service.jar)
 *   at com.oplus.subsys.LiteFeaturePlugin.<clinit>(LiteFeaturePlugin.java:39)
 *   at com.oplus.subsys.PluginManager.loadConfigPlugin(PluginManager.java:96)
 *   at com.oplus.subsys.PluginManager.loadPlugins(PluginManager.java:20)
 *   at com.oplus.subsys.SubsystemService.makeComponents(SubsystemService.java:162)
 *
 * 处理策略（从细到粗三层隔离）：
 *   1) PluginManager#loadConfigPlugin —— 单个插件加载失败只影响它自己，其他插件照常加载。
 *   2) PluginManager#loadPlugins      —— 整表加载失败也不让异常逃逸到上层。
 *   3) SubsystemService#makeComponents —— 最后一道保险，异常不再杀进程。
 *
 * 说明：Xposed 无法给已加载的框架类“补”一个不存在的静态字段（字节码里是 sget，
 * 没有可 hook 的方法边界），所以“忽略”在运行时的准确含义是：
 * 把该缺失开关当作关闭，跳过依赖它的那个插件，而其余子系统组件继续工作。
 */
public class SubsysFixHook implements IXposedHookLoadPackage {

    private static final String TAG = "SubsysFix";
    private static final String TARGET_PKG = "com.oplus.subsys";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!TARGET_PKG.equals(lp.packageName)) return;
        if (!lp.isFirstApplication) return;

        XposedBridge.log(TAG + ": attached to " + lp.processName);

        Class<?> pluginManager = tryFind("com.oplus.subsys.PluginManager", lp.classLoader);
        if (pluginManager != null) {
            hookTolerant(pluginManager, "loadConfigPlugin");
            hookTolerant(pluginManager, "loadPlugins");
        }

        Class<?> service = tryFind("com.oplus.subsys.SubsystemService", lp.classLoader);
        if (service != null) {
            hookTolerant(service, "makeComponents");
        }
    }

    /** 用“执行原方法 + 捕获异常”代替原方法，异常一律降级为日志，不回传。 */
    private void hookTolerant(Class<?> clazz, String methodName) {
        try {
            XposedBridge.hookAllMethods(clazz, methodName, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Method m = (Method) param.method;
                    try {
                        param.setResult(XposedBridge.invokeOriginalMethod(m, param.thisObject, param.args));
                    } catch (Throwable t) {
                        Throwable root = rootCause(t);
                        String where = clazz.getSimpleName() + "#" + methodName;
                        if (isSymbolMissing(root)) {
                            XposedBridge.log(TAG + ": 忽略缺失符号 @ " + where
                                    + " -> " + describe(root));
                        } else {
                            XposedBridge.log(TAG + ": 意外异常已拦截 @ " + where + " -> " + root);
                        }
                        param.setResult(null); // 视为“没有这个可选插件/组件”
                    }
                }
            });
            XposedBridge.log(TAG + ": hooked " + clazz.getSimpleName() + "#" + methodName);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook " + methodName + " failed: " + t);
        }
    }

    /** 字段 / 方法 / 类缺失，或静态初始化失败，都属于“版本不同步”这一类可忽略错误。 */
    private static boolean isSymbolMissing(Throwable t) {
        return t instanceof NoSuchFieldError
                || t instanceof NoSuchMethodError
                || t instanceof NoClassDefFoundError;
    }

    private static Throwable rootCause(Throwable t) {
        Throwable cur = t;
        for (int i = 0; i < 8 && cur.getCause() != null; i++) {
            cur = cur.getCause();
        }
        return cur;
    }

    /** 把 "No field X of type Z in class Y" 提炼成可读日志。 */
    private static String describe(Throwable t) {
        String msg = t.getMessage();
        if (t instanceof NoSuchFieldError && msg != null) {
            return "缺失字段: " + msg;
        }
        return t.getClass().getSimpleName() + (msg == null ? "" : ": " + msg);
    }

    private static Class<?> tryFind(String name, ClassLoader cl) {
        try {
            return XposedHelpers.findClass(name, cl);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": class not found -> " + name);
            return null;
        }
    }
}
