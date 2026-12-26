package io.github.Dragon813.sesame.bridge;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** 每代模块独立管理自己的线程和注销动作。模块 UI 进程也会使用本类。 */
public final class Lifetime {
    private static final Set<Thread> workers = new HashSet<>();
    private static final ArrayDeque<Runnable> cleanup = new ArrayDeque<>();
    private static volatile boolean retired;
    private static int active;

    private Lifetime() {}

    public static boolean isRetired() {
        return retired;
    }

    /** 只统计有限操作，不把等待下次轮询的常驻线程算成忙碌。 */
    public static synchronized boolean enter() {
        if (retired) return false;
        ++active;
        return true;
    }

    public static synchronized void leave() {
        if (active <= 0) throw new IllegalStateException("Unbalanced lifetime");
        --active;
    }

    /** 拒绝请求时旧代保持可用。成功时不再接收新操作。 */
    public static synchronized boolean freezeIfIdle(BooleanSupplier ready) {
        if (retired || active != 0 || !ready.getAsBoolean()) return false;
        retired = true;
        return true;
    }

    /** 提交时就登记在途工作，覆盖创建线程到实际开始执行之间的时间。 */
    public static synchronized boolean startTask(String name, Runnable action) {
        if (!enter()) return false;
        try {
            start(name, () -> {
                try {
                    action.run();
                } finally {
                    leave();
                }
            });
            return true;
        } catch (RuntimeException | Error e) {
            leave();
            throw e;
        }
    }

    public static synchronized Thread start(String name, Runnable action) {
        if (retired) return null;
        Thread worker = new Thread(() -> {
            try {
                if (!retired) action.run();
            } finally {
                synchronized (Lifetime.class) {
                    workers.remove(Thread.currentThread());
                }
            }
        }, name);
        worker.setDaemon(true);
        workers.add(worker);
        try {
            worker.start();
        } catch (RuntimeException | Error e) {
            workers.remove(worker);
            throw e;
        }
        return worker;
    }

    public static void onClose(Runnable action) {
        synchronized (Lifetime.class) {
            if (!retired) {
                cleanup.push(action);
                return;
            }
        }
        runCleanup(action);
    }

    public static void runCleanup(Runnable action) {
        try {
            action.run();
        } catch (Throwable error) {
            System.err.println("Sesame cleanup failed: " + error);
        }
    }

    /** 锁外注销并中断后台工作，所有线程共用有限等待时间。 */
    public static void close() {
        List<Thread> threads;
        List<Runnable> actions;
        synchronized (Lifetime.class) {
            retired = true;
            threads = new ArrayList<>(workers);
            actions = new ArrayList<>(cleanup);
            cleanup.clear();
        }
        for (Thread thread : threads) thread.interrupt();
        for (Runnable action : actions) runCleanup(action);
        long deadline = System.nanoTime() + 300_000_000L;
        for (Thread thread : threads) {
            if (thread == Thread.currentThread()) continue;
            long remaining = deadline - System.nanoTime();
            if (remaining > 0) {
                try {
                    thread.join(Math.max(1L, remaining / 1_000_000L));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (thread.isAlive()) System.err.println("Sesame still stopping: " + thread.getName());
        }
    }
}
