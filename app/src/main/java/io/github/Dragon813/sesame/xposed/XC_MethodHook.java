package io.github.Dragon813.sesame.xposed;

import java.lang.reflect.Member;

import io.github.libxposed.api.XposedInterface;

/**
 * API 102 兼容层：把传统 Xposed 的 before/after 回调模型映射到
 * libxposed API 102 的拦截器（{@link XposedInterface.Hooker} + {@link XposedInterface.Chain}）。
 *
 * <p>语义对齐传统 XposedBridge：</p>
 * <ul>
 *     <li>{@code beforeHookedMethod} 中调用 {@code setResult} 则跳过原方法；</li>
 *     <li>原方法抛出的异常可通过 {@code getThrowable()} 观察到，也可用 {@code setResult} 吞掉；</li>
 *     <li>{@code afterHookedMethod} 中调用 {@code setResult} 可覆盖返回值；</li>
 *     <li>回调抛出的异常交给框架的异常模式处理（默认 PROTECTIVE，等同传统的"打日志后继续"）。</li>
 * </ul>
 */
public abstract class XC_MethodHook {

    /**
     * 原方法执行前调用。
     */
    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
    }

    /**
     * 原方法执行后（或原方法抛异常后）调用。
     */
    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
    }

    /**
     * 是否为整方法替换，{@link XC_MethodReplacement} 覆写为 {@code true}。
     */
    boolean isReplacement() {
        return false;
    }

    /**
     * 整方法替换时调用，默认无返回值。
     */
    protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
        return null;
    }

    /**
     * 转换为 API 102 的拦截器。
     */
    XposedInterface.Hooker toHooker() {
        return new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                return XC_MethodHook.this.dispatch(chain);
            }
        };
    }

    private Object dispatch(XposedInterface.Chain chain) throws Throwable {
        MethodHookParam param = new MethodHookParam();
        param.method = chain.getExecutable();
        param.thisObject = chain.getThisObject();
        param.args = chain.getArgs().toArray();

        if (isReplacement()) {
            param.setResult(replaceHookedMethod(param));
            return param.getResult();
        }

        beforeHookedMethod(param);
        if (param.returnEarly) {
            return param.getResult();
        }
        if (param.throwable != null) {
            throw param.throwable;
        }

        try {
            param.result = chain.proceed(param.args);
            param.returnEarly = false;
        } catch (Throwable t) {
            param.throwable = t;
        }

        afterHookedMethod(param);

        if (param.returnEarly) {
            return param.getResult();
        }
        if (param.throwable != null) {
            throw param.throwable;
        }
        return param.getResult();
    }

    /**
     * 与 {@code XC_MethodHook.MethodHookParam} 字段/方法对齐。
     */
    public static class MethodHookParam {
        public Member method;
        public Object thisObject;
        public Object[] args;

        private Object result;
        private boolean returnEarly;
        private Throwable throwable;

        public Object getResult() {
            return result;
        }

        /**
         * 设置返回值。调用后原方法不再执行（after 阶段则为覆盖返回值），并清除异常。
         */
        public void setResult(Object result) {
            this.result = result;
            this.returnEarly = true;
            this.throwable = null;
        }

        public Throwable getThrowable() {
            return throwable;
        }

        /**
         * 设置要抛出的异常。调用后不再返回结果。
         */
        public void setThrowable(Throwable throwable) {
            this.throwable = throwable;
            this.returnEarly = false;
            this.result = null;
        }

        public boolean hasThrowable() {
            return throwable != null;
        }

        public Object getResultOrThrowable() throws Throwable {
            if (throwable != null) {
                throw throwable;
            }
            return result;
        }
    }

    /**
     * Hook 句柄，对应 {@link XposedInterface.HookHandle}。
     *
     * <p>重复调用 {@link #unhook()} 只会生效一次，便于热重载时把「框架回收的句柄」
     * 与「兼容层自己记录的句柄」都统一卸载而不必区分来源。</p>
     */
    public static final class Unhook {
        private final XposedInterface.HookHandle handle;
        private final Runnable onUnhook;
        private final java.util.concurrent.atomic.AtomicBoolean unhooked =
                new java.util.concurrent.atomic.AtomicBoolean();

        Unhook(XposedInterface.HookHandle handle) {
            this(handle, null);
        }

        Unhook(XposedInterface.HookHandle handle, Runnable onUnhook) {
            this.handle = handle;
            this.onUnhook = onUnhook;
        }

        public void unhook() {
            if (!unhooked.compareAndSet(false, true)) {
                return;
            }
            try {
                handle.unhook();
            } finally {
                if (onUnhook != null) {
                    onUnhook.run();
                }
            }
        }
    }
}
