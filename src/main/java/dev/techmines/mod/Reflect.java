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

    /** Calls a method by name and argument count; throws if it does not exist or fails. */
    static Object call(Object target, String name, Object... args) {
        Method m = method(target.getClass(), name, args.length);
        if (m == null) throw new IllegalStateException("no method " + name + "/" + args.length + " on " + target.getClass().getName());
        try { return m.invoke(target, args); }
        catch (Exception e) { throw new IllegalStateException("call " + name + " failed: " + e, e); }
    }

    /** Like call(), but returns null instead of throwing. */
    static Object tryCall(Object target, String name, Object... args) {
        try { return target == null ? null : call(target, name, args); } catch (Throwable t) { return null; }
    }
}
