package com.shop.common.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** DB와 앱 없이 */
class BodyLimitAdviceTest {

    static final int OWN = 100;
    static final AtomicInteger HANDLED = new AtomicInteger();

    @RestController
    static class Api {
        @PostMapping("/own/{id}")
        @BodyLimit(OWN)
        int own(@RequestBody(required = false) Map<String, Object> body) { return size(body); }

        @PostMapping("/default")
        int common(@RequestBody Map<String, Object> body) { return size(body); }

        private static int size(Map<String, Object> b) {
            HANDLED.incrementAndGet();
            return b == null ? 0 : ((String) b.get("a")).length();
        }
    }

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new Api()).setControllerAdvice(new BodyLimitAdvice(), new GlobalExceptionHandler()).build();
        HANDLED.set(0);
    }

    /** 전체가 bytes 바이트인 JSON. told는 요청이 알리는 길이, -1이면 알리지 않음 */
    private int post(String path, int bytes, long told) throws Exception {
        String json = bytes == 0 ? "" : "{\"a\":\"" + "x".repeat(bytes - 8) + "\"}";
        assertThat(json).hasSize(bytes);
        return mvc.perform(context -> {
            MockHttpServletRequest r = new MockHttpServletRequest(context, "POST", path) {
                @Override public int getContentLength() { return (int) told; }
                @Override public long getContentLengthLong() { return told; }
            };
            r.setPathInfo(path);
            r.setContentType(MediaType.APPLICATION_JSON_VALUE);
            r.setContent(json.getBytes());
            if (told >= 0) r.addHeader("Content-Length", told);
            return r;
        }).andReturn().getResponse().getStatus();
    }

    @Test
    @DisplayName("본문이 한도까지는 처리하고 1바이트라도 넘으면 처리하지 않고 413. 길이를 알리지 않거나 다르게 알려도 읽은 크기로 센다")
    void ownLimit() throws Exception {
        assertThat(post("/own/1", OWN, OWN)).isEqualTo(200);
        assertThat(post("/own/1", OWN, -1)).isEqualTo(200);
        assertThat(post("/own/1", 0, 0)).as("본문 없음").isEqualTo(200);
        assertThat(HANDLED.getAndSet(0)).isEqualTo(3);
        for (long told : new long[]{OWN + 1, -1, 10}) assertThat(post("/own/1", OWN + 1, told)).as("알린 길이 " + told).isEqualTo(413);
        assertThat(HANDLED.get()).isZero();
    }

    @Test
    @DisplayName("한도를 따로 적지 않은 API는 기본 한도")
    void defaultLimit() throws Exception {
        assertThat(post("/default", BodyLimitAdvice.DEFAULT_BYTES, -1)).isEqualTo(200);
        assertThat(post("/default", BodyLimitAdvice.DEFAULT_BYTES + 1, -1)).isEqualTo(413);
    }
}
