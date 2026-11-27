package io.github.Dragon813.sesame.xposed.service;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.util.Log;

import io.github.libxposed.service.IXposedService;

/**
 * 接收框架下发服务 Binder 的入口。
 *
 * <p>LSPosed 2.1.0+ 在模块 App 进程启动时会向
 * {@code content://<applicationId>.XposedService} 发起 {@code SendBinder} 调用，
 * 把框架侧的 {@link IXposedService} 传进来。这里的实现与官方
 * {@code io.github.libxposed.service.XposedProvider} 等价。</p>
 */
public final class XposedServiceProvider extends ContentProvider {

    private static final String TAG = "SesameXposedProvider";

    private static final String KEY_BINDER = "binder";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!IXposedService.SEND_BINDER.equals(method) || extras == null) {
            return null;
        }
        IBinder binder = extras.getBinder(KEY_BINDER);
        if (binder == null) {
            return null;
        }
        Log.i(TAG, "received Xposed service binder, callerUid=" + Binder.getCallingUid());
        XposedServiceBridge.onBinderReceived(binder);
        return new Bundle();
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
