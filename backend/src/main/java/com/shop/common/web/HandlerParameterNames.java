package com.shop.common.web;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.MethodParameter;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;

import java.util.List;

/**
 * 컨트롤러 인자 이름을 요청을 받기 전에 모두 읽어 둔다 (STB-40).
 * Spring 7.1.0 MethodParameter.getParameterName()은 이름 칸을 먼저 읽고 탐색기 칸을 나중에 읽는데, 다른 스레드가 그 사이에 이름을 채우고
 * 탐색기를 비우면 null을 돌려준다. 그래서 기동 뒤 같은 API의 첫 요청 두 건이 겹치면 한쪽이
 * "Name for argument of type [...] not specified ... '-parameters'" 오류(500)가 났다. 이름이 이미 있으면 그 경로를 타지 않는다.
 * 웹 서버가 포트를 열기 전(모든 싱글턴을 만든 직후)에 돈다.
 */
@Component
public class HandlerParameterNames implements SmartInitializingSingleton {

    private final List<RequestMappingInfoHandlerMapping> mappings;

    public HandlerParameterNames(List<RequestMappingInfoHandlerMapping> mappings) {
        this.mappings = mappings;
    }

    @Override
    public void afterSingletonsInstantiated() {
        ParameterNameDiscoverer names = new DefaultParameterNameDiscoverer();
        for (RequestMappingInfoHandlerMapping m : mappings)
            m.getHandlerMethods().values().forEach(h -> resolve(h, names));
    }

    /** 요청마다 만드는 HandlerMethod 복사본도 이 인자 배열을 함께 쓴다 */
    static void resolve(HandlerMethod h, ParameterNameDiscoverer names) {
        for (MethodParameter p : h.getMethodParameters()) {
            p.initParameterNameDiscovery(names);
            p.getParameterName();
        }
    }
}
