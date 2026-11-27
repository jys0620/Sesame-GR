package io.github.Dragon813.sesame.xposed.service;

import android.os.IBinder;
import android.os.RemoteException;

import java.util.List;

import io.github.libxposed.service.HookedProcess;
import io.github.libxposed.service.IHotReloadCallback;
import io.github.libxposed.service.IXposedService;

/**
 * 模块 App 侧的 LSPosed 服务客户端。
 *
 * <p>框架（LSPosed 2.1.0+）会通过 {@code <包名>.XposedService} 这个 ContentProvider
 * 把 {@link IXposedService} 的 Binder 下发给模块 App，App 拿到后即可查询正在被 Hook
 * 的进程并请求热重载。</p>
 */
public final class XposedServiceClient implements IBinder.DeathRecipient {

    /** 热重载结果回调，运行在 Binder 线程。 */
    public interface HotReloadListener {
        /**
         * @param status  {@link IXposedService#HOT_RELOAD_SUCCEEDED} 等状态码
         * @param message 诊断信息，旧模块拒绝重载时为 null
         */
        void onHotReloadResult(int status, String message);
    }

    private final IXposedService service;

    private volatile boolean dead = false;

    private volatile boolean linked = false;

    XposedServiceClient(IXposedService service) {
        this.service = service;
    }

    IBinder asBinder() {
        return service.asBinder();
    }

    public boolean isAlive() {
        if (dead) {
            return false;
        }
        try {
            return service.asBinder().pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 服务 API 版本，低于 {@link IXposedService#API_102} 时没有热重载能力。
     */
    public int getApiVersion() throws RemoteException {
        return service.getApiVersion();
    }

    public String getFrameworkName() throws RemoteException {
        return service.getFrameworkName();
    }

    public String getFrameworkVersion() throws RemoteException {
        return service.getFrameworkVersion();
    }

    /**
     * 当前被本模块 Hook 且仍在运行的进程。
     */
    public List<HookedProcess> getRunningTargets() throws RemoteException {
        return service.getRunningTargets();
    }

    /**
     * 请求热重载指定进程，结果通过 {@code listener} 异步返回。
     *
     * @param targetId {@link HookedProcess#targetId}，只能原样回传
     */
    public void hotReloadModule(long targetId, final HotReloadListener listener) throws RemoteException {
        IHotReloadCallback.Stub callback = new IHotReloadCallback.Stub() {
            @Override
            public void onHotReloadResult(int status, String message) {
                if (listener != null) {
                    listener.onHotReloadResult(status, message);
                }
            }
        };
        service.hotReloadModule(targetId, null, callback);
    }

    void linkDeath() {
        if (linked) {
            return;
        }
        try {
            service.asBinder().linkToDeath(this, 0);
            linked = true;
        } catch (RemoteException ignored) {
            // 服务已死亡，isAlive() 会返回 false
        }
    }

    @Override
    public void binderDied() {
        dead = true;
        XposedServiceBridge.onServiceDied(this);
    }
}
