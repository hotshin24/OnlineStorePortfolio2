package com.shop.payment.api;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookBodyLimitFilterTest {

    private final WebhookBodyLimitFilter filter = new WebhookBodyLimitFilter();

    /** length: 요청이 알리는 본문 길이. -1이면 알리지 않음 */
    private static MockHttpServletRequest post(String path, byte[] body, long length) {
        MockHttpServletRequest r = new MockHttpServletRequest("POST", path) {
            @Override public int getContentLength() { return (int) length; }
            @Override public long getContentLengthLong() { return length; }
        };
        r.setContent(body);
        return r;
    }

    @Test
    @DisplayName("웹훅 본문: 한도까지는 그대로 넘기고, 1바이트라도 넘으면 처리하지 않고 413. 길이를 알리지 않거나 작게 속여도 읽은 크기로 셈")
    void limit() throws Exception {
        byte[] ok = "가".repeat(WebhookBodyLimitFilter.MAX_BYTES / 3).getBytes(StandardCharsets.UTF_8), over = new byte[WebhookBodyLimitFilter.MAX_BYTES + 1];
        for (long told : new long[]{ok.length, -1}) {
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(post("/api/pg/webhooks/TOSS_PAYMENTS", ok, told), new MockHttpServletResponse(), chain);
            assertThat(chain.getRequest().getInputStream().readAllBytes()).isEqualTo(ok);
        }
        for (long told : new long[]{over.length, -1, 10}) {
            MockFilterChain chain = new MockFilterChain();
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(post("/api/pg/webhooks/TOSS_PAYMENTS", over, told), res, chain);
            assertThat(res.getStatus()).as("알린 길이 " + told).isEqualTo(413);
            assertThat(res.getContentAsString()).contains("CONTENT_TOO_LARGE");
            assertThat(chain.getRequest()).isNull();
        }
    }

    @Test
    @DisplayName("다른 주소의 본문은 읽지 않고 그대로 넘김")
    void others() throws Exception {
        MockHttpServletRequest r = post("/api/members/orders", new byte[WebhookBodyLimitFilter.MAX_BYTES + 1], -1);
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(r, new MockHttpServletResponse(), chain);
        assertThat(chain.getRequest()).isSameAs(r);
    }
}
