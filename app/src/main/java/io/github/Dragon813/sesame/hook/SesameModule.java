package io.github.Dragon813.sesame.hook;

import android.content.pm.ApplicationInfo;
import android.os.Build;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import io.github.Dragon813.sesame.util.Log;
import io.github.Dragon813.sesame.xposed.XC_LoadPackage;
import io.github.Dragon813.sesame.xposed.XposedBridge;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * libxposed API 102 模块入口。
 *
 * <p>入口类由 {@code META-INF/xposed/java_init.list} 声明，框架加载后会依次回调
 * {@link #onModuleLoaded} 与包加载回调。这里只做两件事：把框架接口注入兼容层，
 * 以及把包/进程信息翻译成既有业务代码认识的 {@link XC_LoadPackage.LoadPackageParam}
 * 后交给 {@link ApplicationHook}。</p>
 *
 * <p>静态作用域由 {@code META-INF/xposed/scope.list} 限定为支付宝
 * （{@code com.eg.android.AlipayGphone}），且 {@code module.prop} 中的
 * {@code staticScope=true} 禁止用户额外勾选其他应用。</p>
 *
 * <p>热重载（API 102）：{@link #onHotReloading} 在旧代码里执行，负责释放旧一代持有的
 * 线程/接收器并把宿主对象快照交给框架；{@link #onHotReloaded} 在新代码里执行，
 * 此时框架<b>不会</b>重放 {@code onModuleLoaded} 与包回调，所以必须自己重新注入框架接口、
 * 卸载旧 hook 并重建业务 hook。</p>
 */
public class SesameModule extends XposedModule {

    private static final String TAG = "SesameModule";

    private final ApplicationHook applicationHook = new ApplicationHook();

    /** 已处理过的包名，避免 onPackageLoaded / onPackageReady 重复初始化 */
    private final Set<String> handledPackages = Collections.synchronizedSet(new HashSet<String>());

    private String processName = "";

    private boolean systemServer;

    /** 热重载时用于重建 LoadPackageParam 的宿主信息 */
    private String loadedPackageName;

    private ClassLoader loadedClassLoader;

    private ApplicationInfo loadedAppInfo;

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        // 现代 API 要求所有初始化都在 onModuleLoaded 之后进行
        XposedBridge.attachFramework(this);
        processName = param.getProcessName();
        systemServer = param.isSystemServer();
        try {
            XposedBridge.log("[Sesame] module loaded: proc=" + processName
                    + ", systemServer=" + systemServer
                    + ", api=" + getApiVersion()
                    + ", framework=" + getFrameworkName() + "(" + getFrameworkVersion() + ")");
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        handlePackage(param);
    }

    /**
     * 低版本系统上 onPackageLoaded 可能不下发，这里补一个时机更晚的回调作为兜底，
     * 内部按包名去重，重复触发不会重复 hook。
     */
    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        handlePackage(param);
    }

    /**
     * 热重载第一阶段：仍运行在旧一代代码里。
     *
     * <p>这里做两件事：</p>
     * <ol>
     *     <li>释放旧一代持有的模块资源（广播接收器、HTTP 服务、线程池、监视线程等），
     *         避免旧 ClassLoader 被线程长期持有；</li>
     *     <li>把宿主侧对象（ClassLoader / Context / Service / ApplicationInfo）放进
     *         框架的 saved state，传给新代码。这些都来自宿主而非模块 ClassLoader，
     *         不会让旧一代保持强可达。</li>
     * </ol>
     *
     * @return {@code true} 表示允许重载；返回 {@code false} 会取消本次热重载
     */
    @Override
    public boolean onHotReloading(XposedModuleInterface.HotReloadingParam param) {
        if (systemServer) {
            // 本模块的静态作用域只有支付宝，system_server 里没有需要收尾的资源
            return true;
        }
        Object[] runtime = null;
        try {
            XposedBridge.log("[Sesame] hot reloading: pkg=" + loadedPackageName
                    + ", proc=" + processName);
            runtime = applicationHook.prepareHotReload();
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
        try {
            param.setSavedInstanceState(new Object[]{
                    loadedPackageName, processName, loadedClassLoader, loadedAppInfo, runtime});
        } catch (Throwable t) {
            // saved state 不被接受时仍然允许重载，新代码会退化为按进程名/现有信息恢复
            XposedBridge.log(t);
        }
        return true;
    }

    /**
     * 热重载第二阶段：运行在新一代代码里。
     *
     * <p>框架默认实现只卸载旧 hook；这里还必须补上不会自动重放的初始化：
     * 注入框架接口、恢复进程信息、重建 {@link ApplicationHook} 的运行时状态。</p>
     */
    @Override
    public void onHotReloaded(XposedModuleInterface.HotReloadedParam param) {
        // onModuleLoaded 不会为新一代重放，兼容层的框架引用必须在这里补上
        XposedBridge.rebindForHotReload(this);

        processName = param.getProcessName();
        systemServer = param.isSystemServer();

        int unhooked = 0;
        for (XposedInterface.HookHandle handle : param.getOldHookHandles()) {
            try {
                handle.unhook();
                unhooked++;
            } catch (Throwable ignored) {
                // 已经卸载过的句柄忽略即可
            }
        }
        handledPackages.clear();

        try {
            XposedBridge.log("[Sesame] hot reloaded: proc=" + processName
                    + ", old hooks=" + unhooked);
        } catch (Throwable ignored) {
        }

        if (systemServer) {
            return;
        }
        try {
            applicationHook.applyHotReload(param.getSavedInstanceState(), processName);
        } catch (Throwable t) {
            XposedBridge.log(t);
            try {
                Log.printStackTrace(TAG, t);
            } catch (Throwable ignored) {
            }
        }
    }

    private void handlePackage(XposedModuleInterface.PackageLoadedParam param) {
        if (systemServer) {
            return;
        }
        String packageName = param.getPackageName();
        if (!handledPackages.add(packageName)) {
            return;
        }
        ClassLoader classLoader = resolveClassLoader(param);
        if (classLoader == null) {
            return;
        }

        loadedPackageName = packageName;
        loadedClassLoader = classLoader;
        try {
            loadedAppInfo = param.getApplicationInfo();
        } catch (Throwable ignored) {
            loadedAppInfo = null;
        }

        XC_LoadPackage.LoadPackageParam loadPackageParam = new XC_LoadPackage.LoadPackageParam();
        loadPackageParam.packageName = packageName;
        loadPackageParam.processName = processName == null || processName.isEmpty() ? packageName : processName;
        loadPackageParam.classLoader = classLoader;
        loadPackageParam.appInfo = loadedAppInfo;
        loadPackageParam.isFirstApplication = param.isFirstPackage();

        XposedBridge.setHostClassLoader(classLoader);

        try {
            applicationHook.handleLoadPackage(loadPackageParam);
        } catch (Throwable t) {
            XposedBridge.log(t);
            try {
                Log.printStackTrace(TAG, t);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * API 29 起可通过 {@code getDefaultClassLoader()} 拿到包自身的 ClassLoader；
     * 更低版本退化为当前线程的上下文 ClassLoader。
     */
    private static ClassLoader resolveClassLoader(XposedModuleInterface.PackageLoadedParam param) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                return param.getDefaultClassLoader();
            } catch (Throwable ignored) {
            }
        }
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader == null) {
            classLoader = SesameModule.class.getClassLoader();
        }
        return classLoader;
    }
}
