package io.github.Dragon813.sesame.bridge;

import android.util.Log;

import java.lang.reflect.Executable;
import java.lang.reflect.Member;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

import io.github.Dragon813.sesame.bridge.Interceptor.MethodHookParam;
import io.github.Dragon813.sesame.bridge.Interceptor.Unhook;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.HookHandle;

/** 一个模块类加载器只服务于一代代码。所有注册都由这一代统一回收。 */
public final class Callbacks {
    private static final String TAG = "Sesame";
    private static final Set<HookHandle> handles =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private static volatile XposedInterface framework;
    private static volatile boolean retired;

    private Callbacks() {
    }

    public static void bind(XposedInterface api) {
        Objects.requireNonNull(api);
        synchronized (handles) {
            if (retired || (framework != null && framework != api)) {
                throw new IllegalStateException("Cannot rebind this module generation");
            }
            framework = api;
        }
    }

    /** 先关闭入口再卸载。调用框架时不持锁，避免和正在执行的回调互相等待。 */
    public static void retire() {
        HookHandle[] snapshot;
        synchronized (handles) {
            if (retired) return;
            retired = true;
            snapshot = handles.toArray(new HookHandle[0]);
            handles.clear();
        }
        for (HookHandle handle : snapshot) {
            release(handle);
        }
        framework = null;
    }

    private static void release(HookHandle handle) {
        try {
            handle.unhook();
        } catch (Throwable failure) {
            // 单次失败不能中断其余卸载，新代仍可从 getOldHookHandles() 清理。
            log(failure);
        }
    }

    public static Unhook hookMethod(Member member, Interceptor callback) {
        if (!(member instanceof Executable) || Modifier.isAbstract(member.getModifiers())) {
            throw new IllegalArgumentException("Expected a concrete method or constructor");
        }
        Objects.requireNonNull(callback);
        XposedInterface api = framework;
        if (api == null || retired) {
            throw new IllegalStateException("No active module generation");
        }
        HookHandle handle = api.hook((Executable) member)
                .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                .intercept(chain -> dispatch(chain, callback));
        synchronized (handles) {
            if (!retired) {
                handles.add(handle);
                return () -> {
                    synchronized (handles) {
                        if (!handles.remove(handle)) return;
                    }
                    release(handle);
                };
            }
        }
        // 框架完成注册时可能已错过旧代的卸载快照。
        release(handle);
        throw new IllegalStateException("Module retired during registration");
    }

    public static Set<Unhook> hookAllMethods(Class<?> owner, String name, Interceptor callback) {
        return hookAll(owner.getDeclaredMethods(), Objects.requireNonNull(name), callback);
    }

    public static Set<Unhook> hookAllConstructors(Class<?> owner, Interceptor callback) {
        return hookAll(owner.getDeclaredConstructors(), null, callback);
    }

    private static Set<Unhook> hookAll(Executable[] targets, String name, Interceptor callback) {
        Set<Unhook> added = new LinkedHashSet<>();
        try {
            for (Executable target : targets) {
                if (Modifier.isAbstract(target.getModifiers())) continue;
                if (name == null || name.equals(target.getName())) {
                    added.add(hookMethod(target, callback));
                }
            }
            return added;
        } catch (RuntimeException | Error failure) {
            for (Unhook handle : added) handle.unhook();
            throw failure;
        }
    }

    public static Unhook findAndHookMethod(String owner, ClassLoader loader, String name,
                                           Object... signature) {
        return findAndHookMethod(Members.findClass(owner, loader), name, signature);
    }

    public static Unhook findAndHookMethod(Class<?> owner, String name, Object... signature) {
        int last = signature.length - 1;
        if (last < 0 || !(signature[last] instanceof Interceptor)) {
            throw new IllegalArgumentException("Last argument must be an interceptor");
        }
        Object[] types = Arrays.copyOf(signature, last);
        return hookMethod(Members.findMethodExact(owner, name, types), (Interceptor) signature[last]);
    }

    private static MethodHookParam frame(Chain chain) {
        return new MethodHookParam(chain.getExecutable(), chain.getThisObject(), chain.getArgs().toArray());
    }

    /** 仅隔离模块回调异常。下游调用至多执行一次，保留其原始异常和构造方法的接收者。 */
    private static Object dispatch(Chain chain, Interceptor callback) throws Throwable {
        if (retired) return chain.proceed();
        MethodHookParam param = frame(chain);
        try {
            callback.beforeHookedMethod(param);
        } catch (Throwable failure) {
            log(failure);
            param = frame(chain);
        }

        if (!param.isCompleted()) {
            try {
                param.setResult(chain.proceed(param.args));
            } catch (Throwable failure) {
                param.setThrowable(failure);
            }
        }

        Object result = param.getResult();
        Throwable error = param.getThrowable();
        if (!retired) {
            try {
                callback.afterHookedMethod(param);
                result = param.getResult();
                error = param.getThrowable();
            } catch (Throwable failure) {
                // 后置回调失败时保留进入它之前的结果或异常。
                log(failure);
            }
        }
        if (error != null) throw error;
        return result;
    }

    public static void log(String message) {
        log(message, null);
    }

    public static void log(Throwable failure) {
        log("Module callback failed", failure);
    }

    private static void log(String message, Throwable failure) {
        XposedInterface api = framework;
        if (api == null) return;
        try {
            if (failure == null) api.log(Log.INFO, TAG, message);
            else api.log(Log.ERROR, TAG, message, failure);
        } catch (Throwable ignored) {
            // 热重载期间框架可能已分离，日志失败不影响调用链。
        }
    }
}
