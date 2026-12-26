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
        check(!Lifetime.freezeIfIdle());
        check(!Lifetime.isRetired());
        check(calls.length() == 0);
        Lifetime.leave();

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
        check(Lifetime.freezeIfIdle());
        check(!Lifetime.enter());
        check(!Lifetime.freezeIfIdle());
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
