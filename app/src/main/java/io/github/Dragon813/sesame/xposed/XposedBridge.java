package io.github.Dragon813.sesame.xposed;

import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import io.github.libxposed.api.XposedInterface;

/**
 * API 102 兼容层：等价于传统 Xposed 的 {@code XposedBridge} 静态入口。
 *
 * <p>框架接口 {@link XposedInterface} 由模块入口在 {@code onModuleLoaded} 阶段注入，
 * 之后所有 hook / 日志调用都转发到 API 102 实现。</p>
 */
public final class XposedBridge {

    /** Xposed 日志标签。 */
    public static final String TAG = "Sesame";

    private static volatile XposedInterface sFramework;
    private static volatile ClassLoader sHostClassLoader;

    /**
     * 本代模块装上的全部 hook。热重载时旧一代的句柄由框架通过
     * {@code HotReloadedParam#getOldHookHandles()} 提供，这里额外记录一份，
     * 用于模块主动退出（{@link #unhookAll()}）等场景。
     */
    private static final Set<XC_MethodHook.Unhook> sHooks =
            Collections.synchronizedSet(new LinkedHashSet<XC_MethodHook.Unhook>());

    private XposedBridge() {
    }

    /**
     * 由模块入口调用，注入框架接口。只允许注入一次。
     */
    public static void attachFramework(XposedInterface framework) {
        if (framework == null) {
            throw new IllegalArgumentException("framework == null");
        }
        if (sFramework != null && sFramework != framework) {
            throw new IllegalStateException("Xposed framework already attached");
        }
        sFramework = framework;
    }

    /**
     * 热重载：新一代入口重新绑定框架接口。
     *
     * <p>正常情况下新一代由新的 ClassLoader 加载，静态字段本来就是空的；但如果框架实现复用了
     * ClassLoader，这里也能覆盖旧引用。旧一代的 hook 句柄由框架统一回收，所以只清理本地记录。</p>
     */
    public static void rebindForHotReload(XposedInterface framework) {
        if (framework == null) {
            throw new IllegalArgumentException("framework == null");
        }
        sFramework = framework;
        synchronized (sHooks) {
            sHooks.clear();
        }
    }

    /**
     * 获取已注入的框架接口。
     */
    public static XposedInterface framework() {
        XposedInterface framework = sFramework;
        if (framework == null) {
            throw new IllegalStateException("Xposed framework not attached");
        }
        return framework;
    }

    /**
     * 记录被注入宿主的 ClassLoader，供 {@link XposedHelpers#findClass(String, ClassLoader)}
     * 在未显式传入 ClassLoader 时兜底使用。
     */
    public static void setHostClassLoader(ClassLoader classLoader) {
        sHostClassLoader = classLoader;
    }

    public static ClassLoader getHostClassLoader() {
        return sHostClassLoader;
    }

    /**
     * Hook 单个方法或构造函数。
     */
    public static XC_MethodHook.Unhook hookMethod(Member method, XC_MethodHook callback) {
        if (method == null || callback == null) {
            throw new IllegalArgumentException("method and callback must not be null");
        }
        XposedInterface api = framework();
        XposedInterface.HookBuilder builder;
        if (method instanceof Method) {
            builder = api.hook((Method) method);
        } else if (method instanceof Constructor) {
            builder = api.hook((Constructor<?>) method);
        } else {
            throw new IllegalArgumentException("Only methods and constructors can be hooked: " + method);
        }
        final XC_MethodHook.Unhook[] holder = new XC_MethodHook.Unhook[1];
        holder[0] = new XC_MethodHook.Unhook(builder.intercept(callback.toHooker()),
                () -> sHooks.remove(holder[0]));
        sHooks.add(holder[0]);
        return holder[0];
    }

    /**
     * 卸载本代模块登记过的全部 hook。热重载走框架的旧句柄列表，这里用于
     * {@code detach()} 或模块自行收尾。
     */
    public static void unhookAll() {
        XC_MethodHook.Unhook[] snapshot;
        synchronized (sHooks) {
            snapshot = sHooks.toArray(new XC_MethodHook.Unhook[0]);
        }
        for (XC_MethodHook.Unhook unhook : snapshot) {
            try {
                unhook.unhook();
            } catch (Throwable t) {
                log(t);
            }
        }
        sHooks.clear();
    }

    /**
     * Hook 目标类中所有同名方法。
     */
    public static Set<XC_MethodHook.Unhook> hookAllMethods(Class<?> clazz, String methodName, XC_MethodHook callback) {
        Set<XC_MethodHook.Unhook> unhooks = new LinkedHashSet<>();
        for (Method method : clazz.getDeclaredMethods()) {
            if (!method.getName().equals(methodName)) {
                continue;
            }
            try {
                unhooks.add(hookMethod(method, callback));
            } catch (Throwable t) {
                log(t);
            }
        }
        return unhooks;
    }

    /**
     * Hook 目标类中所有方法。
     */
    public static Set<XC_MethodHook.Unhook> hookAllMethods(Class<?> clazz, XC_MethodHook callback) {
        Set<XC_MethodHook.Unhook> unhooks = new LinkedHashSet<>();
        for (Method method : clazz.getDeclaredMethods()) {
            try {
                unhooks.add(hookMethod(method, callback));
            } catch (Throwable t) {
                log(t);
            }
        }
        return unhooks;
    }

    /**
     * Hook 目标类中所有构造函数。
     */
    public static Set<XC_MethodHook.Unhook> hookAllConstructors(Class<?> clazz, XC_MethodHook callback) {
        Set<XC_MethodHook.Unhook> unhooks = new LinkedHashSet<>();
        for (Constructor<?> constructor : clazz.getDeclaredConstructors()) {
            try {
                unhooks.add(hookMethod(constructor, callback));
            } catch (Throwable t) {
                log(t);
            }
        }
        return unhooks;
    }

    public static void log(String text) {
        log(Log.INFO, text);
    }

    public static void log(int priority, String text) {
        String message = text == null ? "null" : text;
        try {
            framework().log(priority, TAG, message);
        } catch (Throwable ignored) {
            Log.println(priority, TAG, message);
        }
    }

    public static void log(Throwable throwable) {
        if (throwable == null) {
            return;
        }
        log(Log.ERROR, Log.getStackTraceString(throwable));
    }
}
