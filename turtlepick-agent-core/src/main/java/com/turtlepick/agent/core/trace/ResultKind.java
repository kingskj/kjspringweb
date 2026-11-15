package com.turtlepick.agent.core.trace;

/** 노드 종료 방식. 값 반환·null 반환·void·예외 종료를 구분해 trace에 기록한다(rk). */
public enum ResultKind {
    RETURNED,
    RETURNED_NULL,
    VOID,
    THREW
}
