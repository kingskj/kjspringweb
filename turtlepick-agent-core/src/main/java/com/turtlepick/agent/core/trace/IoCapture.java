package com.turtlepick.agent.core.trace;

/** trace 단위 입출력 수집 상태(ioc). NONE은 정상 trace라 값을 만들지 않은 상태다. */
public enum IoCapture {
    NONE,
    ON,
    OFF
}
