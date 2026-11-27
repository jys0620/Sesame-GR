package io.github.Dragon813.sesame.ui;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.Context;
import android.os.Build;

import androidx.appcompat.app.AlertDialog;

import java.util.List;

import io.github.Dragon813.sesame.R;
import io.github.Dragon813.sesame.util.Log;
import io.github.Dragon813.sesame.util.ToastUtil;
import io.github.Dragon813.sesame.xposed.service.XposedServiceBridge;
import io.github.Dragon813.sesame.xposed.service.XposedServiceClient;
import io.github.libxposed.service.HookedProcess;
import io.github.libxposed.service.IXposedService;

/**
 * 模块 App 内的热重载入口。
 *
 * <p>通过 LSPosed 服务 API 102 查询正在被 Hook 的支付宝进程，选择一个后请求框架
 * 换用新安装的模块代码。整个流程只依赖 {@code content://<包名>.XposedService}
 * 下发的 Binder，不需要额外的权限。</p>
 */
public final class HotReloadDialog {

    private static final String TAG = "HotReload";

    private HotReloadDialog() {
    }

    public static void show(final Activity activity) {
        final XposedServiceClient service = XposedServiceBridge.getService();
        if (service == null) {
            ToastUtil.show(activity, R.string.hot_reload_no_service);
            return;
        }
        new Thread(() -> {
            final int apiVersion;
            final List<HookedProcess> targets;
            try {
                apiVersion = service.getApiVersion();
                if (apiVersion < IXposedService.API_102) {
                    toast(activity, activity.getString(R.string.hot_reload_unsupported_api, apiVersion));
                    return;
                }
                targets = service.getRunningTargets();
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
                toast(activity, activity.getString(R.string.hot_reload_error));
                return;
            }
            if (targets == null || targets.isEmpty()) {
                toast(activity, activity.getString(R.string.hot_reload_no_target));
                return;
            }
            activity.runOnUiThread(() -> showTargetList(activity, service, targets));
        }, "Sesame-HotReload-Query").start();
    }

    private static void showTargetList(final Activity activity, final XposedServiceClient service,
                                       final List<HookedProcess> targets) {
        if (isFinished(activity)) {
            return;
        }
        String[] items = new String[targets.size()];
        for (int i = 0; i < items.length; i++) {
            items[i] = describe(activity, targets.get(i));
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.hot_reload)
                .setItems(items, (dialog, which) -> confirm(activity, service, targets.get(which)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void confirm(final Activity activity, final XposedServiceClient service,
                                final HookedProcess target) {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.hot_reload)
                .setMessage(activity.getString(R.string.hot_reload_confirm, target.processName))
                .setPositiveButton(android.R.string.ok, (dialog, which) -> reload(activity, service, target))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void reload(final Activity activity, final XposedServiceClient service,
                               final HookedProcess target) {
        final ProgressDialog progress = new ProgressDialog(activity);
        progress.setMessage(activity.getString(R.string.hot_reloading));
        progress.setCancelable(false);
        progress.show();
        try {
            service.hotReloadModule(target.targetId, (status, message) -> activity.runOnUiThread(() -> {
                dismissQuietly(progress);
                if (isFinished(activity)) {
                    return;
                }
                ToastUtil.show(activity, describeResult(activity, status, message));
            }));
        } catch (Throwable t) {
            dismissQuietly(progress);
            Log.printStackTrace(TAG, t);
            ToastUtil.show(activity, R.string.hot_reload_error);
        }
    }

    private static String describe(Context context, HookedProcess target) {
        String state;
        switch (target.state) {
            case HookedProcess.TARGET_STATE_STALE:
                state = context.getString(R.string.hot_reload_state_stale);
                break;
            case HookedProcess.TARGET_STATE_RELOADING:
                state = context.getString(R.string.hot_reload_state_reloading);
                break;
            case HookedProcess.TARGET_STATE_FAILED:
                state = context.getString(R.string.hot_reload_state_failed);
                break;
            case HookedProcess.TARGET_STATE_UP_TO_DATE:
            default:
                state = context.getString(R.string.hot_reload_state_up_to_date);
                break;
        }
        return target.processName + "  (pid " + target.pid + ")  " + state;
    }

    private static String describeResult(Context context, int status, String message) {
        switch (status) {
            case IXposedService.HOT_RELOAD_SUCCEEDED:
                return context.getString(R.string.hot_reload_succeeded);
            case IXposedService.HOT_RELOAD_FAILED:
                if (message == null || message.isEmpty()) {
                    // message 为空代表旧模块在 onHotReloading 里返回了 false
                    return context.getString(R.string.hot_reload_refused);
                }
                return context.getString(R.string.hot_reload_failed_msg, message);
            case IXposedService.HOT_RELOAD_UNSUPPORTED:
                return context.getString(R.string.hot_reload_unsupported);
            case IXposedService.HOT_RELOAD_IN_PROGRESS:
                return context.getString(R.string.hot_reload_in_progress);
            case IXposedService.HOT_RELOAD_PROCESS_DIED:
                return context.getString(R.string.hot_reload_process_died);
            default:
                return context.getString(R.string.hot_reload_error);
        }
    }

    private static void dismissQuietly(ProgressDialog progress) {
        try {
            if (progress.isShowing()) {
                progress.dismiss();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void toast(final Activity activity, final CharSequence text) {
        activity.runOnUiThread(() -> {
            if (!isFinished(activity)) {
                ToastUtil.show(activity, text);
            }
        });
    }

    private static boolean isFinished(Activity activity) {
        if (activity.isFinishing()) {
            return true;
        }
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && activity.isDestroyed();
    }
}
