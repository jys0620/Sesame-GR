package io.github.Dragon813.sesame.bridge;

import java.lang.reflect.Executable;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Collections;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.HookBuilder;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedInterface.Hooker;

/** 用 API 102 的真实接口和纯 JVM 替身验证回调协议，不依赖设备或目标应用。 */
public final class CallbacksTest {
    static final class Sample {
        int echo(int value) { return value; }
        String echo(String value) { return value; }
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private final Sample receiver = new Sample();
    private Executable target;
    private Hooker hook;
    private int registered;
    private int released;
    private int proceeded;
    private int logged;
    private Throwable downstreamFailure;
    private boolean retireOnRegister;

    private XposedInterface api() {
        return proxy(XposedInterface.class, (api, action, args) -> {
            if (action.getName().equals("log")) {
                logged++;
                return null;
            }
            check(action.getName().equals("hook"));
            target = (Executable) args[0];
            return proxy(HookBuilder.class, (builder, method, values) -> {
                if (method.getName().equals("setExceptionMode")) return builder;
                check(method.getName().equals("intercept"));
                registered++;
                hook = (Hooker) values[0];
                if (retireOnRegister) Callbacks.retire();
                return proxy(HookHandle.class, (handle, op, ignored) -> {
                    check(op.getName().equals("unhook"));
                    released++;
                    return null;
                });
            });
        });
    }

    private Object call() throws Throwable {
        proceeded = 0;
        return hook.intercept(proxy(Chain.class, (chain, method, args) -> {
            switch (method.getName()) {
                case "getExecutable": return target;
                case "getThisObject": return receiver;
                case "getArgs": return target.getParameterCount() == 0
                        ? Collections.emptyList() : Collections.singletonList(1);
                case "proceed":
                    proceeded++;
                    if (downstreamFailure != null) throw downstreamFailure;
                    if (target instanceof java.lang.reflect.Constructor) return null;
                    return args == null ? 1 : ((Object[]) args[0])[0];
                default: throw new AssertionError(method);
            }
        }));
    }

    private void run() throws Throwable {
        Callbacks.bind(api());
        Interceptor.Unhook first = Callbacks.findAndHookMethod(Sample.class.getName(),
                Sample.class.getClassLoader(), "echo", "int", new Interceptor() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        p.args[0] = 4;
                    }

                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        p.setResult((int) p.getResult() + 1);
                    }
                });
        check(call().equals(5) && proceeded == 1);
        first.unhook();
        first.unhook();
        check(released == 1);

        check(Callbacks.hookAllMethods(Sample.class, "echo", Interceptor.returnConstant(null)).size() == 2);
        check(call() == null && proceeded == 0);
        boolean[] constructed = {false};
        Callbacks.hookAllConstructors(Sample.class, new Interceptor() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                constructed[0] = p.thisObject == receiver && p.method == target && p.getResult() == null;
            }
        });
        check(call() == null && proceeded == 1 && constructed[0]);

        Callbacks.findAndHookMethod(Sample.class, "echo", int.class, new Interceptor() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.args[0] = 3;
                p.setResult(99);
                throw new IllegalStateException();
            }

            @Override protected void afterHookedMethod(MethodHookParam p) {
                p.setResult(88);
                throw new IllegalArgumentException();
            }
        });
        check(call().equals(1) && proceeded == 1 && logged == 2);
        downstreamFailure = new Exception("downstream");
        try {
            call();
            throw new AssertionError("Lost exception");
        } catch (Throwable t) {
            check(t == downstreamFailure && proceeded == 1);
        }
        Callbacks.findAndHookMethod(Sample.class, "echo", int.class, new Interceptor() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() && p.getThrowable() == downstreamFailure) p.setResult(12);
            }
        });
        check(call().equals(12) && proceeded == 1);
        downstreamFailure = null;

        // 模拟框架在分配句柄后、注册返回前通知卸载。
        int existing = registered;
        retireOnRegister = true;
        try {
            Callbacks.findAndHookMethod(Sample.class, "echo", int.class, Interceptor.returnConstant(6));
            throw new AssertionError("Registered after retirement");
        } catch (IllegalStateException expected) {
            check(registered == existing + 1 && released == registered);
        }
        Callbacks.retire();
        check(call().equals(1) && proceeded == 1 && released == registered);
        try {
            Callbacks.bind(api());
            throw new AssertionError("Retired generation reactivated");
        } catch (IllegalStateException expected) {
            System.out.println("CallbacksTest passed");
        }
    }

    public static void main(String[] args) throws Throwable {
        new CallbacksTest().run();
    }
}
