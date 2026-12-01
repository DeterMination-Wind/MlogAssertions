package cardillan.mlogassertions;

import arc.func.Cons;
import arc.func.Prov;
import org.jetbrains.annotations.NonNls;

import java.lang.reflect.Field;

public class Accessor {
    private static final Accessor instance = new Accessor();

    Object target;

    Object prevTarget;
    Field field;

    private Accessor() {
    }

    public static Accessor from(Object target) {
        instance.target = target;
        return instance;
    }

    public Accessor access(@NonNls String name) throws AccessException {
        prevTarget = target;
        try {
            field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            target = field.get(prevTarget);
        } catch (NoSuchFieldException | IllegalAccessException e) {
            throw new AccessException("Cannot access field " + target.getClass().getSimpleName() + "." + name, e);
        }
        return this;
    }

    public <T> T get(Class<T> type) throws AccessException {
        try {
            return type.cast(target);
        } catch (ClassCastException e) {
            throw new AccessException("Expected " + type.getSimpleName() + ", got " + target.getClass().getSimpleName(), e);
        }
    }

    public <T> void set(T value) throws AccessException {
        checkAccess();

        try {
            field.set(prevTarget, value);
        } catch (IllegalAccessException | IllegalArgumentException | NullPointerException | ExceptionInInitializerError e) {
            throw new AccessException("Error trying to set " + prevTarget.getClass().getSimpleName() + "." + field.getName(), e);
        }
    }

    public <T> Prov<T> getter(Class<T> type) throws AccessException {
        checkAccess();

        final Field field = this.field;
        final Object target = prevTarget;
        return () -> {
            try {
                return type.cast(field.get(target));
            } catch (ClassCastException | IllegalAccessException e) {
                throw new RuntimeException("Expected " + type.getSimpleName() + ", got " + target.getClass().getSimpleName(), e);
            }
        };
    }

    public <T> Cons<T> setter(Class<T> type) throws AccessException {
        checkAccess();

        final Field field = this.field;
        final Object target = prevTarget;
        return value -> {
            try {
                field.set(target, type.cast(value));
            } catch (ClassCastException | IllegalAccessException e) {
                throw new RuntimeException("");
            }
        };
    }

    private void checkAccess() throws AccessException {
        if (field == null) {
            throw new AccessException("access() not called yet");
        } else if (prevTarget == null) {
            throw new AccessException("The last accessed value is null: " + field.getName());
        }
    }

    public static class AccessException extends Exception {
        public AccessException(@NonNls String message, Throwable e) {
            super(message, e);
        }

        public AccessException(@NonNls String message) {
            super(message);
        }
    }
}
