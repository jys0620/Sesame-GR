import io.github.Dragon813.sesame.bridge.Members;

import java.util.Arrays;
import java.util.Objects;

/** Standalone JVM regression tests, no framework, device or external libraries required. */
public final class MembersTest {
    private static int checks;
    private static boolean initialized;

    private interface Label {
        default String label() { return "default"; }
    }

    private static class Parent {
        private static final int CODE = 19;
        private String value = "parent";
        private String name(Object o) { return "Object"; }
        private static String choose(Object o) { return "static"; }
    }

    private static final class Sample extends Parent implements Label {
        static { initialized = true; }
        private final long id;
        private Sample(long id) { this.id = id; }
        private Sample(String... words) { this.id = words.length; }
        private String name(CharSequence s) { return "CharSequence"; }
        private String name(String s) { return "String"; }
        private String choose(String s) { return "instance"; }
        private String boxed(Integer n) { return "boxed"; }
        private String boxed(int n) { return "primitive"; }
        private int read(int n) { return n; }
        private boolean flag(boolean b) { return b; }
        private String join(String prefix, int... values) { return prefix + Arrays.toString(values); }
        private String args(Object o) { return "fixed"; }
        private String args(String... values) { return "varargs"; }
        private void fail() { throw new IllegalArgumentException("test"); }
    }

    private static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
        ++checks;
    }

    private static void fails(Class<? extends Throwable> expected, Runnable call) {
        try {
            call.run();
        } catch (Throwable e) {
            eq(expected, e.getClass());
            return;
        }
        throw new AssertionError("expected " + expected);
    }

    public static void main(String[] args) throws Exception {
        ClassLoader loader = MembersTest.class.getClassLoader();
        eq(Sample.class, Members.findClass("MembersTest$Sample", loader));
        eq(false, initialized);
        eq(int[][].class, Members.findClass("int[][]", null));
        eq(String[].class, Members.findClass("[Ljava.lang.String;", null));
        eq(null, Members.findClassIfExists("NoSuchTestClass", loader));
        fails(NoClassDefFoundError.class, () -> Members.findClass("NoSuchTestClass", loader));

        Object sample = Members.newInstance(Sample.class, 5);
        eq(true, initialized);
        eq(5L, Members.getObjectField(sample, "id"));
        eq(2L, Members.getObjectField(Members.newInstance(Sample.class, "a", "b"), "id"));
        eq(0L, Members.getObjectField(Members.newInstance(Sample.class), "id"));
        eq(19, Members.getStaticObjectField(Sample.class, "CODE"));
        eq("parent", Members.getObjectField(sample, "value"));
        Members.setObjectField(sample, "value", "new");
        eq("new", Members.getObjectField(sample, "value"));
        eq("default", Members.callMethod(sample, "label"));
        eq("Object", Members.callMethod(sample, "name", new Object()));
        eq("String", Members.callMethod(sample, "name", (Object) null));
        eq("CharSequence", Members.callMethod(sample, "name", new StringBuilder()));
        eq("instance", Members.callMethod(sample, "choose", "x"));
        eq("static", Members.callStaticMethod(Sample.class, "choose", "x"));
        eq("boxed", Members.callMethod(sample, "boxed", 1));
        eq("primitive", Members.callMethod(sample, "boxed", (byte) 2));
        eq(97, Members.callMethod(sample, "read", 'a'));
        eq(true, Members.callMethod(sample, "flag", true));
        eq("fixed", Members.callMethod(sample, "args", "x"));
        eq("varargs", Members.callMethod(sample, "args", (Object) new String[]{"x"}));
        eq("v[]", Members.callMethod(sample, "join", "v"));
        eq("v[1, 2]", Members.callMethod(sample, "join", "v", (short) 1, 2));
        eq("v[3]", Members.callMethod(sample, "join", "v", new int[]{3}));
        eq("vnull", Members.callMethod(sample, "join", "v", null));
        eq("v[7]", Members.findMethodExact(Sample.class, "join", String.class, "int[]")
                .invoke(sample, "v", new int[]{7}));
        eq(8, Members.findMethodExact(Sample.class, "read", new Class<?>[]{int.class}).invoke(sample, 8));
        eq(9L, Members.getObjectField(Members.findConstructorExact(Sample.class, "long").newInstance(9L), "id"));

        fails(NoSuchMethodError.class, () -> Members.callMethod(sample, "read", (Object) null));
        fails(NoSuchMethodError.class, () -> Members.callMethod(sample, "read", 3L));
        fails(NoSuchMethodError.class, () -> Members.callMethod(sample, "flag", 1));
        fails(NoSuchMethodError.class, () -> Members.callStaticMethod(Sample.class, "read", 1));
        fails(NoSuchMethodError.class, () -> Members.findMethodExact(Sample.class, "read", Integer.class));
        fails(NoSuchFieldError.class, () -> Members.findField(Sample.class, "missing"));
        fails(IllegalArgumentException.class, () -> Members.callMethod(sample, "fail"));
        System.out.println("MembersTest: " + checks + " passed");
    }
}
