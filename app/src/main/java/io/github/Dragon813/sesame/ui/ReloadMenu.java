package io.github.Dragon813.sesame.ui;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import io.github.Dragon813.sesame.R;
import io.github.Dragon813.sesame.dingtalk.DdHostEntry;
import io.github.Dragon813.sesame.util.ClassUtil;
import io.github.libxposed.service.HookedTarget;
import io.github.libxposed.service.HotReloadResult;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/** 模块管理界面的手动重载入口，所有框架 IPC 均在后台线程执行。 */
final class ReloadMenu {
    private static final Executor IPC = Executors.newSingleThreadExecutor();

    // 官方 Helper 缓存了监听器注册前送达的服务。进程内注册一次，不引用任何 Activity。
    private static final class Connection implements XposedServiceHelper.OnServiceListener {
        static final AtomicReference<XposedService> service = new AtomicReference<>();

        static {
            XposedServiceHelper.registerListener(new Connection());
        }

        @Override public void onServiceBind(XposedService bound) {
            service.set(bound);
        }

        @Override public void onServiceDied(XposedService dead) {
            service.compareAndSet(dead, null);
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final WeakReference<Activity> owner;
    private WeakReference<AlertDialog> popup = new WeakReference<>(null);
    private volatile int generation;
    private boolean waiting;

    ReloadMenu(Activity activity) {
        owner = new WeakReference<>(activity);
    }

    void close() {
        generation++;
        waiting = false;
        main.removeCallbacksAndMessages(null);
        AlertDialog dialog = popup.get();
        if (dialog != null) dialog.dismiss();
        popup.clear();
    }

    void open() {
        if (waiting) return;
        int id = begin();
        IPC.execute(() -> {
            try {
                XposedService service = Connection.service.get();
                if (service == null) {
                    message(id, R.string.reload_service);
                } else if (service.getApiVersion() < XposedService.API_102) {
                    message(id, R.string.reload_old_api);
                } else {
                    List<HookedTarget> targets = new ArrayList<>();
                    for (HookedTarget target : service.getRunningTargets()) {
                        String name = target.getProcessName();
                        if (ClassUtil.PACKAGE_NAME.equals(name) || name.startsWith(ClassUtil.PACKAGE_NAME + ":")
                                || DdHostEntry.PACKAGE_NAME.equals(name)) {
                            targets.add(target);
                        }
                    }
                    if (targets.isEmpty()) message(id, R.string.reload_no_targets);
                    else main.post(() -> {
                        Activity activity = finish(id);
                        if (activity != null) choose(activity, service, targets);
                    });
                }
            } catch (RuntimeException e) {
                message(id, R.string.reload_error);
            }
        });
    }

    private void choose(Activity activity, XposedService service, List<HookedTarget> targets) {
        String[] labels = new String[targets.size()];
        for (int i = 0; i < labels.length; i++) {
            HookedTarget t = targets.get(i);
            int state;
            switch (t.getState()) {
                case STALE: state = R.string.reload_stale; break;
                case RELOADING: state = R.string.reload_in_progress; break;
                case FAILED: state = R.string.reload_last_failed; break;
                default: state = R.string.reload_current;
            }
            labels[i] = activity.getString(R.string.reload_item, t.getProcessName(), t.getPid(), activity.getString(state));
        }
        popup = new WeakReference<>(new AlertDialog.Builder(activity)
                .setTitle(R.string.reload_pick)
                .setItems(labels, (dialog, index) -> {
                    HookedTarget target = targets.get(index);
                    if (target.getState() == HookedTarget.State.RELOADING) {
                        Toast.makeText(activity, R.string.reload_in_progress, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    popup = new WeakReference<>(new AlertDialog.Builder(activity)
                            .setTitle(R.string.reload_module)
                            .setMessage(activity.getString(R.string.reload_confirm, target.getProcessName(), target.getPid()))
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.reload_send, (d, which) -> reload(service, target))
                            .show());
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show());
    }

    private void reload(XposedService service, HookedTarget target) {
        if (waiting) return;
        Activity activity = owner.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        Toast.makeText(activity, R.string.reload_waiting, Toast.LENGTH_SHORT).show();
        int id = begin();
        IPC.execute(() -> {
            if (id != generation) return;
            try {
                // 保留框架给出的原始目标句柄，不用进程名或 PID 重建，也不跨服务重用。
                if (Connection.service.get() != service) {
                    message(id, R.string.reload_service);
                    return;
                }
                service.hotReloadModule(target, null, (ignored, result) -> report(id, result));
            } catch (RuntimeException e) {
                message(id, R.string.reload_error);
            }
        });
    }

    private void report(int id, HotReloadResult result) {
        switch (result.status()) {
            case SUCCEEDED: message(id, R.string.reload_success); break;
            case UNSUPPORTED: message(id, R.string.reload_unsupported); break;
            case PROCESS_DIED: message(id, R.string.reload_died); break;
            case IN_PROGRESS: message(id, R.string.reload_in_progress); break;
            case FAILED:
                if (result.message() == null) message(id, R.string.reload_refused);
                else message(id, R.string.reload_failed, result.message());
                break;
            default: message(id, R.string.reload_error);
        }
    }

    private int begin() {
        waiting = true;
        int id = ++generation;
        main.postDelayed(() -> message(id, R.string.reload_timeout), 20000);
        return id;
    }

    // 请求超时、界面停止或 Binder 回调重复到达时，都不能把旧结果显示到下一次请求。
    private Activity finish(int id) {
        if (generation != id || !waiting) return null;
        waiting = false;
        main.removeCallbacksAndMessages(null);
        Activity activity = owner.get();
        return activity == null || activity.isFinishing() || activity.isDestroyed() ? null : activity;
    }

    private void message(int id, int resId, Object... args) {
        main.post(() -> {
            Activity activity = finish(id);
            if (activity != null) {
                Toast.makeText(activity, activity.getString(resId, args), Toast.LENGTH_LONG).show();
            }
        });
    }
}
