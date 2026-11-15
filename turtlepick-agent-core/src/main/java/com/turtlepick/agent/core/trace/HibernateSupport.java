package com.turtlepick.agent.core.trace;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Hibernate 지연 로딩 판정. Hibernate 의존성 없이 값의 클래스로더에서 org.hibernate.Hibernate를 찾아
 * isInitialized·unproxy·isPropertyInitialized를 리플렉션으로 부른다. agent는 시스템 클래스로더에 있고
 * 엔티티는 애플리케이션 클래스로더에 있으므로 값의 클래스로더로 찾아야 한다. 클래스로더별로 캐시한다.
 */
final class HibernateSupport {

    /** unproxy가 없는 오래된 Hibernate에서 프록시를 풀지 못했음을 뜻한다. */
    static final Object UNAVAILABLE = new Object();

    private static final HibernateSupport ABSENT = new HibernateSupport(null, null, null);
    private static final Map<ClassLoader, HibernateSupport> CACHE = new WeakHashMap<ClassLoader, HibernateSupport>();

    private final Method isInitialized;
    private final Method unproxy;
    private final Method isPropertyInitialized;

    private HibernateSupport(Method isInitialized, Method unproxy, Method isPropertyInitialized) {
        this.isInitialized = isInitialized;
        this.unproxy = unproxy;
        this.isPropertyInitialized = isPropertyInitialized;
    }

    /** Hibernate가 보이지 않으면 null. */
    static HibernateSupport forValue(Object value) {
        ClassLoader loader = value.getClass().getClassLoader();
        if (loader == null) {
            return null;
        }
        HibernateSupport support;
        synchronized (CACHE) {
            support = CACHE.get(loader);
            if (support == null) {
                support = load(loader);
                CACHE.put(loader, support);
            }
        }
        return support == ABSENT ? null : support;
    }

    private static HibernateSupport load(ClassLoader loader) {
        Class<?> type;
        try {
            type = Class.forName("org.hibernate.Hibernate", false, loader);
        } catch (Throwable t) {
            rethrowFatal(t);
            return ABSENT;
        }
        Method initialized = method(type, "isInitialized", Object.class);
        if (initialized == null) {
            return ABSENT;
        }
        return new HibernateSupport(initialized, method(type, "unproxy", Object.class),
                method(type, "isPropertyInitialized", Object.class, String.class));
    }

    private static Method method(Class<?> type, String name, Class<?>... params) {
        try {
            return type.getMethod(name, params);
        } catch (Throwable t) {
            rethrowFatal(t);
            return null;
        }
    }

    /** 순회·size()·toString()·필드 읽기 전에 부른다. 판정에 실패하면 예외를 던져 호출자가 ERR로 기록한다. */
    boolean isInitialized(Object value) throws Exception {
        return Boolean.TRUE.equals(isInitialized.invoke(null, value));
    }

    /** 초기화된 프록시의 실제 객체. 프록시가 아니면 같은 객체, unproxy가 없으면 UNAVAILABLE(프록시일 때만). */
    Object unproxy(Object value) throws Exception {
        if (unproxy == null) {
            return value.getClass().getName().contains("$HibernateProxy$") ? UNAVAILABLE : value;
        }
        return unproxy.invoke(null, value);
    }

    /** 바이트코드 향상 엔티티의 속성 로딩 여부. API가 없으면 로딩된 것으로 본다. */
    boolean isPropertyInitialized(Object entity, String property) throws Exception {
        return isPropertyInitialized == null || Boolean.TRUE.equals(isPropertyInitialized.invoke(null, entity, property));
    }

    static void rethrowFatal(Throwable t) {
        if (t instanceof VirtualMachineError) {
            throw (VirtualMachineError) t;
        }
        if (t instanceof ThreadDeath) {
            throw (ThreadDeath) t;
        }
    }
}
