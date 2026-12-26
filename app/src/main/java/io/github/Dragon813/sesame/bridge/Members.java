package io.github.Dragon813.sesame.bridge;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 仅用 Java 反射访问成员。查找不初始化目标类，也不依赖框架或全局类加载器。 */
public final class Members {
    private Members() {}

    private static final Class<?>[] PRIMITIVES = {
            byte.class, short.class, int.class, long.class, float.class, double.class,
            char.class, boolean.class, void.class
    };
    private static final List<Class<?>> BOXES = Arrays.asList(
            Byte.class, Short.class, Integer.class, Long.class, Float.class, Double.class,
            Character.class, Boolean.class, Void.class);

    // 仅缓存成功的查找，用 Class 身份区分同名类。缓存随当前模块的类加载器一起回收。
    private static final Map<List<?>, AccessibleObject> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<List<?>, AccessibleObject>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<List<?>, AccessibleObject> eldest) {
                    return size() > 256;
                }
            });

    public static Class<?> findClass(String name, ClassLoader loader) {
        for (Class<?> type : PRIMITIVES) {
            if (type.getName().equals(name)) return type;
        }
        if (name.endsWith("[]")) {
            return Array.newInstance(findClass(name.substring(0, name.length() - 2), loader), 0).getClass();
        }
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException e) {
            NoClassDefFoundError error = new NoClassDefFoundError(name);
            error.initCause(e);
            throw error;
        }
    }

    public static Class<?> findClassIfExists(String name, ClassLoader loader) {
        try {
            return findClass(name, loader);
        } catch (NoClassDefFoundError e) {
            return null;
        }
    }

    public static Field findField(Class<?> owner, String name) {
        List<?> key = Arrays.asList(owner, name);
        Field cached = (Field) CACHE.get(key);
        if (cached != null) return cached;
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                CACHE.put(key, field);
                return field;
            } catch (NoSuchFieldException ignored) {
                // 继续查找父类的字段。
            }
        }
        throw new NoSuchFieldError(owner.getName() + "." + name);
    }

    private static Object readField(Class<?> owner, Object instance, String name) {
        try {
            return findField(owner, name).get(instance);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    public static Object getObjectField(Object instance, String name) {
        return readField(instance.getClass(), instance, name);
    }

    public static Object getStaticObjectField(Class<?> owner, String name) {
        return readField(owner, null, name);
    }

    public static void setObjectField(Object instance, String name, Object value) {
        try {
            findField(instance.getClass(), name).set(instance, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Class<?>[] resolve(Class<?> owner, Object[] types) {
        Class<?>[] resolved = new Class<?>[types.length];
        for (int i = 0; i < types.length; i++) {
            if (types[i] instanceof Class<?>) {
                resolved[i] = (Class<?>) types[i];
            } else if (types[i] instanceof String) {
                resolved[i] = findClass((String) types[i], owner.getClassLoader());
            } else {
                throw new IllegalArgumentException("Expected a Class or type name at index " + i);
            }
        }
        return resolved;
    }

    public static Method findMethodExact(Class<?> owner, String name, Object... types) {
        return findMethodExact(owner, name, resolve(owner, types));
    }

    public static Method findMethodExact(Class<?> owner, String name, Class<?>... types) {
        try {
            Method method = owner.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method;
        } catch (NoSuchMethodException e) {
            throw new NoSuchMethodError(owner.getName() + "." + name + Arrays.toString(types));
        }
    }

    public static Constructor<?> findConstructorExact(Class<?> owner, Object... types) {
        return findConstructorExact(owner, resolve(owner, types));
    }

    public static Constructor<?> findConstructorExact(Class<?> owner, Class<?>... types) {
        try {
            Constructor<?> ctor = owner.getDeclaredConstructor(types);
            ctor.setAccessible(true);
            return ctor;
        } catch (NoSuchMethodException e) {
            throw new NoSuchMethodError(owner.getName() + Arrays.toString(types));
        }
    }

    public static Object callMethod(Object instance, String name, Object... args) {
        return invoke(instance.getClass(), instance, name, args);
    }

    public static Object callStaticMethod(Class<?> owner, String name, Object... args) {
        return invoke(owner, null, name, args);
    }

    public static Object newInstance(Class<?> owner, Object... args) {
        return invoke(owner, null, "<init>", args);
    }

    private static Object invoke(Class<?> owner, Object instance, String name, Object[] args) {
        if (args == null) args = new Object[0];
        Class<?>[] actual = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) {
            if (args[i] != null) actual[i] = args[i].getClass();
        }
        boolean isStatic = instance == null;
        List<?> key = Arrays.asList(owner, name, isStatic, Arrays.asList(actual));
        AccessibleObject member = CACHE.get(key);
        if (member == null) {
            Match match = new Match(actual);
            if (name.equals("<init>")) {
                for (Constructor<?> ctor : owner.getDeclaredConstructors()) {
                    match.check(ctor, ctor.getParameterTypes(), ctor.isVarArgs());
                }
            } else {
                for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
                    match.methods(c.getDeclaredMethods(), name, isStatic);
                }
                // 接口默认方法不一定在实现类中显式声明。
                if (!isStatic) match.methods(owner.getMethods(), name, false);
            }
            member = match.best;
            if (member == null) {
                throw new NoSuchMethodError(owner.getName() + "." + name + Arrays.toString(actual));
            }
            member.setAccessible(true);
            CACHE.put(key, member);
        }
        try {
            if (member instanceof Method) {
                Method m = (Method) member;
                return m.invoke(instance, m.isVarArgs() ? pack(m.getParameterTypes(), args) : args);
            }
            Constructor<?> ctor = (Constructor<?>) member;
            return ctor.newInstance(ctor.isVarArgs() ? pack(ctor.getParameterTypes(), args) : args);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new IllegalStateException(cause);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object[] pack(Class<?>[] formal, Object[] args) {
        int fixed = formal.length - 1;
        if (args.length == formal.length && (args[fixed] == null || formal[fixed].isInstance(args[fixed]))) {
            return args;
        }
        Object tail = Array.newInstance(formal[fixed].getComponentType(), args.length - fixed);
        for (int i = fixed; i < args.length; i++) Array.set(tail, i - fixed, args[i]);
        Object[] packed = Arrays.copyOf(args, formal.length, Object[].class);
        packed[fixed] = tail;
        return packed;
    }

    /** 负值表示不适配。反射只允许拆箱和基本类型拓宽，不能缩窄，也不转换不同包装类。 */
    private static int cost(Class<?> from, Class<?> to) {
        if (from == null) return to.isPrimitive() ? -1 : 0;
        if (from == to) return 0;
        if (!to.isPrimitive()) return to.isAssignableFrom(from) ? 10 : -1;
        int source = BOXES.indexOf(from);
        if (source < 0) return -1;
        if (PRIMITIVES[source] == to) return 1;
        // char 和 short 均可拓宽到 int，二者不可互转。
        if (from == Character.class) source = 1;
        for (int i = source + 1; i <= 5; i++) {
            if (to == PRIMITIVES[i]) return i - source + 1;
        }
        return -1;
    }

    private static final class Match {
        final Class<?>[] actual;
        AccessibleObject best;
        Class<?>[] params;
        int score = Integer.MAX_VALUE;

        Match(Class<?>[] actual) {
            this.actual = actual;
        }

        void methods(Method[] methods, String name, boolean isStatic) {
            for (Method m : methods) {
                if (m.getName().equals(name) && Modifier.isStatic(m.getModifiers()) == isStatic) {
                    check(m, m.getParameterTypes(), m.isVarArgs());
                }
            }
        }

        void check(AccessibleObject member, Class<?>[] formal, boolean varargs) {
            int fixed = formal.length - 1;
            boolean expand = varargs && (actual.length != formal.length || cost(actual[fixed], formal[fixed]) < 0);
            if (expand ? actual.length < fixed : actual.length != formal.length) return;
            if (expand) {
                Class<?> element = formal[fixed].getComponentType();
                formal = Arrays.copyOf(formal, actual.length);
                Arrays.fill(formal, fixed, actual.length, element);
            }
            // 只有没有定长签名可用时才展开可变参数。
            int total = expand ? 10000 : 0;
            for (int i = 0; i < actual.length; i++) {
                int delta = cost(actual[i], formal[i]);
                if (delta < 0) return;
                total += delta;
            }
            if (total < score || (total == score && moreSpecific(formal, params))) {
                score = total;
                best = member;
                params = formal;
            }
        }

        private static boolean moreSpecific(Class<?>[] candidate, Class<?>[] current) {
            boolean narrower = false;
            for (int i = 0; i < candidate.length; i++) {
                if (candidate[i] == current[i]) continue;
                if (!current[i].isAssignableFrom(candidate[i])) return false;
                narrower = true;
            }
            return narrower;
        }
    }
}
