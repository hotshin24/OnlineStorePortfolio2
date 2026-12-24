package com.shop.common;

import com.shop.common.web.HandlerParameterNames;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 컨트롤러 인자 이름 미리 읽기 (STB-40). DB 없이 돈다 */
class HandlerParameterNamesTest {

    @RestController
    static class Sample {
        @GetMapping("/sample/{id}")
        String get(@PathVariable long id, @RequestParam(required = false) Long warehouseId) { return ""; }
    }

    /** 늦게 온 요청이 탐색기를 비운 것과 같은 상태: 이름을 찾아 주지 않는다 */
    static final ParameterNameDiscoverer NOTHING = new ParameterNameDiscoverer() {
        @Override public String[] getParameterNames(Method m) { return null; }
        @Override public String[] getParameterNames(Constructor<?> c) { return null; }
    };

    @Test
    @DisplayName("기동 때 읽어 두면 요청용 HandlerMethod 복사본도 이름을 이미 갖고 있어, 탐색기가 비어도 null이 나오지 않는다")
    void namesAreResolvedBeforeRequests() {
        try (StaticWebApplicationContext ctx = new StaticWebApplicationContext()) {
            ctx.registerSingleton("sample", Sample.class);
            ctx.refresh();
            RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
            mapping.setApplicationContext(ctx);
            mapping.afterPropertiesSet();
            HandlerMethod h = mapping.getHandlerMethods().values().iterator().next();
            assertThat(names(new HandlerMethod(new Sample(), h.getMethod()))).as("미리 읽지 않은 인자").containsOnlyNulls();

            new HandlerParameterNames(List.of(mapping)).afterSingletonsInstantiated();
            assertThat(names(h.createWithResolvedBean())).containsExactly("id", "warehouseId");
        }
    }

    private static List<String> names(HandlerMethod h) {
        return Arrays.stream(h.getMethodParameters()).map(p -> {
            p.initParameterNameDiscovery(NOTHING);
            return p.getParameterName();
        }).toList();
    }
}
