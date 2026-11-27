package io.github.Dragon813.sesame.xposed.service;

import android.os.IBinder;
import android.util.Log;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import io.github.libxposed.service.IXposedService;

/**
 * 承接框架下发的服务 Binder 并缓存，供界面层按需取用。
 *
 * <p>Binder 由框架在模块 App 进程启动时推送（可能早于 Activity 创建），因此这里做成
 * 纯静态缓存，不持有任何 Activity 引用，避免内存泄漏。</p>
 */
public final class XposedServiceBridge {

    private static final String TAG = "XposedServiceBridge";

    private static final Object LOCK = new Object();

    private static final List<XposedServiceClient> SERVICES = new ArrayList<>();

    private XposedServiceBridge() {
    }

    /**
     * 由 {@link XposedServiceProvider} 在收到框架回调时调用。
     */
    static void onBinderReceived(IBinder binder) {
        if (binder == null) {
            return;
        }
        IXposedService remote = IXposedService.Stub.asInterface(binder);
        if (remote == null) {
            Log.w(TAG, "invalid IXposedService binder");
            return;
        }
        synchronized (LOCK) {
            for (XposedServiceClient existing : SERVICES) {
                if (existing.asBinder() == binder) {
                    // 同一框架重复下发，忽略
                    return;
                }
            }
            XposedServiceClient client = new XposedServiceClient(remote);
            SERVICES.add(client);
            // 先入表再监听死亡：linkToDeath 在 Binder 已死亡时可能同步回调 binderDied
            client.linkDeath();
            Log.i(TAG, "Xposed service connected: " + SERVICES.size());
        }
    }

    static void onServiceDied(XposedServiceClient client) {
        synchronized (LOCK) {
            SERVICES.remove(client);
        }
        Log.i(TAG, "Xposed service died: " + client);
    }

    /**
     * 取一个当前可用的服务；未安装 LSPosed、模块未启用或版本过低时返回 null。
     */
    public static XposedServiceClient getService() {
        synchronized (LOCK) {
            Iterator<XposedServiceClient> iterator = SERVICES.iterator();
            while (iterator.hasNext()) {
                XposedServiceClient client = iterator.next();
                if (client.isAlive()) {
                    return client;
                }
                iterator.remove();
            }
        }
        return null;
    }

    /**
     * 是否已连上框架服务（不代表框架支持热重载，能力需看 {@link XposedServiceClient#getApiVersion()}）。
     */
    public static boolean isConnected() {
        return getService() != null;
    }
}
