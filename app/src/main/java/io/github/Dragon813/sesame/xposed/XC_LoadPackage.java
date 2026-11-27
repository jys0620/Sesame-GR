package io.github.Dragon813.sesame.xposed;

import android.content.pm.ApplicationInfo;

/**
 * API 102 兼容层：等价于传统 Xposed 的 {@code XC_LoadPackage}。
 *
 * <p>现代 API 通过 {@code XposedModule#onModuleLoaded} / {@code onPackageLoaded}
 * 回调下发进程与包信息，这里用一个字段容器承接，保证既有业务代码不需要改写法。</p>
 */
public final class XC_LoadPackage {

    private XC_LoadPackage() {
    }

    /**
     * 与旧版 Xposed 的 LoadPackageParam 字段对齐（packageName / processName / classLoader / appInfo）。
     */
    public static class LoadPackageParam {
        public String packageName;
        public String processName;
        public ClassLoader classLoader;
        public ApplicationInfo appInfo;
        public boolean isFirstApplication;
    }
}
