package io.github.Dragon813.sesame.bridge;

import android.app.Application;
import android.app.Service;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.Dragon813.sesame.dingtalk.DdHostEntry;
import io.github.Dragon813.sesame.hook.ApplicationHook;
import io.github.Dragon813.sesame.util.ClassUtil;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** API 102 的唯一入口。只在首个宿主包的最终 ClassLoader 就绪后安装。 */
public final class SesameEntry extends XposedModule {
    private String process;
    private volatile ClassLoader loader;
    private boolean ding;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        if (param.isSystemServer()) return;
        process = param.getProcessName();
        Callbacks.bind(this);
    }

    private static boolean allowed(String pkg, String name) {
        if (name == null) return false;
        if (DdHostEntry.PACKAGE_NAME.equals(pkg)) return pkg.equals(name);
        return ClassUtil.PACKAGE_NAME.equals(pkg) && (name.equals(pkg) || name.startsWith(pkg + ":"));
    }

    @Override
    public synchronized void onPackageReady(PackageReadyParam param) {
        if (loader != null || !param.isFirstPackage() || !allowed(param.getPackageName(), process)) return;
        install(param.getPackageName(), param.getClassLoader(), null, null, 0);
    }

    private void install(String pkg, ClassLoader host, Context app, Service service, long next) {
        ding = DdHostEntry.PACKAGE_NAME.equals(pkg);
        if (ding) {
            DdHostEntry.install(host, app);
        } else {
            new ApplicationHook().install(host, process, (Application) app, service, next);
        }
        loader = host;
    }

    @Override
    public boolean onHotReloading(HotReloadingParam param) {
        if (loader == null || Lifetime.isRetired()) return false;
        return onMain(true, () -> {
            // 只传递宿主对象和系统类型，不跨代保存模块实例、任务或回调。
            Context app = ding ? DdHostEntry.currentContext() : ApplicationHook.currentApplication();
            if (app == null || !allowed(app.getPackageName(), process)) return false;
            Map<String, Object> state = new HashMap<>();
            state.put("schema", 1);
            state.put("app", app);
            state.put("loader", loader);
            if (!ding) {
                state.put("service", ApplicationHook.currentService());
                state.put("next", ApplicationHook.nextExecution());
            }
            param.setSavedInstanceState(state);
            if (!Lifetime.freezeIfIdle(() ->
                    ding ? DdHostEntry.canReload() : ApplicationHook.canReload())) {
                Callbacks.log("Hot reload deferred: host busy");
                return false;
            }
            // 从此处起只执行清理，单个注销动作失败不能中断其余清理。
            Lifetime.runCleanup(Callbacks::retire);
            if (ding) Lifetime.runCleanup(DdHostEntry::retire);
            else Lifetime.runCleanup(ApplicationHook::retire);
            Lifetime.close();
            return true;
        });
    }

    @Override
    public void onHotReloaded(HotReloadedParam param) {
        if (param.isSystemServer()) throw new IllegalStateException("Invalid host");
        onModuleLoaded(param);
        for (XposedInterface.HookHandle handle : param.getOldHookHandles()) {
            Lifetime.runCleanup(handle::unhook);
        }
        Object saved = param.getSavedInstanceState();
        if (!(saved instanceof Map)) throw new IllegalStateException("Missing host state");
        Map<?, ?> state = (Map<?, ?>) saved;
        Context app = (Context) state.get("app");
        ClassLoader host = (ClassLoader) state.get("loader");
        if (!Integer.valueOf(1).equals(state.get("schema")) || host == null || app == null
                || !allowed(app.getPackageName(), process)) {
            throw new IllegalStateException("Invalid host state");
        }
        boolean restored = onMain(false, () -> {
            install(app.getPackageName(), host, app, (Service) state.get("service"),
                    state.get("next") instanceof Long ? (long) state.get("next") : 0);
            return true;
        });
        if (!restored) throw new IllegalStateException("Host main thread unavailable");
        Callbacks.log("Hot reload completed: " + process);
    }

    /** 未开始的请求可超时撤销，已开始的清理必须得到确定结果。 */
    private static boolean onMain(boolean mayDefer, Callable<Boolean> operation) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                return operation.call();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        Handler main = new Handler(Looper.getMainLooper());
        AtomicBoolean claimed = new AtomicBoolean();
        FutureTask<Boolean> job = new FutureTask<>(() ->
                claimed.compareAndSet(false, true) && operation.call());
        if (!main.post(job)) return false;
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    return mayDefer ? job.get(2, TimeUnit.SECONDS) : job.get();
                } catch (TimeoutException | InterruptedException e) {
                    if (e instanceof InterruptedException) interrupted = true;
                    if (mayDefer && claimed.compareAndSet(false, true)) {
                        main.removeCallbacks(job);
                        return false;
                    }
                } catch (ExecutionException e) {
                    throw new IllegalStateException("Host lifecycle failed", e.getCause());
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
