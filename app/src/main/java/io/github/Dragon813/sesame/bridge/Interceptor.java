package io.github.Dragon813.sesame.bridge;

import java.lang.reflect.Member;

/** 项目内的前置、后置回调。每次调用有独立的参数和结果，不保存框架的 Chain。 */
public abstract class Interceptor {
    public interface Unhook {
        void unhook();
    }

    public static final class MethodHookParam {
        public final Member method;
        public final Object thisObject;
        public final Object[] args;

        private boolean completed;
        private Object result;
        private Throwable failure;

        MethodHookParam(Member method, Object receiver, Object[] args) {
            this.method = method;
            this.thisObject = receiver;
            this.args = args;
        }

        public Object getResult() {
            return result;
        }

        public Throwable getThrowable() {
            return failure;
        }

        public boolean hasThrowable() {
            return failure != null;
        }

        /** 显式返回 null 也表示跳过后续调用。 */
        public void setResult(Object result) {
            completed = true;
            this.result = result;
            failure = null;
        }

        public void setThrowable(Throwable failure) {
            completed = true;
            result = null;
            this.failure = failure;
        }

        boolean isCompleted() {
            return completed;
        }
    }

    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
    }

    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
    }

    public static Interceptor returnConstant(Object value) {
        return new Interceptor() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                param.setResult(value);
            }
        };
    }
}
