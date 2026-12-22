package dev.techmines.mod;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Small reflection helpers. Used for Minecraft internals whose names change between versions, so that a rename
 * makes one feature report a clear error instead of breaking the whole mod at build time.
 */
final class Reflect {
    private Reflect() {}

    static Object field(Object target, String name) {
        try {
            Class<?> c = target.getClass();
            while (c != null) {
                try {
                    Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    return f.get(target);
                } catch (NoSuchFieldException e) { c = c.getSuperclass(); }
            }
        } catch (Throwable ignored) { }
        return null;
    }

    static boolean setField(Object target, String name, Object value) {
        if (target == null) return false;
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(target, value);
                return true;
            } catch (NoSuchFieldException e) { /* keep looking */ }
            catch (Throwable ignored) { return false; }
        }
        return false;
    }

    static boolean hasField(Object target, String name) {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            try { c.getDeclaredField(name); return true; } catch (NoSuchFieldException e) { /* keep looking */ }
        }
        return false;
    }

    static Method method(Class<?> type, String name, int argc) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == argc) { m.setAccessible(true); return m; }
            }
        }
        for (Method m : type.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == argc) { m.setAccessible(true); return m; }
        }
        return null;
    }

    /** Finds the overload whose parameter types actually accept the supplied arguments. */
    static Method method(Class<?> type, String name, Object... args) {
        Method best = null;
        int bestScore = -1;
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
                int score = compatibilityScore(m.getParameterTypes(), args);
                if (score > bestScore) { best = m; bestScore = score; }
            }
        }
        for (Method m : type.getMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
            int score = compatibilityScore(m.getParameterTypes(), args);
            if (score > bestScore) { best = m; bestScore = score; }
        }
        if (best != null) best.setAccessible(true);
        return best;
    }

    private static int compatibilityScore(Class<?>[] parameters, Object[] args) {
        int score = 0;
        for (int i = 0; i < parameters.length; i++) {
            Class<?> parameter = parameters[i];
            Object argument = args[i];
            if (argument == null) {
                if (parameter.isPrimitive()) return -1;
                continue;
            }
            Class<?> actual = argument.getClass();
            if (parameter == actual) score += 4;
            else if (parameter.isPrimitive() && primitiveWrapper(parameter) == actual) score += 4;
            else if (parameter.isAssignableFrom(actual)) score += 2;
            else return -1;
        }
        return score;
    }

    private static Class<?> primitiveWrapper(Class<?> type) {
        if (type == boolean.class) return Boolean.class;
        if (type == byte.class) return Byte.class;
        if (type == short.class) return Short.class;
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == float.class) return Float.class;
        if (type == double.class) return Double.class;
        if (type == char.class) return Character.class;
        return type;
    }

    /** Calls the best matching overload; throws if no compatible method exists or it fails. */
    static Object call(Object target, String name, Object... args) {
        Method m = method(target.getClass(), name, args);
        if (m == null) throw new IllegalStateException("no compatible method " + name + "/" + args.length + " on " + target.getClass().getName());
        try { return m.invoke(target, args); }
        catch (Exception e) { throw new IllegalStateException("call " + name + " failed: " + e, e); }
    }

    /** Like call(), but returns null instead of throwing. */
    static Object tryCall(Object target, String name, Object... args) {
        try { return target == null ? null : call(target, name, args); } catch (Throwable t) { return null; }
    }
}
