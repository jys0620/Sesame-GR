package io.github.Dragon813.sesame.xposed;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * API 102 兼容层：传统 {@code XposedHelpers} 的反射工具集合。
 *
 * <p>现代 API 不再提供 XposedHelpers，这里按传统语义重新实现一份，供既有业务代码直接复用。
 * 所有实现只依赖 {@code java.lang.reflect}，不触碰任何遗留 Xposed 类。</p>
 */
public final class XposedHelpers {

    private XposedHelpers() {
    }

    // ------------------------------------------------------------------
    // 类查找
    // ------------------------------------------------------------------

    public static Class<?> findClass(String className, ClassLoader classLoader) {
        Class<?> clazz = findClassIfExists(className, classLoader);
        if (clazz == null) {
            throw new ClassNotFoundError("Class not found: " + className);
        }
        return clazz;
    }

    public static Class<?> findClassIfExists(String className, ClassLoader classLoader) {
        ClassLoader loader = classLoader != null ? classLoader : XposedBridge.getHostClassLoader();
        try {
            if (loader != null) {
                return Class.forName(className, false, loader);
            }
            return Class.forName(className, false, XposedHelpers.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 方法 / 构造函数查找
    // ------------------------------------------------------------------

    public static Method findMethodExact(Class<?> clazz, String methodName, Object... parameterTypes) {
        Class<?>[] types = resolveParameterTypes(parameterTypes, clazz.getClassLoader());
        Method method = findDeclaredMethod(clazz, methodName, types);
        if (method == null) {
            throw new NoSuchMethodError(clazz.getName() + "#" + methodName + "(" + join(types) + ")");
        }
        return method;
    }

    public static Method findMethodExact(String className, ClassLoader classLoader, String methodName,
                                         Object... parameterTypes) {
        return findMethodExact(findClass(className, classLoader), methodName, parameterTypes);
    }

    public static Constructor<?> findConstructorExact(Class<?> clazz, Object... parameterTypes) {
        Class<?>[] types = resolveParameterTypes(parameterTypes, clazz.getClassLoader());
        try {
            Constructor<?> constructor = clazz.getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return constructor;
        } catch (NoSuchMethodException e) {
            throw new NoSuchMethodError(clazz.getName() + "(" + join(types) + ")");
        }
    }

    public static Constructor<?> findConstructorExact(String className, ClassLoader classLoader,
                                                      Object... parameterTypes) {
        return findConstructorExact(findClass(className, classLoader), parameterTypes);
    }

    // ------------------------------------------------------------------
    // Hook
    // ------------------------------------------------------------------

    public static XC_MethodHook.Unhook findAndHookMethod(Class<?> clazz, String methodName,
                                                         Object... parameterTypesAndCallback) {
        XC_MethodHook callback = extractCallback(parameterTypesAndCallback);
        Object[] parameterTypes = dropLast(parameterTypesAndCallback);
        return XposedBridge.hookMethod(findMethodExact(clazz, methodName, parameterTypes), callback);
    }

    public static XC_MethodHook.Unhook findAndHookMethod(String className, ClassLoader classLoader,
                                                         String methodName, Object... parameterTypesAndCallback) {
        return findAndHookMethod(findClass(className, classLoader), methodName, parameterTypesAndCallback);
    }

    public static XC_MethodHook.Unhook findAndHookConstructor(Class<?> clazz, Object... parameterTypesAndCallback) {
        XC_MethodHook callback = extractCallback(parameterTypesAndCallback);
        Object[] parameterTypes = dropLast(parameterTypesAndCallback);
        return XposedBridge.hookMethod(findConstructorExact(clazz, parameterTypes), callback);
    }

    public static XC_MethodHook.Unhook findAndHookConstructor(String className, ClassLoader classLoader,
                                                              Object... parameterTypesAndCallback) {
        return findAndHookConstructor(findClass(className, classLoader), parameterTypesAndCallback);
    }

    // ------------------------------------------------------------------
    // 字段访问
    // ------------------------------------------------------------------

    public static Object getObjectField(Object obj, String fieldName) {
        try {
            return findField(obj.getClass(), fieldName).get(obj);
        } catch (IllegalAccessException e) {
            throw new IllegalAccessError(e.getMessage());
        }
    }

    public static void setObjectField(Object obj, String fieldName, Object value) {
        try {
            findField(obj.getClass(), fieldName).set(obj, value);
        } catch (IllegalAccessException e) {
            throw new IllegalAccessError(e.getMessage());
        }
    }

    public static Object getStaticObjectField(Class<?> clazz, String fieldName) {
        try {
            return findField(clazz, fieldName).get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalAccessError(e.getMessage());
        }
    }

    public static void setStaticObjectField(Class<?> clazz, String fieldName, Object value) {
        try {
            findField(clazz, fieldName).set(null, value);
        } catch (IllegalAccessException e) {
            throw new IllegalAccessError(e.getMessage());
        }
    }

    public static int getIntField(Object obj, String fieldName) {
        Object value = getObjectField(obj, fieldName);
        return value == null ? 0 : ((Number) value).intValue();
    }

    public static void setIntField(Object obj, String fieldName, int value) {
        setObjectField(obj, fieldName, value);
    }

    public static long getLongField(Object obj, String fieldName) {
        Object value = getObjectField(obj, fieldName);
        return value == null ? 0L : ((Number) value).longValue();
    }

    public static void setLongField(Object obj, String fieldName, long value) {
        setObjectField(obj, fieldName, value);
    }

    public static boolean getBooleanField(Object obj, String fieldName) {
        Object value = getObjectField(obj, fieldName);
        return value != null && (Boolean) value;
    }

    public static void setBooleanField(Object obj, String fieldName, boolean value) {
        setObjectField(obj, fieldName, value);
    }

    // ------------------------------------------------------------------
    // 调用
    // ------------------------------------------------------------------

    public static Object callMethod(Object obj, String methodName, Object... args) {
        if (obj == null) {
            throw new NullPointerException("obj == null");
        }
        Object[] callArgs = args == null ? new Object[0] : args;
        Match match = findMethodBestMatch(obj.getClass(), methodName, callArgs);
        return invoke(match.method, obj, match.args);
    }

    public static Object callStaticMethod(Class<?> clazz, String methodName, Object... args) {
        Object[] callArgs = args == null ? new Object[0] : args;
        Match match = findMethodBestMatch(clazz, methodName, callArgs);
        return invoke(match.method, null, match.args);
    }

    public static Object newInstance(Class<?> clazz, Object... args) {
        Object[] callArgs = args == null ? new Object[0] : args;
        Constructor<?> constructor = findConstructorBestMatch(clazz, callArgs);
        Object[] packed = packVarArgsIfNeeded(constructor.getParameterTypes(), constructor.isVarArgs(), callArgs);
        try {
            return constructor.newInstance(packed);
        } catch (InvocationTargetException e) {
            throw sneakyThrow(e.getCause());
        } catch (InstantiationException e) {
            throw new InstantiationError(e.getMessage());
        } catch (IllegalAccessException e) {
            throw new IllegalAccessError(e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // 内部实现
    // ------------------------------------------------------------------

    private static final class Match {
        final Method method;
        final Object[] args;

        Match(Method method, Object[] args) {
            this.method = method;
            this.args = args;
        }
    }

    private static Method findDeclaredMethod(Class<?> clazz, String methodName, Class<?>[] parameterTypes) {
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            try {
                Method method = c.getDeclaredMethod(methodName, parameterTypes);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException ignored) {
                // 继续向父类查找
            }
        }
        return null;
    }

    private static Match findMethodBestMatch(Class<?> clazz, String methodName, Object[] args) {
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            Method best = null;
            int bestScore = -1;
            for (Method method : c.getDeclaredMethods()) {
                if (!method.getName().equals(methodName)) {
                    continue;
                }
                if (method.isBridge() || method.isSynthetic() || method.isVarArgs()) {
                    continue;
                }
                if (method.getParameterTypes().length != args.length) {
                    continue;
                }
                int score = matchScore(method.getParameterTypes(), args);
                if (score > bestScore) {
                    best = method;
                    bestScore = score;
                }
            }
            if (best != null) {
                best.setAccessible(true);
                return new Match(best, args);
            }
        }

        // 变长参数兜底
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            Method best = null;
            int bestScore = -1;
            for (Method method : c.getDeclaredMethods()) {
                if (!method.getName().equals(methodName) || !method.isVarArgs()) {
                    continue;
                }
                Class<?>[] types = method.getParameterTypes();
                int fixed = types.length - 1;
                if (args.length < fixed) {
                    continue;
                }
                int score = matchScore(types, fixed, args);
                if (score > bestScore) {
                    best = method;
                    bestScore = score;
                }
            }
            if (best != null) {
                best.setAccessible(true);
                return new Match(best, packVarArgsIfNeeded(best.getParameterTypes(), true, args));
            }
        }

        throw new NoSuchMethodError(clazz.getName() + "#" + methodName + "/" + args.length);
    }

    private static Constructor<?> findConstructorBestMatch(Class<?> clazz, Object[] args) {
        Constructor<?> best = null;
        int bestScore = -1;
        for (Constructor<?> constructor : clazz.getDeclaredConstructors()) {
            if (constructor.isSynthetic()) {
                continue;
            }
            if (constructor.isVarArgs()) {
                continue;
            }
            if (constructor.getParameterTypes().length != args.length) {
                continue;
            }
            int score = matchScore(constructor.getParameterTypes(), args);
            if (score > bestScore) {
                best = constructor;
                bestScore = score;
            }
        }
        if (best == null) {
            for (Constructor<?> constructor : clazz.getDeclaredConstructors()) {
                if (!constructor.isVarArgs()) {
                    continue;
                }
                Class<?>[] types = constructor.getParameterTypes();
                int fixed = types.length - 1;
                if (args.length < fixed) {
                    continue;
                }
                int score = matchScore(types, fixed, args);
                if (score > bestScore) {
                    best = constructor;
                    bestScore = score;
                }
            }
        }
        if (best == null) {
            throw new NoSuchMethodError(clazz.getName() + ".<init>/" + args.length);
        }
        best.setAccessible(true);
        return best;
    }

    private static int matchScore(Class<?>[] parameterTypes, Object[] args) {
        return matchScore(parameterTypes, parameterTypes.length, args);
    }

    /**
     * @param fixedCount 只比较前 fixedCount 个参数（变长参数方法用于比较固定部分）
     */
    private static int matchScore(Class<?>[] parameterTypes, int fixedCount, Object[] args) {
        int score = 0;
        for (int i = 0; i < fixedCount; i++) {
            Class<?> parameterType = parameterTypes[i];
            Object arg = args[i];
            if (arg == null) {
                if (parameterType.isPrimitive()) {
                    return -1;
                }
                continue;
            }
            Class<?> argClass = arg.getClass();
            if (parameterType == argClass) {
                score += 2;
            } else if (isAssignable(parameterType, argClass)) {
                score += 1;
            } else {
                return -1;
            }
        }
        return score;
    }

    private static boolean isAssignable(Class<?> parameterType, Class<?> argClass) {
        if (parameterType.isAssignableFrom(argClass)) {
            return true;
        }
        if (!parameterType.isPrimitive()) {
            return false;
        }
        if (parameterType == int.class) {
            return argClass == Integer.class || argClass == Short.class || argClass == Byte.class
                    || argClass == Character.class;
        }
        if (parameterType == long.class) {
            return argClass == Long.class || argClass == Integer.class || argClass == Short.class
                    || argClass == Byte.class || argClass == Character.class;
        }
        if (parameterType == short.class) {
            return argClass == Short.class || argClass == Byte.class;
        }
        if (parameterType == byte.class) {
            return argClass == Byte.class;
        }
        if (parameterType == char.class) {
            return argClass == Character.class;
        }
        if (parameterType == boolean.class) {
            return argClass == Boolean.class;
        }
        if (parameterType == float.class) {
            return argClass == Float.class;
        }
        if (parameterType == double.class) {
            return argClass == Double.class;
        }
        return false;
    }

    private static Object[] packVarArgsIfNeeded(Class<?>[] parameterTypes, boolean varArgs, Object[] args) {
        if (!varArgs || parameterTypes.length == 0) {
            return args;
        }
        int fixed = parameterTypes.length - 1;
        if (args.length == parameterTypes.length && args[fixed] != null
                && parameterTypes[fixed].isInstance(args[fixed])) {
            // 调用方已经自行打包成数组
            return args;
        }
        Class<?> componentType = parameterTypes[fixed].getComponentType();
        Object varArgsArray = Array.newInstance(componentType, args.length - fixed);
        for (int i = fixed; i < args.length; i++) {
            Array.set(varArgsArray, i - fixed, args[i]);
        }
        Object[] packed = new Object[parameterTypes.length];
        System.arraycopy(args, 0, packed, 0, fixed);
        packed[fixed] = varArgsArray;
        return packed;
    }

    private static Object invoke(Method method, Object receiver, Object[] args) {
        Object[] packed = packVarArgsIfNeeded(method.getParameterTypes(), method.isVarArgs(), args);
        try {
            return method.invoke(receiver, packed);
        } catch (InvocationTargetException e) {
            throw sneakyThrow(e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalAccessError(e.getMessage());
        } catch (IllegalArgumentException e) {
            if (!Modifier.isStatic(method.getModifiers()) && receiver == null) {
                throw new NullPointerException("receiver == null for " + method);
            }
            throw e;
        }
    }

    public static Field findField(Class<?> clazz, String fieldName) {
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField(fieldName);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                // 继续向父类查找
            }
        }
        throw new NoSuchFieldError(clazz.getName() + "#" + fieldName);
    }

    private static Class<?>[] resolveParameterTypes(Object[] parameterTypes, ClassLoader classLoader) {
        if (parameterTypes == null || parameterTypes.length == 0) {
            return new Class<?>[0];
        }
        ClassLoader loader = classLoader != null ? classLoader : XposedBridge.getHostClassLoader();
        List<Class<?>> classes = new ArrayList<>(parameterTypes.length);
        for (Object parameterType : parameterTypes) {
            if (parameterType instanceof Class<?>) {
                classes.add((Class<?>) parameterType);
            } else if (parameterType instanceof String) {
                classes.add(resolveClass((String) parameterType, loader));
            } else {
                throw new IllegalArgumentException("Unsupported parameter type: " + parameterType);
            }
        }
        return classes.toArray(new Class<?>[0]);
    }

    private static Class<?> resolveClass(String className, ClassLoader classLoader) {
        switch (className) {
            case "boolean":
                return boolean.class;
            case "byte":
                return byte.class;
            case "char":
                return char.class;
            case "short":
                return short.class;
            case "int":
                return int.class;
            case "long":
                return long.class;
            case "float":
                return float.class;
            case "double":
                return double.class;
            case "void":
                return void.class;
            default:
                break;
        }
        Class<?> clazz = findClassIfExists(className, classLoader);
        if (clazz == null) {
            throw new ClassNotFoundError("Class not found: " + className);
        }
        return clazz;
    }

    private static XC_MethodHook extractCallback(Object[] parameterTypesAndCallback) {
        if (parameterTypesAndCallback == null || parameterTypesAndCallback.length == 0) {
            throw new IllegalArgumentException("no callback defined");
        }
        Object last = parameterTypesAndCallback[parameterTypesAndCallback.length - 1];
        if (!(last instanceof XC_MethodHook)) {
            throw new IllegalArgumentException("no callback defined");
        }
        return (XC_MethodHook) last;
    }

    private static Object[] dropLast(Object[] array) {
        if (array == null || array.length <= 1) {
            return new Object[0];
        }
        Object[] result = new Object[array.length - 1];
        System.arraycopy(array, 0, result, 0, array.length - 1);
        return result;
    }

    private static String join(Class<?>[] types) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < types.length; i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(types[i] == null ? "null" : types[i].getName());
        }
        return builder.toString();
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> RuntimeException sneakyThrow(Throwable throwable) throws T {
        throw (T) throwable;
    }

    /**
     * 与传统 {@code XposedHelpers.ClassNotFoundError} 对齐。
     */
    public static class ClassNotFoundError extends Error {
        private static final long serialVersionUID = 1L;

        public ClassNotFoundError(String message) {
            super(message);
        }

        public ClassNotFoundError(Throwable cause) {
            super(cause);
        }
    }
}
