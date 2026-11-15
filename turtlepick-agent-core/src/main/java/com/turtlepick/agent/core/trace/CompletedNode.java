package com.turtlepick.agent.core.trace;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class CompletedNode {

    private final int callId;
    private final int parentCallId;
    private final int methodId;
    private final String fqcnMethod;
    private final long startOffsetMs;
    private final long endOffsetMs;
    private final Object[] args;
    private final List<TraceSql> sqlPayloads;
    private final ResultKind resultKind;
    private final Object result;
    private List<TraceParam> params = Collections.emptyList();
    private boolean paramsCollected;
    private boolean paramsUnavailable;
    private TraceParam resultParam;

    public CompletedNode(
            int callId,
            int parentCallId,
            int methodId,
            String fqcnMethod,
            long startOffsetMs,
            long endOffsetMs,
            Object[] args,
            List<TraceSql> sqlPayloads
    ) {
        this(callId, parentCallId, methodId, fqcnMethod, startOffsetMs, endOffsetMs, args, sqlPayloads, null, null);
    }

    public CompletedNode(
            int callId,
            int parentCallId,
            int methodId,
            String fqcnMethod,
            long startOffsetMs,
            long endOffsetMs,
            Object[] args,
            List<TraceSql> sqlPayloads,
            ResultKind resultKind,
            Object result
    ) {
        this.resultKind = resultKind;
        this.result = result;
        this.callId = callId;
        this.parentCallId = parentCallId;
        this.methodId = methodId;
        this.fqcnMethod = fqcnMethod;
        this.startOffsetMs = startOffsetMs;
        this.endOffsetMs = endOffsetMs;
        this.args = args;
        this.sqlPayloads = sqlPayloads == null || sqlPayloads.isEmpty()
                ? Collections.<TraceSql>emptyList()
                : Collections.unmodifiableList(new ArrayList<TraceSql>(sqlPayloads));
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

    public long getStartOffsetMs() {
        return startOffsetMs;
    }

    public long getEndOffsetMs() {
        return endOffsetMs;
    }

    public Object[] getArgs() {
        return args;
    }

    public List<TraceSql> getSqlPayloads() {
        return sqlPayloads;
    }

    public void attachParams(List<TraceParam> value) {
        markParamsCollected(value);
    }

    /** 입력을 수집했다. 인자가 0개면 빈 목록이며 pa:[]로 기록된다. */
    public void markParamsCollected(List<TraceParam> value) {
        this.params = value == null || value.isEmpty()
                ? Collections.<TraceParam>emptyList()
                : Collections.unmodifiableList(new ArrayList<TraceParam>(value));
        this.paramsCollected = true;
        this.paramsUnavailable = false;
    }

    /** 인자가 있는 메서드인데 인자 참조를 받지 못했다(pu:1). */
    public void markParamsUnavailable() {
        this.params = Collections.emptyList();
        this.paramsCollected = false;
        this.paramsUnavailable = true;
    }

    public void attachResult(TraceParam value) {
        this.resultParam = value;
    }

    public boolean isParamsCollected() {
        return paramsCollected;
    }

    public boolean isParamsUnavailable() {
        return paramsUnavailable;
    }

    public ResultKind getResultKind() {
        return resultKind;
    }

    public Object getResult() {
        return result;
    }

    public TraceParam getResultParam() {
        return resultParam;
    }

    public List<TraceParam> getParams() {
        return params;
    }

}
