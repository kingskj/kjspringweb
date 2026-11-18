package com.kjweb.turtlepick.probe;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * TurtlePick 원문보기 검증용. 예외가 DispatcherServlet.doDispatch 밖으로 나가는 경로를 만든다.
 * GlobalExceptionHandler(assignableTypes)와 ApiExceptionHandler(@RestController 대상) 어디에도 걸리지 않도록
 * 일반 @Controller + @ResponseBody로 둔다.
 */
@Controller
@ConditionalOnProperty(name = "tp.probe.enabled", havingValue = "true")
public class TurtlepickEscapeProbeController {

    @GetMapping("/tp-scenario/escape")
    @ResponseBody
    public String escape() {
        try {
            throw new IllegalArgumentException("escape probe cause");
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("escape probe wrapped", e);
        }
    }
}
