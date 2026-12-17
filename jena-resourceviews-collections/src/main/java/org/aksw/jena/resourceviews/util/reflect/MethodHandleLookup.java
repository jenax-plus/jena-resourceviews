package org.aksw.jena.resourceviews.util.reflect;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodHandles.Lookup;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

// Trimmed from aksw-commons 0.9.13: the ReflectionUtils and MemoizedSupplier dependencies are
// inlined below (findMethod/makeAccessible helpers); upstream's lazily-memoized lookup constructor
// became an eagerly evaluated field - on any JVM this build can run on (Java 21+), the
// ENCAPSULATED variant always wins getMethodHandleLookup() before OPEN is ever queried.
/** Copy/paste from https://github.com/spring-projects/spring-data-commons/blob/2.1.8.RELEASE/src/main/java/org/springframework/data/projection/DefaultMethodInvokingMethodInterceptor.java */
public enum MethodHandleLookup {

    /**
     * Encapsulated {@link MethodHandle} lookup working on Java 9.
     */
    ENCAPSULATED {

        private final Method privateLookupIn = findMethod(MethodHandles.class,
                "privateLookupIn", Class.class, Lookup.class);

        /*
         * (non-Javadoc)
         * @see org.springframework.data.projection.DefaultMethodInvokingMethodInterceptor.MethodHandleLookup#lookup(java.lang.reflect.Method)
         */
        @Override
        public MethodHandle lookup(Method method) throws ReflectiveOperationException {

            if (privateLookupIn == null) {
                throw new IllegalStateException("Could not obtain MethodHandles.privateLookupIn!");
            }

            return doLookup(method, getLookup(method.getDeclaringClass(), privateLookupIn));
        }

        /*
         * (non-Javadoc)
         * @see org.springframework.data.projection.DefaultMethodInvokingMethodInterceptor.MethodHandleLookup#isAvailable()
         */
        @Override
        public boolean isAvailable() {
            return privateLookupIn != null;
        }

        private Lookup getLookup(Class<?> declaringClass, Method privateLookupIn) {

            Lookup lookup = MethodHandles.lookup();

            try {
                return (Lookup) privateLookupIn.invoke(MethodHandles.class, declaringClass, lookup);
            } catch (ReflectiveOperationException e) {
                return lookup;
            }
        }
    },

    /**
     * Open (via reflection construction of {@link MethodHandles.Lookup}) method handle lookup. Works with Java 8 and
     * with Java 9 permitting illegal access.
     */
    OPEN {

        private final Constructor<Lookup> constructor = getLookupConstructor();

        /*
         * (non-Javadoc)
         * @see org.springframework.data.projection.DefaultMethodInvokingMethodInterceptor.MethodHandleLookup#lookup(java.lang.reflect.Method)
         */
        @Override
        public MethodHandle lookup(Method method) throws ReflectiveOperationException {

            if (!isAvailable()) {
                throw new IllegalStateException("Could not obtain MethodHandles.lookup constructor!");
            }

            return constructor.newInstance(method.getDeclaringClass()).unreflectSpecial(method, method.getDeclaringClass());
        }

        /*
         * (non-Javadoc)
         * @see org.springframework.data.projection.DefaultMethodInvokingMethodInterceptor.MethodHandleLookup#isAvailable()
         */
        @Override
        public boolean isAvailable() {
            return constructor != null;
        }
    },

    /**
     * Fallback {@link MethodHandle} lookup using {@link MethodHandles#lookup() public lookup}.
     *
     * @since 2.1
     */
    FALLBACK {

        /*
         * (non-Javadoc)
         * @see org.springframework.data.projection.DefaultMethodInvokingMethodInterceptor.MethodHandleLookup#lookup(java.lang.reflect.Method)
         */
        @Override
        public MethodHandle lookup(Method method) throws ReflectiveOperationException {
            return doLookup(method, MethodHandles.lookup());
        }

        /*
         * (non-Javadoc)
         * @see org.springframework.data.projection.DefaultMethodInvokingMethodInterceptor.MethodHandleLookup#isAvailable()
         */
        @Override
        public boolean isAvailable() {
            return true;
        }
    };

    private static MethodHandle doLookup(Method method, Lookup lookup)
            throws NoSuchMethodException, IllegalAccessException {

        MethodType methodType = MethodType.methodType(method.getReturnType(), method.getParameterTypes());

        if (Modifier.isStatic(method.getModifiers())) {
            return lookup.findStatic(method.getDeclaringClass(), method.getName(), methodType);
        }

        return lookup.findSpecial(method.getDeclaringClass(), method.getName(), methodType, method.getDeclaringClass());
    }

    /**
     * Lookup a {@link MethodHandle} given {@link Method} to look up.
     *
     * @param method must not be {@literal null}.
     * @return the method handle.
     * @throws ReflectiveOperationException
     */
    public abstract MethodHandle lookup(Method method) throws ReflectiveOperationException;

    /**
     * @return {@literal true} if the lookup is available.
     */
    public abstract boolean isAvailable();

    /**
     * Obtain the first available {@link MethodHandleLookup}.
     *
     * @return the {@link MethodHandleLookup}
     * @throws IllegalStateException if no {@link MethodHandleLookup} is available.
     */
    public static MethodHandleLookup getMethodHandleLookup() {

        for (MethodHandleLookup it : MethodHandleLookup.values()) {

            if (it.isAvailable()) {
                return it;
            }
        }

        throw new IllegalStateException("No MethodHandleLookup available!");
    }

    private static Constructor<Lookup> getLookupConstructor() {

        try {

            Constructor<Lookup> constructor = Lookup.class.getDeclaredConstructor(Class.class);
            makeAccessible(constructor);

            return constructor;
        } catch (Exception ex) {

            // this is the signal that we are on Java 9 (encapsulated) and can't use the accessible constructor approach.
            if (ex.getClass().getName().equals("java.lang.reflect.InaccessibleObjectException")) {
                return null;
            }

            throw new IllegalStateException(ex);
        }
    }

    /** Inlined from aksw-commons ReflectionUtils.findMethod: find a method or return null, never raise. */
    private static Method findMethod(Class<?> clazz, String name, Class<?> ... parameterTypes) {
        try {
            return clazz.getMethod(name, parameterTypes);
        } catch (Exception e) {
            // Ignore
            return null;
        }
    }

    /** Inlined from aksw-commons ReflectionUtils.makeAccessible. Copy & adapted from springframework 5.2.8.RELEASE */
    private static void makeAccessible(Constructor<?> ctor) {
        if ((!Modifier.isPublic(ctor.getModifiers()) ||
                !Modifier.isPublic(ctor.getDeclaringClass().getModifiers())) && !ctor.isAccessible()) {
            ctor.setAccessible(true);
        }
    }
}
