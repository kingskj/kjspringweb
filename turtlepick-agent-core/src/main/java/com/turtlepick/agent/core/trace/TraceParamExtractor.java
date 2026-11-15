package com.turtlepick.agent.core.trace;

import com.turtlepick.agent.core.instrument.MethodSignatureParser;
import com.turtlepick.agent.core.instrument.ParsedMethodSignature;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 입력(arg0..)과 출력(return)을 TraceParam으로 만든다. 값은 ValueCollector로 한 번만 순회하고,
 * pv·pf·pc를 모두 그 결과에서 만든다. 복합값의 pv·pf는 요약만 쓰고 실제 중첩 값은 pc에만 둔다.
 */
public final class TraceParamExtractor {

    private static final MethodSignatureParser SIGNATURE_PARSER = new MethodSignatureParser();

    private TraceParamExtractor() {
    }

    /** 인자 참조가 있을 때 호출한다. 인자가 0개면 빈 목록이다(미수집과 구분). */
    public static List<TraceParam> extract(String fqcnMethod, Object[] args, ErrorArgCaptureOptions options) {
        if (args == null || args.length == 0) {
            return Collections.emptyList();
        }
        ParsedMethodSignature signature = parseSignature(fqcnMethod);
        List<String> declaredTypes = signature == null
                ? Collections.<String>emptyList()
                : signature.getParamTypeNames();
        List<TraceParam> params = new ArrayList<TraceParam>(args.length);
        for (int i = 0; i < args.length; i++) {
            String declaredType = i < declaredTypes.size() ? declaredTypes.get(i) : null;
            params.add(toParam("arg" + i, declaredType, args[i], options));
        }
        return params;
    }

    public static TraceParam extractResult(String fqcnMethod, Object value, ErrorArgCaptureOptions options) {
        ParsedMethodSignature signature = parseSignature(fqcnMethod);
        String declared = signature == null ? null : signature.getReturnTypeName();
        if ("java.lang.Object".equals(declared)) {
            declared = null;
        }
        return toParam("return", declared, value, options);
    }

    private static TraceParam toParam(String name, String declaredType, Object value, ErrorArgCaptureOptions options) {
        ValueNode tree = ValueCollector.collect(value, options);
        String type = declaredType != null ? declaredType : tree.getType();
        List<TraceParamField> fields = null;
        if (ValueNode.OBJ.equals(tree.getKind())) {
            fields = new ArrayList<TraceParamField>(tree.getFields().size());
            for (Map.Entry<String, ValueNode> entry : tree.getFields().entrySet()) {
                ValueNode field = entry.getValue();
                fields.add(new TraceParamField(entry.getKey(), field.getType(), field.summary()));
            }
        }
        return new TraceParam(name, type, tree.summary(), fields, tree);
    }

    private static ParsedMethodSignature parseSignature(String fqcnMethod) {
        try {
            return SIGNATURE_PARSER.parse(fqcnMethod);
        } catch (Throwable t) {
            HibernateSupport.rethrowFatal(t);
            return null;
        }
    }

    static boolean isExcluded(String className, String[] patterns) {
        if (className == null || patterns == null || patterns.length == 0) {
            return false;
        }
        for (int i = 0; i < patterns.length; i++) {
            String pattern = trimToNull(patterns[i]);
            if (pattern == null) {
                continue;
            }
            if (pattern.endsWith(".**")) {
                String prefix = pattern.substring(0, pattern.length() - 3);
                if (className.equals(prefix) || className.startsWith(prefix + ".")) {
                    return true;
                }
            } else if (className.equals(pattern)) {
                return true;
            }
        }
        return false;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() == 0 ? null : trimmed;
    }
}
