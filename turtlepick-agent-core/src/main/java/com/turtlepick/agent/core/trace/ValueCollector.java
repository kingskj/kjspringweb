package com.turtlepick.agent.core.trace;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URL;
import java.util.Collection;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * 입출력 값을 제한된 구조(ValueNode)로 한 번 순회해 만든다. trace를 내보낼 때(오류·slow)만 호출된다.
 *
 * <ul>
 *   <li>toString()은 값 타입(문자열·숫자·boolean·문자·enum·날짜·UUID·URI)에만 부른다. 사용자 객체는 필드로 수집한다.</li>
 *   <li>Hibernate 지연 로딩은 초기화하지 않는다. 순회·size()·필드 읽기 전에 초기화 여부를 먼저 확인한다.</li>
 *   <li>순환은 현재 탐색 경로(조상)에 있는 객체만 CYCLE로 끊는다. 단순 중복 참조는 각각 수집한다.</li>
 *   <li>깊이·원소 수·필드 수·전체 항목 수 상한을 넘으면 DEPTH·cut·CUT으로 표시한다.</li>
 * </ul>
 */
final class ValueCollector {

    private final ErrorArgCaptureOptions options;
    private final String[] excludes;
    private final IdentityHashMap<Object, Boolean> path = new IdentityHashMap<Object, Boolean>();
    private int budget;

    private ValueCollector(ErrorArgCaptureOptions options) {
        this.options = options;
        this.excludes = options.getExcludeClassPatterns();
        this.budget = options.getMaxEntries();
    }

    static ValueNode collect(Object value, ErrorArgCaptureOptions options) {
        return new ValueCollector(options).node(value, 1);
    }

    private ValueNode node(Object value, int depth) {
        if (value == null) {
            return new ValueNode(ValueNode.NULL, null, null);
        }
        Class<?> type = value.getClass();
        String className = type.getName();
        if (budget <= 0) {
            return new ValueNode(ValueNode.CUT, className, null);
        }
        budget--;
        if (TraceParamExtractor.isExcluded(className, excludes)) {
            return new ValueNode(ValueNode.EXCLUDED, className, null);
        }
        if (isValueType(value)) {
            return new ValueNode(ValueNode.V, className, truncate(valueText(value)));
        }
        HibernateSupport hibernate = HibernateSupport.forValue(value);
        Object target = value;
        try {
            if (hibernate != null) {
                if (!hibernate.isInitialized(value)) {
                    return new ValueNode(ValueNode.LAZY, className, null);
                }
                target = hibernate.unproxy(value);
                if (target == HibernateSupport.UNAVAILABLE) {
                    return new ValueNode(ValueNode.PROXY, className, null);
                }
                if (target == null) {
                    return new ValueNode(ValueNode.NULL, null, null);
                }
                type = target.getClass();
                className = type.getName();
            }
        } catch (Throwable t) {
            HibernateSupport.rethrowFatal(t);
            return new ValueNode(ValueNode.ERR, className, null);
        }
        // 조상을 다시 가리키는 참조는 깊이와 관계없이 CYCLE로 기록한다(깊이 상한보다 먼저 판정).
        if (path.containsKey(target)) {
            return new ValueNode(ValueNode.CYCLE, className, null);
        }
        if (depth > options.getMaxDepth()) {
            return new ValueNode(ValueNode.DEPTH, className, null);
        }
        path.put(target, Boolean.TRUE);
        try {
            if (type.isArray()) {
                return array(target, className, depth);
            }
            if (target instanceof Collection) {
                return collection((Collection<?>) target, className, depth);
            }
            if (target instanceof Map) {
                return map((Map<?, ?>) target, className, depth);
            }
            if (isPlatformType(className)) {
                return new ValueNode(ValueNode.OPAQUE, className, null);
            }
            return object(target, type, className, depth, hibernate);
        } catch (Throwable t) {
            HibernateSupport.rethrowFatal(t);
            return new ValueNode(ValueNode.ERR, className, null);
        } finally {
            path.remove(target);
        }
    }

    private ValueNode array(Object array, String className, int depth) {
        ValueNode node = new ValueNode(ValueNode.LIST, className, null);
        int length = Array.getLength(array);
        node.setSize(length);
        int limit = Math.min(length, options.getMaxElements());
        for (int i = 0; i < limit; i++) {
            node.addElement(node(Array.get(array, i), depth + 1));
        }
        if (length > limit) {
            node.markCut();
        }
        return node;
    }

    private ValueNode collection(Collection<?> collection, String className, int depth) {
        ValueNode node = new ValueNode(ValueNode.LIST, className, null);
        node.setSize(collection.size());
        int count = 0;
        Iterator<?> iterator = collection.iterator();
        while (iterator.hasNext()) {
            if (count >= options.getMaxElements()) {
                node.markCut();
                break;
            }
            node.addElement(node(iterator.next(), depth + 1));
            count++;
        }
        return node;
    }

    private ValueNode map(Map<?, ?> map, String className, int depth) {
        ValueNode node = new ValueNode(ValueNode.MAP, className, null);
        node.setSize(map.size());
        int count = 0;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (count >= options.getMaxElements()) {
                node.markCut();
                break;
            }
            node.addEntry(node(entry.getKey(), depth + 1), node(entry.getValue(), depth + 1));
            count++;
        }
        return node;
    }

    private ValueNode object(Object value, Class<?> type, String className, int depth, HibernateSupport hibernate) {
        ValueNode node = new ValueNode(ValueNode.OBJ, className, null);
        int count = 0;
        Class<?> current = type;
        while (current != null && current != Object.class) {
            Field[] declared;
            try {
                declared = current.getDeclaredFields();
            } catch (Throwable t) {
                HibernateSupport.rethrowFatal(t);
                break;
            }
            for (Field field : declared) {
                int modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers) || field.isSynthetic()) {
                    continue;
                }
                if (count >= options.getMaxFields()) {
                    node.markCut();
                    return node;
                }
                count++;
                node.putField(field.getName(), field(value, field, depth, hibernate));
            }
            current = current.getSuperclass();
        }
        return node;
    }

    private ValueNode field(Object owner, Field field, int depth, HibernateSupport hibernate) {
        try {
            if (hibernate != null && !hibernate.isPropertyInitialized(owner, field.getName())) {
                // 바이트코드 향상 엔티티의 미로딩 속성. 메모리의 null을 실제 null로 기록하지 않는다.
                return new ValueNode(ValueNode.LAZY, field.getType().getName(), null);
            }
            if (!field.isAccessible()) {
                field.setAccessible(true);
            }
            return node(field.get(owner), depth + 1);
        } catch (Throwable t) {
            HibernateSupport.rethrowFatal(t);
            return new ValueNode(ValueNode.ERR, field.getType().getName(), null);
        }
    }

    private String truncate(String text) {
        int maxLength = options.getMaxLength();
        if (text == null || maxLength <= 0 || text.length() <= maxLength) {
            return text;
        }
        return maxLength <= 3 ? text.substring(0, maxLength) : text.substring(0, maxLength - 3) + "...";
    }

    private static String valueText(Object value) {
        if (value instanceof Enum) {
            return ((Enum<?>) value).name();
        }
        return String.valueOf(value);
    }

    static boolean isValueType(Object value) {
        return value instanceof CharSequence
                || value instanceof Number
                || value instanceof Boolean
                || value instanceof Character
                || value instanceof Enum
                || value instanceof Date
                || value instanceof UUID
                || value instanceof URI
                || value instanceof URL
                || value instanceof Class
                || value.getClass().getName().startsWith("java.time.");
    }

    /** 플랫폼 내부 객체는 필드를 열지 않는다(Java 17 모듈 접근 오류·대형 내부 상태 회피). */
    private static boolean isPlatformType(String className) {
        return className.startsWith("java.")
                || className.startsWith("javax.")
                || className.startsWith("jakarta.")
                || className.startsWith("sun.")
                || className.startsWith("jdk.")
                || className.startsWith("org.springframework.");
    }
}
