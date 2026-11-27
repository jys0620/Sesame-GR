package io.github.Dragon813.sesame.xposed;

/**
 * API 102 兼容层：整方法替换。
 *
 * <p>传统 Xposed 通过 {@code XC_MethodReplacement} 直接返回固定值、完全不执行原方法，
 * 在拦截链模型里等价于"不调用 {@code chain.proceed()}，直接返回结果"。</p>
 */
public class XC_MethodReplacement extends XC_MethodHook {

    @Override
    boolean isReplacement() {
        return true;
    }

    @Override
    protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
        return null;
    }

    /**
     * 用固定返回值替换原方法。
     */
    public static XC_MethodReplacement returnConstant(final Object result) {
        return new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam param) {
                return result;
            }
        };
    }

    /**
     * 空实现替换原方法（void 方法或返回 null）。
     */
    public static XC_MethodReplacement doNothing() {
        return returnConstant(null);
    }
}
