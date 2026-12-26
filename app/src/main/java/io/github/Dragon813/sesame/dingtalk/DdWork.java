package io.github.Dragon813.sesame.dingtalk;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import io.github.Dragon813.sesame.bridge.Lifetime;

/**
 * 只统计当前钉钉进程一代的有限任务。先计数再投递，避免排队时被误判为空闲；
 * 常驻的日志线程和配置监听由 Lifetime 管理，不参与空闲判断。
 */
final class DdWork {
    private static int pending;
    private static boolean closed;

    private DdWork() {
    }

    static synchronized boolean freezeIfIdle() {
        if (closed || pending != 0 || DdAccountSwitchController.isSwitchPending()
                || DdAccountSwitchBridge.isSwitchPending()) {
            return false;
        }
        closed = true;
        return true;
    }

    private static synchronized boolean begin() {
        if (closed || Lifetime.isRetired()) {
            return false;
        }
        ++pending;
        return true;
    }

    private static synchronized void finish() {
        --pending;
    }

    static void tick(Runnable task) {
        if (!begin()) {
            return;
        }
        try {
            task.run();
        } finally {
            finish();
        }
    }

    /** 只用于异步队列。同步任务使用 tick，在同一线程释放计数。 */
    static void execute(Executor queue, Runnable task) {
        if (!begin()) {
            return;
        }
        try {
            queue.execute(() -> {
                try {
                    task.run();
                } finally {
                    finish();
                }
            });
        } catch (RuntimeException | Error e) {
            finish();
            throw e;
        }
    }

    static void post(Runnable task) {
        postDelayed(new Handler(Looper.getMainLooper()), task, 0);
    }

    static void postDelayed(Handler handler, Runnable task, long delay) {
        execute(command -> {
            if (!handler.postDelayed(command, delay)) {
                throw new RejectedExecutionException("Main looper is shutting down");
            }
        }, task);
    }
}
