package com.turtlepick.agent.core.trace;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MethodFrame {

    private final int callId;
    private final int parentCallId;
    private final int methodId;
    private final String fqcnMethod;
    private final long startNanoTime;
    private final Object[] args;
    // SQL attach 자격은 frame 생성 경로로 결정한다: Repository(enterInterfaceMethod) /
    // Mapper(enterDeclaredInterfaceMethod) frame만 true. 일반 method probe(Controller/Service)는 false.
    // registry id-set(declaredMethods 전체 적재) 판정은 Service까지 오염시켜 폐기했다.
    private final boolean sqlAttachAllowed;
    // 프록시 invoke()는 대상이 void여도 Object를 반환하므로, 대상 Method의 선언 반환형으로 VOID를 판정한다.
    private final boolean declaredVoid;
    private final List<TraceSql> sqlPayloads = new ArrayList<TraceSql>();
    private ResultKind resultKind;
    private Object result;

    public MethodFrame(int callId, int parentCallId, int methodId, String fqcnMethod, long startNanoTime, Object[] args, boolean sqlAttachAllowed) {
        this(callId, parentCallId, methodId, fqcnMethod, startNanoTime, args, sqlAttachAllowed, false);
    }

    public MethodFrame(int callId, int parentCallId, int methodId, String fqcnMethod, long startNanoTime, Object[] args,
                       boolean sqlAttachAllowed, boolean declaredVoid) {
        this.declaredVoid = declaredVoid;
        this.callId = callId;
        this.parentCallId = parentCallId;
        this.methodId = methodId;
        this.fqcnMethod = fqcnMethod;
        this.startNanoTime = startNanoTime;
        this.args = args;
        this.sqlAttachAllowed = sqlAttachAllowed;
    }

    public boolean isSqlAttachAllowed() {
        return sqlAttachAllowed;
    }

    public int getCallId() {
        return callId;
    }

    public int getParentCallId() {
        return parentCallId;
    }

    public int getMethodId() {
        return methodId;
    }

    public String getFqcnMethod() {
        return fqcnMethod;
    }

    public long getStartNanoTime() {
        return startNanoTime;
    }

    public Object[] getArgs() {
        return args;
    }

    /** 값 반환 종료. 값은 참조만 보관하고, 문자열·구조 변환은 trace를 내보낼 때(오류·slow)만 한다. */
    void recordReturn(Object value) {
        if (declaredVoid) {
            resultKind = ResultKind.VOID;
            return;
        }
        if (value == null) {
            resultKind = ResultKind.RETURNED_NULL;
            return;
        }
        resultKind = ResultKind.RETURNED;
        result = value;
    }

    void recordVoid() {
        resultKind = ResultKind.VOID;
    }

    void recordThrow() {
        resultKind = ResultKind.THREW;
    }

    public ResultKind getResultKind() {
        return resultKind;
    }

    public Object getResult() {
        return result;
    }

    public boolean appendSql(TraceSql sql, int perNodeLimit) {
        if (sql == null || perNodeLimit <= 0 || sqlPayloads.size() >= perNodeLimit) {
            return false;
        }
        sqlPayloads.add(sql);
        return true;
    }

    public List<TraceSql> snapshotSqlPayloads() {
        if (sqlPayloads.isEmpty()) {
            return Collections.emptyList();
        }
        return new ArrayList<TraceSql>(sqlPayloads);
    }

    public int getSqlPayloadCount() {
        return sqlPayloads.size();
    }
}
