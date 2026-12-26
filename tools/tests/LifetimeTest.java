package io.github.Dragon813.sesame.bridge;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 不需要 Android 设备，单独 JVM 模拟一个模块类加载器。 */
public final class LifetimeTest {
    public static void main(String[] args) throws Exception {
        StringBuilder calls = new StringBuilder();
        Lifetime.onClose(() -> calls.append('A'));
        Lifetime.onClose(() -> calls.append('B'));
        check(Lifetime.enter());
        check(!Lifetime.freezeIfIdle(() -> true));
        check(!Lifetime.isRetired());
        check(calls.length() == 0);
        Lifetime.leave();

        check(!Lifetime.freezeIfIdle(() -> false));
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);
        check(Lifetime.startTask("finite", () -> {
            try {
                release.await();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            } finally {
                done.countDown();
            }
        }));
        check(!Lifetime.freezeIfIdle(() -> true));
        release.countDown();
        check(done.await(3, TimeUnit.SECONDS));
        CountDownLatch ready = new CountDownLatch(1);
        AtomicBoolean stopped = new AtomicBoolean();
        Thread worker = Lifetime.start("test", () -> {
            ready.countDown();
            try {
                Thread.sleep(30000);
            } catch (InterruptedException expected) {
                stopped.set(true);
            }
        });
        check(ready.await(3, TimeUnit.SECONDS));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!Lifetime.freezeIfIdle(() -> true)) {
            check(System.nanoTime() < deadline);
            Thread.sleep(1);
        }
        check(!Lifetime.startTask("too-late", () -> calls.append('X')));
        check(!Lifetime.enter());
        check(!Lifetime.freezeIfIdle(() -> true));
        check(Lifetime.start("too-late", () -> calls.append('X')) == null);
        Lifetime.close();
        check(stopped.get() && !worker.isAlive());
        Lifetime.close();
        Lifetime.onClose(() -> calls.append('C'));
        check(calls.toString().equals("BAC"));
        System.out.println("LifetimeTest passed");
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
}
