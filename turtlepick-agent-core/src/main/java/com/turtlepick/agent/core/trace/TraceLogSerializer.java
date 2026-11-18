package com.turtlepick.agent.core.trace;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public final class TraceLogSerializer {

    private static final DateTimeFormatter NODE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    private TraceLogSerializer() {
    }

    public static String serializeHeader(
            String commitHash,
            long createdAtMs,
            boolean verboseFieldNames,
            String serverId,
            String appName
    ) {
        return verboseFieldNames
                ? serializeVerboseHeader(commitHash, createdAtMs, serverId, appName)
                : serializeCompactHeader(commitHash, createdAtMs, serverId, appName);
    }

    private static String serializeCompactHeader(String commitHash, long createdAtMs, String serverId, String appName) {
        StringBuilder builder = new StringBuilder(128);
        builder.append('{');
        appendStringField(builder, "f", "h");
        appendNumberField(builder, "v", Integer.valueOf(1));
        appendBooleanField(builder, "vfn", false);
        appendStringField(builder, "c", commitHash);
        appendNumberField(builder, "ts", Long.valueOf(createdAtMs));
        appendOptionalStringField(builder, "sid", serverId);
        appendOptionalStringField(builder, "app", appName);
        builder.append('}');
        return builder.toString();
    }

    private static String serializeVerboseHeader(String commitHash, long createdAtMs, String serverId, String appName) {
        StringBuilder builder = new StringBuilder(192);
        builder.append('{');
        appendStringField(builder, "recordKind", "header");
        appendNumberField(builder, "version", Integer.valueOf(1));
        appendBooleanField(builder, "verboseFieldNames", true);
        appendStringField(builder, "commitHash", commitHash);
        appendNumberField(builder, "fileCreatedAt", Long.valueOf(createdAtMs));
        appendOptionalStringField(builder, "serverId", serverId);
        appendOptionalStringField(builder, "appName", appName);
        builder.append('}');
        return builder.toString();
    }

    public static String serialize(RuntimeTraceContext context, boolean verboseFieldNames) {
        List<CompletedNode> nodes = context.snapshotNodes();
        Collections.sort(nodes, new Comparator<CompletedNode>() {
            @Override
            public int compare(CompletedNode left, CompletedNode right) {
                return Integer.compare(left.getCallId(), right.getCallId());
            }
        });

        return verboseFieldNames ? serializeVerbose(context, nodes) : serializeCompact(context, nodes);
    }

    private static String serializeCompact(RuntimeTraceContext context, List<CompletedNode> nodes) {
        boolean traceError = context.isTraceError();
        StringBuilder builder = new StringBuilder(192);
        builder.append('{');
        appendStringField(builder, "f", "t");
        appendStringField(builder, "rid", context.getTraceId());
        appendNumberField(builder, "ts", Long.valueOf(context.getOccurredAtMs()));
        appendNumberField(builder, "ep", context.getEndpointId());
        appendBooleanField(builder, "e", traceError);
        if (traceError) {
            appendStringField(builder, "erk", context.getErrorKind());
        }
        if (context.getIoCapture() != IoCapture.NONE) {
            appendStringField(builder, "ioc", context.getIoCapture().name());
        }
        if (context.hasSlowObserved()) {
            appendNumberField(builder, "du", Long.valueOf(context.getDurationMs()));
            appendNumberField(builder, "th", Integer.valueOf(context.getThresholdMs()));
        }
        appendCompactError(builder, context);
        if (shouldWriteHttpStatus(context, traceError)) {
            appendNumberField(builder, "hs", context.getHttpStatus());
        }
        appendCompactNodes(builder, nodes, context.getOccurredAtMs(), traceError, context.getIoCapture());
        builder.append('}');
        return builder.toString();
    }

    private static String serializeVerbose(RuntimeTraceContext context, List<CompletedNode> nodes) {
        boolean traceError = context.isTraceError();
        StringBuilder builder = new StringBuilder(256);
        builder.append('{');
        appendStringField(builder, "recordKind", "trace");
        appendStringField(builder, "requestId", context.getTraceId());
        appendNumberField(builder, "occurredAt", Long.valueOf(context.getOccurredAtMs()));
        appendNumberField(builder, "endpointId", context.getEndpointId());
        appendBooleanField(builder, "error", traceError);
        if (traceError) {
            appendStringField(builder, "errorKind", context.getErrorKind());
        }
        if (context.getIoCapture() != IoCapture.NONE) {
            appendStringField(builder, "ioCapture", context.getIoCapture().name());
        }
        if (context.hasSlowObserved()) {
            appendNumberField(builder, "durationMs", Long.valueOf(context.getDurationMs()));
            appendNumberField(builder, "thresholdMs", Integer.valueOf(context.getThresholdMs()));
        }
        appendVerboseError(builder, context);
        if (shouldWriteHttpStatus(context, traceError)) {
            appendNumberField(builder, "httpStatus", context.getHttpStatus());
        }
        appendVerboseNodes(builder, nodes, context.getOccurredAtMs(), traceError, context.getIoCapture());
        builder.append('}');
        return builder.toString();
    }

    // 유닛4a~4c: err{} = eni/ec/em/rec/rem/emx/sf/uf. sf/uf 프레임 키는 v2 계약(dc/mn/fn/ln).
    // ea/errorArgs는 v2 계약에 없어 출력하지 않는다(내부 필드/snapshotErrorArgs는 유지, params 버퍼링 유닛에서 pa로 재도입).
    private static void appendCompactError(StringBuilder builder, RuntimeTraceContext context) {
        Integer errorCallId = context.getErrorCallId();
        if (errorCallId == null) {
            return;
        }
        StringBuilder err = new StringBuilder(160);
        err.append('{');
        appendNumberField(err, "eni", errorCallId);
        appendStringField(err, "ec", context.getExceptionClass());
        appendStringField(err, "em", context.getExceptionMessage());
        appendStringField(err, "rec", rootClassOrSelf(context));
        appendStringField(err, "rem", rootMessageOrSelf(context));
        appendBooleanField(err, "emx", context.isErrorNodeMismatch());
        appendCompactStackFrames(err, context.snapshotStackFrames());
        appendCompactUserFrames(err, context.snapshotUserFrames());
        appendRawStack(err, "rss", "rst", context);
        err.append('}');
        appendFieldName(builder, "err");
        builder.append(err);
    }

    private static void appendVerboseError(StringBuilder builder, RuntimeTraceContext context) {
        Integer errorCallId = context.getErrorCallId();
        if (errorCallId == null) {
            return;
        }
        StringBuilder err = new StringBuilder(192);
        err.append('{');
        appendNumberField(err, "errorNodeId", errorCallId);
        appendStringField(err, "exceptionClass", context.getExceptionClass());
        appendStringField(err, "exceptionMessage", context.getExceptionMessage());
        appendStringField(err, "rootExceptionClass", rootClassOrSelf(context));
        appendStringField(err, "rootExceptionMessage", rootMessageOrSelf(context));
        appendBooleanField(err, "errorNodeMismatch", context.isErrorNodeMismatch());
        appendVerboseStackFrames(err, context.snapshotStackFrames());
        appendVerboseUserFrames(err, context.snapshotUserFrames());
        appendRawStack(err, "rawStackState", "rawStackText", context);
        err.append('}');
        appendFieldName(builder, "errorDetail");
        builder.append(err);
    }

    // 원문보기 전문. 상태가 없으면(이전 agent와 같은 출력) 두 키를 모두 쓰지 않는다.
    // 전문 문자열은 COLLECTED일 때만 쓴다. FAILED는 상태만 쓴다.
    private static void appendRawStack(StringBuilder builder, String stateKey, String textKey,
                                       RuntimeTraceContext context) {
        String state = context.getRawStackState();
        if (state == null) {
            return;
        }
        appendStringField(builder, stateKey, state);
        if (RuntimeTraceContext.RAW_STACK_COLLECTED.equals(state)) {
            appendStringField(builder, textKey, context.getRawStackText());
        }
    }

    // rec/rem은 항상 출력한다. root cause가 없으면 주 예외 값으로 채운다(계약: "root 없으면 ec/em과 같은 값").
    private static String rootClassOrSelf(RuntimeTraceContext context) {
        String root = context.getRootExceptionClass();
        return root != null ? root : context.getExceptionClass();
    }

    private static String rootMessageOrSelf(RuntimeTraceContext context) {
        String root = context.getRootExceptionMessage();
        return root != null ? root : context.getExceptionMessage();
    }


    private static void appendCompactStackFrames(StringBuilder builder, List<StackFrame> stackFrames) {
        if (stackFrames == null || stackFrames.isEmpty()) {
            return;
        }
        appendFieldName(builder, "sf");
        builder.append('[');
        for (int i = 0; i < stackFrames.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            StackFrame frame = stackFrames.get(i);
            appendCompactFrame(builder, frame.getDeclaringClass(), frame.getMethodName(),
                    frame.getFileName(), frame.getLineNumber());
        }
        builder.append(']');
    }

    private static void appendVerboseStackFrames(StringBuilder builder, List<StackFrame> stackFrames) {
        if (stackFrames == null || stackFrames.isEmpty()) {
            return;
        }
        appendFieldName(builder, "stackFrames");
        builder.append('[');
        for (int i = 0; i < stackFrames.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            StackFrame frame = stackFrames.get(i);
            appendVerboseFrame(builder, frame.getDeclaringClass(), frame.getMethodName(),
                    frame.getFileName(), frame.getLineNumber());
        }
        builder.append(']');
    }

    private static void appendCompactFrame(
            StringBuilder builder,
            String declaringClass,
            String methodName,
            String fileName,
            int lineNumber
    ) {
        builder.append('{');
        builder.append("\"dc\":");
        appendJsonString(builder, declaringClass);
        builder.append(",\"mn\":");
        appendJsonString(builder, methodName);
        builder.append(",\"fn\":");
        appendJsonString(builder, fileName);
        builder.append(",\"ln\":").append(lineNumber);
        builder.append('}');
    }

    private static void appendCompactUserFrames(StringBuilder builder, List<UserFrame> userFrames) {
        if (userFrames == null || userFrames.isEmpty()) {
            return;
        }
        appendFieldName(builder, "uf");
        builder.append('[');
        for (int i = 0; i < userFrames.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            UserFrame frame = userFrames.get(i);
            appendCompactFrame(builder, frame.getDeclaringClass(), frame.getMethodName(),
                    frame.getFileName(), frame.getLineNumber());
        }
        builder.append(']');
    }

    private static void appendVerboseUserFrames(StringBuilder builder, List<UserFrame> userFrames) {
        if (userFrames == null || userFrames.isEmpty()) {
            return;
        }
        appendFieldName(builder, "userFrames");
        builder.append('[');
        for (int i = 0; i < userFrames.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            UserFrame frame = userFrames.get(i);
            appendVerboseFrame(builder, frame.getDeclaringClass(), frame.getMethodName(),
                    frame.getFileName(), frame.getLineNumber());
        }
        builder.append(']');
    }

    private static void appendVerboseFrame(
            StringBuilder builder,
            String declaringClass,
            String methodName,
            String fileName,
            int lineNumber
    ) {
        builder.append('{');
        builder.append("\"declaringClass\":");
        appendJsonString(builder, declaringClass);
        builder.append(",\"methodName\":");
        appendJsonString(builder, methodName);
        builder.append(",\"fileName\":");
        appendJsonString(builder, fileName);
        builder.append(",\"lineNumber\":").append(lineNumber);
        builder.append('}');
    }

    private static void appendCompactNodes(StringBuilder builder, List<CompletedNode> nodes, long occurredAtMs, boolean traceError,
                                           IoCapture ioCapture) {
        appendFieldName(builder, "n");
        builder.append('[');
        for (int i = 0; i < nodes.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }

            CompletedNode node = nodes.get(i);
            builder.append('{');
            builder.append("\"i\":").append(node.getCallId());
            builder.append(",\"p\":").append(node.getParentCallId());
            builder.append(",\"m\":").append(node.getMethodId());
            builder.append(",\"st\":");
            appendJsonString(builder, formatNodeTime(occurredAtMs, node.getStartOffsetMs()));
            builder.append(",\"et\":");
            appendJsonString(builder, formatNodeTime(occurredAtMs, node.getEndOffsetMs()));
            appendIo(builder, node, ioCapture, IoKeys.COMPACT);
            appendCompactSql(builder, node.getSqlPayloads(), traceError);
            builder.append('}');
        }
        builder.append(']');
    }

    private static void appendVerboseNodes(StringBuilder builder, List<CompletedNode> nodes, long occurredAtMs, boolean traceError,
                                           IoCapture ioCapture) {
        appendFieldName(builder, "nodes");
        builder.append('[');
        for (int i = 0; i < nodes.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }

            CompletedNode node = nodes.get(i);
            builder.append('{');
            builder.append("\"nodeId\":").append(node.getCallId());
            builder.append(",\"parentNodeId\":").append(node.getParentCallId());
            builder.append(",\"methodId\":").append(node.getMethodId());
            builder.append(",\"startedAt\":");
            appendJsonString(builder, formatNodeTime(occurredAtMs, node.getStartOffsetMs()));
            builder.append(",\"endedAt\":");
            appendJsonString(builder, formatNodeTime(occurredAtMs, node.getEndOffsetMs()));
            appendIo(builder, node, ioCapture, IoKeys.VERBOSE);
            appendVerboseSql(builder, node.getSqlPayloads(), traceError);
            builder.append('}');
        }
        builder.append(']');
    }

    private static boolean shouldWriteHttpStatus(RuntimeTraceContext context, boolean traceError) {
        return context.getHttpStatus() != null
                && (traceError || context.shouldEmitHttpStatus());
    }

    /** 입출력 키 이름. compact와 verbose는 이름만 다르고 규칙은 같다. pc(구조값) 내부 키는 두 모드가 같다. */
    private static final class IoKeys {
        static final IoKeys COMPACT = new IoKeys("pa", "pu", "rk", "rs", "pn", "pt", "pv", "pf", "pc");
        static final IoKeys VERBOSE = new IoKeys("params", "paramsUnavailable", "resultKind", "result",
                "name", "type", "value", "fields", "valueTree");

        final String params;
        final String paramsUnavailable;
        final String resultKind;
        final String result;
        final String name;
        final String type;
        final String value;
        final String fields;
        final String tree;

        private IoKeys(String params, String paramsUnavailable, String resultKind, String result,
                       String name, String type, String value, String fields, String tree) {
            this.params = params;
            this.paramsUnavailable = paramsUnavailable;
            this.resultKind = resultKind;
            this.result = result;
            this.name = name;
            this.type = type;
            this.value = value;
            this.fields = fields;
            this.tree = tree;
        }
    }

    /**
     * 노드 입출력. 수집한 trace(ioc 있음)에서만 rk를 쓴다. 입력은 수집했으면 인자 0개도 pa:[]로 쓰고,
     * 인자 참조가 없으면 pu:1을 쓴다. 출력 값(rs)은 rk=RETURNED이고 수집이 켜져 있을 때만 있다.
     */
    private static void appendIo(StringBuilder builder, CompletedNode node, IoCapture ioCapture, IoKeys keys) {
        if (node.isParamsCollected()) {
            appendFieldName(builder, keys.params);
            builder.append('[');
            List<TraceParam> params = node.getParams();
            for (int i = 0; i < params.size(); i++) {
                if (i > 0) {
                    builder.append(',');
                }
                appendParam(builder, params.get(i), keys);
            }
            builder.append(']');
        } else if (node.isParamsUnavailable()) {
            appendNumberField(builder, keys.paramsUnavailable, Integer.valueOf(1));
        }
        if (ioCapture != IoCapture.NONE && node.getResultKind() != null) {
            appendStringField(builder, keys.resultKind, node.getResultKind().name());
        }
        if (node.getResultParam() != null) {
            appendFieldName(builder, keys.result);
            appendParam(builder, node.getResultParam(), keys);
        }
    }

    private static void appendParam(StringBuilder builder, TraceParam param, IoKeys keys) {
        StringBuilder paramBuilder = new StringBuilder(128);
        paramBuilder.append('{');
        appendStringField(paramBuilder, keys.name, param.getName());
        appendStringField(paramBuilder, keys.type, param.getType());
        appendStringField(paramBuilder, keys.value, param.getValue());
        List<TraceParamField> fields = param.getFields();
        if (fields != null && !fields.isEmpty()) {
            appendFieldName(paramBuilder, keys.fields);
            paramBuilder.append('{');
            for (int i = 0; i < fields.size(); i++) {
                if (i > 0) {
                    paramBuilder.append(',');
                }
                TraceParamField field = fields.get(i);
                appendJsonString(paramBuilder, field.getName());
                paramBuilder.append(':');
                StringBuilder fieldBuilder = new StringBuilder(64);
                fieldBuilder.append('{');
                appendStringField(fieldBuilder, keys.type, field.getType());
                appendStringField(fieldBuilder, keys.value, field.getValue());
                fieldBuilder.append('}');
                paramBuilder.append(fieldBuilder);
            }
            paramBuilder.append('}');
        }
        if (param.getTree() != null) {
            appendFieldName(paramBuilder, keys.tree);
            appendTree(paramBuilder, param.getTree());
        }
        paramBuilder.append('}');
        builder.append(paramBuilder);
    }

    /** 구조값: k(종류)·t(타입)·v(값)·n(전체 크기)·cut(잘림)·f(필드)·e(원소, Map은 key·val 쌍). */
    private static void appendTree(StringBuilder builder, ValueNode node) {
        StringBuilder nodeBuilder = new StringBuilder(64);
        nodeBuilder.append('{');
        appendStringField(nodeBuilder, "k", node.getKind());
        if (node.getType() != null) {
            appendStringField(nodeBuilder, "t", node.getType());
        }
        if (ValueNode.V.equals(node.getKind())) {
            appendStringField(nodeBuilder, "v", node.getValue());
        }
        if (node.getSize() >= 0) {
            appendNumberField(nodeBuilder, "n", Integer.valueOf(node.getSize()));
        }
        if (node.isCut()) {
            appendNumberField(nodeBuilder, "cut", Integer.valueOf(1));
        }
        if (!node.getFields().isEmpty()) {
            appendFieldName(nodeBuilder, "f");
            nodeBuilder.append('{');
            boolean first = true;
            for (Map.Entry<String, ValueNode> entry : node.getFields().entrySet()) {
                if (!first) {
                    nodeBuilder.append(',');
                }
                first = false;
                appendJsonString(nodeBuilder, entry.getKey());
                nodeBuilder.append(':');
                appendTree(nodeBuilder, entry.getValue());
            }
            nodeBuilder.append('}');
        }
        if (ValueNode.LIST.equals(node.getKind())) {
            appendFieldName(nodeBuilder, "e");
            nodeBuilder.append('[');
            List<ValueNode> elements = node.getElements();
            for (int i = 0; i < elements.size(); i++) {
                if (i > 0) {
                    nodeBuilder.append(',');
                }
                appendTree(nodeBuilder, elements.get(i));
            }
            nodeBuilder.append(']');
        } else if (ValueNode.MAP.equals(node.getKind())) {
            appendFieldName(nodeBuilder, "e");
            nodeBuilder.append('[');
            List<ValueNode[]> entries = node.getEntries();
            for (int i = 0; i < entries.size(); i++) {
                if (i > 0) {
                    nodeBuilder.append(',');
                }
                nodeBuilder.append("{\"key\":");
                appendTree(nodeBuilder, entries.get(i)[0]);
                nodeBuilder.append(",\"val\":");
                appendTree(nodeBuilder, entries.get(i)[1]);
                nodeBuilder.append('}');
            }
            nodeBuilder.append(']');
        }
        nodeBuilder.append('}');
        builder.append(nodeBuilder);
    }

    private static String formatNodeTime(long occurredAtMs, long offsetMs) {
        return NODE_TIME_FORMAT.format(Instant.ofEpochMilli(occurredAtMs + offsetMs));
    }

    private static void appendStringField(StringBuilder builder, String key, String value) {
        appendFieldName(builder, key);
        appendJsonString(builder, value);
    }

    private static void appendOptionalStringField(StringBuilder builder, String key, String value) {
        if (value == null || value.trim().length() == 0) {
            return;
        }
        appendStringField(builder, key, value.trim());
    }

    private static void appendJsonString(StringBuilder builder, String value) {
        if (value == null) {
            builder.append("null");
            return;
        }

        builder.append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '\\':
                    builder.append("\\\\");
                    break;
                case '"':
                    builder.append("\\\"");
                    break;
                case '\n':
                    builder.append("\\n");
                    break;
                case '\r':
                    builder.append("\\r");
                    break;
                case '\t':
                    builder.append("\\t");
                    break;
                default:
                    if (ch < 0x20) {
                        builder.append("\\u");
                        String hex = Integer.toHexString(ch);
                        for (int j = hex.length(); j < 4; j++) {
                            builder.append('0');
                        }
                        builder.append(hex);
                    } else {
                        builder.append(ch);
                    }
                    break;
            }
        }
        builder.append('"');
    }

    private static void appendNumberField(StringBuilder builder, String key, Number value) {
        appendFieldName(builder, key);
        if (value == null) {
            builder.append("null");
        } else {
            builder.append(value);
        }
    }

    private static void appendBooleanField(StringBuilder builder, String key, boolean value) {
        appendFieldName(builder, key);
        builder.append(value);
    }

    // 유닛2: SQL payload는 e:true(exception/slow) trace에만 출력한다(traceError). e:false면 미출력.
    // 키는 trace v2 §5-3: compact q/qs/qb/qe/qr. bind는 typed object({i,s,vc,v,t,n}).
    // errorClass는 trace에 출력하지 않는다(실패 여부는 요청 err{}가 담당). rowCount null이면 qr 생략.
    private static void appendCompactSql(StringBuilder builder, List<TraceSql> sqlPayloads, boolean traceError) {
        if (!traceError || sqlPayloads == null || sqlPayloads.isEmpty()) {
            return;
        }
        appendFieldName(builder, "q");
        builder.append('[');
        for (int i = 0; i < sqlPayloads.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            TraceSql sql = sqlPayloads.get(i);
            StringBuilder sqlBuilder = new StringBuilder(128);
            sqlBuilder.append('{');
            appendStringField(sqlBuilder, "qs", sql.getStatement());
            appendCompactBinds(sqlBuilder, sql.getBinds());
            appendFieldName(sqlBuilder, "qe");
            sqlBuilder.append(sql.getElapsedMs());
            if (sql.getRowCount() != null) {
                appendFieldName(sqlBuilder, "qr");
                sqlBuilder.append(sql.getRowCount().longValue());
            }
            sqlBuilder.append('}');
            builder.append(sqlBuilder);
        }
        builder.append(']');
    }

    private static void appendCompactBinds(StringBuilder builder, List<TraceSqlBind> binds) {
        appendFieldName(builder, "qb");
        builder.append('[');
        if (binds != null) {
            for (int i = 0; i < binds.size(); i++) {
                if (i > 0) {
                    builder.append(',');
                }
                TraceSqlBind bind = binds.get(i);
                StringBuilder bindBuilder = new StringBuilder(64);
                bindBuilder.append('{');
                appendFieldName(bindBuilder, "i");
                bindBuilder.append(bind.getIndex());
                appendStringField(bindBuilder, "s", bind.getSetter());
                if (!bind.isNullValue()) {
                    appendStringField(bindBuilder, "vc", bind.getValueClassName());
                    appendStringField(bindBuilder, "v", bind.getValueText());
                }
                if (bind.getSqlType() != null) {
                    appendFieldName(bindBuilder, "t");
                    bindBuilder.append(bind.getSqlType().intValue());
                }
                appendFieldName(bindBuilder, "n");
                bindBuilder.append(bind.isNullValue());
                bindBuilder.append('}');
                builder.append(bindBuilder);
            }
        }
        builder.append(']');
    }

    private static void appendVerboseSql(StringBuilder builder, List<TraceSql> sqlPayloads, boolean traceError) {
        if (!traceError || sqlPayloads == null || sqlPayloads.isEmpty()) {
            return;
        }
        appendFieldName(builder, "sql");
        builder.append('[');
        for (int i = 0; i < sqlPayloads.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            TraceSql sql = sqlPayloads.get(i);
            StringBuilder sqlBuilder = new StringBuilder(160);
            sqlBuilder.append('{');
            appendStringField(sqlBuilder, "statement", sql.getStatement());
            appendVerboseBinds(sqlBuilder, sql.getBinds());
            appendFieldName(sqlBuilder, "elapsedMs");
            sqlBuilder.append(sql.getElapsedMs());
            if (sql.getRowCount() != null) {
                appendFieldName(sqlBuilder, "rowCount");
                sqlBuilder.append(sql.getRowCount().longValue());
            }
            sqlBuilder.append('}');
            builder.append(sqlBuilder);
        }
        builder.append(']');
    }

    private static void appendVerboseBinds(StringBuilder builder, List<TraceSqlBind> binds) {
        appendFieldName(builder, "binds");
        builder.append('[');
        if (binds != null) {
            for (int i = 0; i < binds.size(); i++) {
                if (i > 0) {
                    builder.append(',');
                }
                TraceSqlBind bind = binds.get(i);
                StringBuilder bindBuilder = new StringBuilder(96);
                bindBuilder.append('{');
                appendFieldName(bindBuilder, "index");
                bindBuilder.append(bind.getIndex());
                appendStringField(bindBuilder, "setter", bind.getSetter());
                if (!bind.isNullValue()) {
                    appendStringField(bindBuilder, "valueClass", bind.getValueClassName());
                    appendStringField(bindBuilder, "value", bind.getValueText());
                }
                if (bind.getSqlType() != null) {
                    appendFieldName(bindBuilder, "sqlType");
                    bindBuilder.append(bind.getSqlType().intValue());
                }
                appendFieldName(bindBuilder, "nullValue");
                bindBuilder.append(bind.isNullValue());
                bindBuilder.append('}');
                builder.append(bindBuilder);
            }
        }
        builder.append(']');
    }

    private static void appendFieldName(StringBuilder builder, String key) {
        if (builder.length() > 1) {
            builder.append(',');
        }
        builder.append('"').append(key).append("\":");
    }
}
