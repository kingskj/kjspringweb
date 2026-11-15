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
 *   <li>toString()은 값 타입(문자열·숫자·boolean·문자·enum·날짜·UUID·URI)에만 부른다. 사용자 객체는 필드로 수집한다.
 *       값 하나의 변환 실패는 그 값만 ERR로 남긴다.</li>
 *   <li>Hibernate 지연 로딩은 초기화하지 않는다. 순회·size()·필드 읽기 전에 초기화 여부를 먼저 확인한다.</li>
 *   <li>순환은 현재 탐색 경로(조상)에 있는 객체만 CYCLE로 끊는다. 단순 중복 참조는 각각 수집한다.</li>
 *   <li>모든 구조 노드(NULL·LAZY·ERR 같은 상태 노드 포함)는 newNode로만 만들어 전체 항목 예산을 1씩 쓴다.
 *       예산이 떨어지면 순회를 멈추고 부모에 cut을 표시하므로 값 하나의 노드 수는 max-entries를 넘지 않는다.</li>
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
        this.budget = Math.max(1, options.getMaxEntries());
    }

    /** 값 하나의 수집 실패가 노드·trace 기록으로 번지지 않게 최상위에서도 막는다(치명 오류는 다시 던진다). */
    static ValueNode collect(Object value, ErrorArgCaptureOptions options) {
        try {
            return new ValueCollector(options).node(value, 1);
        } catch (Throwable t) {
            HibernateSupport.rethrowFatal(t);
            return new ValueNode(ValueNode.ERR, value == null ? null : value.getClass().getName(), null);
        }
    }

    /** 구조 노드는 반드시 여기서 만든다. 호출자는 예산이 1 이상 남았음을 확인한 뒤 부른다. */
    private ValueNode newNode(String kind, String type, String value) {
        budget--;
        return new ValueNode(kind, type, value);
    }

    private ValueNode node(Object value, int depth) {
        if (value == null) {
            return newNode(ValueNode.NULL, null, null);
        }
        Class<?> type = value.getClass();
        String className = type.getName();
        if (TraceParamExtractor.isExcluded(className, excludes)) {
            return newNode(ValueNode.EXCLUDED, className, null);
        }
        if (isValueType(value)) {
            // 사용자 정의 Number 등은 toString()이 실패할 수 있다. 그 값만 ERR로 남긴다.
            String text;
            try {
                text = truncate(valueText(value));
            } catch (Throwable t) {
                HibernateSupport.rethrowFatal(t);
                return newNode(ValueNode.ERR, className, null);
            }
            return newNode(ValueNode.V, className, text);
        }
        HibernateSupport hibernate = HibernateSupport.forValue(value);
        Object target = value;
        try {
            if (hibernate != null) {
                if (!hibernate.isInitialized(value)) {
                    return newNode(ValueNode.LAZY, className, null);
                }
                target = hibernate.unproxy(value);
                if (target == HibernateSupport.UNAVAILABLE) {
                    return newNode(ValueNode.PROXY, className, null);
                }
                if (target == null) {
                    return newNode(ValueNode.NULL, null, null);
                }
                type = target.getClass();
                className = type.getName();
            }
        } catch (Throwable t) {
            HibernateSupport.rethrowFatal(t);
            return newNode(ValueNode.ERR, className, null);
        }
        // 조상을 다시 가리키는 참조는 깊이와 관계없이 CYCLE로 기록한다(깊이 상한보다 먼저 판정).
        if (path.containsKey(target)) {
            return newNode(ValueNode.CYCLE, className, null);
        }
        if (depth > options.getMaxDepth()) {
            return newNode(ValueNode.DEPTH, className, null);
        }
        if (isPlatformType(className) && !type.isArray()
                && !(target instanceof Collection) && !(target instanceof Map)) {
            return newNode(ValueNode.OPAQUE, className, null);
        }
        path.put(target, Boolean.TRUE);
        ValueNode node = null;
        try {
            if (type.isArray()) {
                node = newNode(ValueNode.LIST, className, null);
                array(node, target, depth);
            } else if (target instanceof Collection) {
                node = newNode(ValueNode.LIST, className, null);
                collection(node, (Collection<?>) target, depth);
            } else if (target instanceof Map) {
                node = newNode(ValueNode.MAP, className, null);
                map(node, (Map<?, ?>) target, depth);
            } else {
                node = newNode(ValueNode.OBJ, className, null);
                object(node, target, type, depth, hibernate);
            }
            return node;
        } catch (Throwable t) {
            HibernateSupport.rethrowFatal(t);
            // 컨테이너 노드를 이미 만들었으면 그 예산 안에서 ERR로 바꿔 돌려준다.
            if (node != null) {
                budget++;
            }
            return newNode(ValueNode.ERR, className, null);
        } finally {
            path.remove(target);
        }
    }

    private void array(ValueNode node, Object array, int depth) {
        int length = Array.getLength(array);
        node.setSize(length);
        int limit = Math.min(length, options.getMaxElements());
        for (int i = 0; i < limit; i++) {
            if (budget <= 0) {
                node.markCut();
                return;
            }
            node.addElement(node(Array.get(array, i), depth + 1));
        }
        if (length > limit) {
            node.markCut();
        }
    }

    private void collection(ValueNode node, Collection<?> collection, int depth) {
        node.setSize(collection.size());
        int count = 0;
        Iterator<?> iterator = collection.iterator();
        while (iterator.hasNext()) {
            if (count >= options.getMaxElements() || budget <= 0) {
                node.markCut();
                return;
            }
            node.addElement(node(iterator.next(), depth + 1));
            count++;
        }
    }

    private void map(ValueNode node, Map<?, ?> map, int depth) {
        node.setSize(map.size());
        int count = 0;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            // 키·값 한 쌍에 최소 2개가 필요하다. 키를 수집하는 동안 값 노드 1개를 예약해 반쪽 항목을 만들지 않는다.
            if (count >= options.getMaxElements() || budget < 2) {
                node.markCut();
                return;
            }
            budget--;
            ValueNode key = node(entry.getKey(), depth + 1);
            budget++;
            ValueNode val = node(entry.getValue(), depth + 1);
            node.addEntry(key, val);
            count++;
        }
    }

    private void object(ValueNode node, Object value, Class<?> type, int depth, HibernateSupport hibernate) {
        int count = 0;
        Class<?> current = type;
        while (current != null && current != Object.class) {
            Field[] declared;
            try {
                declared = current.getDeclaredFields();
            } catch (Throwable t) {
                HibernateSupport.rethrowFatal(t);
                return;
            }
            for (Field field : declared) {
                int modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers) || field.isSynthetic()) {
                    continue;
                }
                if (count >= options.getMaxFields() || budget <= 0) {
                    node.markCut();
                    return;
                }
                count++;
                node.putField(field.getName(), field(value, field, depth, hibernate));
            }
            current = current.getSuperclass();
        }
    }

    private ValueNode field(Object owner, Field field, int depth, HibernateSupport hibernate) {
        try {
            if (hibernate != null && !hibernate.isPropertyInitialized(owner, field.getName())) {
                // 바이트코드 향상 엔티티의 미로딩 속성. 메모리의 null을 실제 null로 기록하지 않는다.
                return newNode(ValueNode.LAZY, field.getType().getName(), null);
            }
            if (!field.isAccessible()) {
                field.setAccessible(true);
            }
            return node(field.get(owner), depth + 1);
        } catch (Throwable t) {
            HibernateSupport.rethrowFatal(t);
            return newNode(ValueNode.ERR, field.getType().getName(), null);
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
