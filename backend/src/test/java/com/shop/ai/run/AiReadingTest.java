package com.shop.ai.run;

import com.shop.ai.run.AiReading.Call;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 저장된 기록만으로 도우미가 자료를 읽었는지 정하기 (STB-158 HX-32) */
class AiReadingTest {

    private static final String DONE = "SUCCEEDED", SOME = "PARTIALLY_SUCCEEDED";

    private static Call ok(int sn, String tool, int cnt) { return new Call(sn, tool, "SUCCEEDED", null, null, cnt, null); }

    private static Call failed(int sn, String tool) { return new Call(sn, tool, "FAILED", null, "QUERY_FAILED", null, null); }

    private static Call rejected(int sn, String tool, String why) { return new Call(sn, tool, "REJECTED", why, null, null, null); }

    @Test
    @DisplayName("다섯 상태: 조회하지 않음, 실패, 0건, 일부, 모두. 글을 만들었는지는 따로다")
    void five() {
        assertThat(AiReading.of(SOME, List.of())).isEqualTo(new AiReading("NOT_READ", "DONE", List.of()));
        assertThat(AiReading.of(SOME, List.of(rejected(1, "UNKNOWN", "TOOL"))).state()).as("없는 도구를 부른 것은 조회가 아니다").isEqualTo("NOT_READ");
        assertThat(AiReading.of(SOME, List.of(failed(1, "stock_search")))).isEqualTo(new AiReading("FAILED", "DONE", List.of("재고 (조회 실패)")));
        assertThat(AiReading.of(DONE, List.of(ok(1, "stock_search", 0)))).isEqualTo(new AiReading("EMPTY", "DONE", List.of()));
        assertThat(AiReading.of(SOME, List.of(ok(1, "shipment_stalls", 3), rejected(2, "stock_search", "PERMISSION")))).isEqualTo(new AiReading("PARTIAL", "DONE", List.of("재고 (볼 권한 없음)")));
        assertThat(AiReading.of(DONE, List.of(rejected(1, "stock_search", "ARGUMENT"), ok(2, "stock_search", 4)))).isEqualTo(new AiReading("COMPLETE", "DONE", List.of()));
        assertThat(AiReading.of("FAILED", List.of(ok(1, "stock_search", 4)))).as("자료는 읽었고 글은 만들지 못함").isEqualTo(new AiReading("COMPLETE", "FAILED", List.of()));
        assertThat(AiReading.of("RUNNING", List.of(ok(1, "stock_search", 4)))).isNull();
    }

    @Test
    @DisplayName("권한이 없어 빠진 것과 찾지 못한 번호는 0건이 아니다. 담당 밖인지 없는 번호인지는 구별해 주지 않는다")
    void notSeen() {
        AiReading none = AiReading.of(SOME, List.of(ok(1, "price_request", 0)));
        assertThat(none.state()).isEqualTo("FAILED");
        assertThat(none.reasons()).singleElement().asString().endsWith("(그 번호를 찾지 못함: 없거나 담당 밖)");
        assertThat(AiReading.of(SOME, List.of(ok(1, "price_request", 0), ok(2, "price_requests", 2))).state()).isEqualTo("PARTIAL");
        Call some = new Call(1, "style_facts", "SUCCEEDED", null, null, 3, "{\"menus\":[\"INV_STOCK\",\"SYS_STAT_PRODUCT\"],\"warehouses\":[1]}"), all = new Call(1, "style_facts", "SUCCEEDED", null, null, 3, "{\"menus\":[\"INV_STOCK\",\"SYS_STAT_PRODUCT\"],\"warehouses\":\"ALL\"}");
        assertThat(AiReading.of(SOME, List.of(some)).reasons()).singleElement().asString().contains("볼 권한이 있는 것만");
        assertThat(AiReading.of(DONE, List.of(all)).state()).isEqualTo("COMPLETE");
    }
}
