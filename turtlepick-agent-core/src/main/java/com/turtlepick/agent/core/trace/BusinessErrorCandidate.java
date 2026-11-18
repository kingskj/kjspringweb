package com.turtlepick.agent.core.trace;

final class BusinessErrorCandidate {

    private final int callId;
    private final String fqcnMethod;
    private final ErrorMeta errorMeta;
    private final Throwable throwable;

    BusinessErrorCandidate(int callId, String fqcnMethod, ErrorMeta errorMeta, Throwable throwable) {
        this.callId = callId;
        this.fqcnMethod = fqcnMethod;
        this.errorMeta = errorMeta;
        this.throwable = throwable;
    }

    int getCallId() {
        return callId;
    }

    String getFqcnMethod() {
        return fqcnMethod;
    }

    ErrorMeta getErrorMeta() {
        return errorMeta;
    }

    Throwable getThrowable() {
        return throwable;
    }
}
