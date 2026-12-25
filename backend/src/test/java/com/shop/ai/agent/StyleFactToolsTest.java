package com.shop.ai.agent;

import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Talk;
import com.shop.product.service.StyleAdminService;
import com.shop.stat.service.SimulationService;
import com.shop.stat.service.SimulationService.Facts;
import com.shop.stat.service.SimulationService.SizeRow;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 볼 권한이 없는 것과 0건을 섞지 않는다 (HX-32) */
class StyleFactToolsTest {

    private static final String NO = "MW26FWCT101";
    private final SimulationService simulation = mock(SimulationService.class);
    private final StyleAdminService styles = mock(StyleAdminService.class, RETURNS_DEEP_STUBS);

    private Rows run(Facts facts) {
        when(simulation.factsVisible(7)).thenReturn(true);
        when(styles.list(anyLong(), any(), anyInt(), anyInt()).items()).thenReturn(List.of(Map.of("STYLE_NO", NO, "STYLE_ID", 1L)));
        when(simulation.facts(7, NO)).thenReturn(facts);
        return new StyleFactTools(simulation, styles).facts().query().run(new Call(new AiSubject.Admin(7, 1), Map.of("styleNo", NO), null, null, new Talk("", null)));
    }

    private static Facts facts(Long sold, Long orderable, boolean stockAllowed) {
        return new Facts("Coat", LocalDate.of(2026, 11, 26), LocalDate.of(2026, 12, 25), sold, sold == null ? null : 0, orderable, stockAllowed, List.of(new SizeRow("S-M", "Black", "M", 0, orderable == null ? null : 0L)));
    }

    @Test
    @DisplayName("재고와 판매를 둘 다 볼 수 없으면 0건이 아니라 권한 거절이다. 상품을 찾아보기 전에 정해, 있는 품번과 없는 품번의 답이 같다")
    void neither() {
        for (String no : List.of(NO, "MW26FWZZ999")) assertThatThrownBy(() -> new StyleFactTools(simulation, styles).facts().query().run(new Call(new AiSubject.Admin(7, 1), Map.of("styleNo", no), null, null, new Talk("", null)))).as(no).isInstanceOf(AiTool.NotPermitted.class);
        verifyNoInteractions(styles);
        verify(simulation, never()).facts(anyLong(), any());
    }

    @Test
    @DisplayName("값이 정말 0이면 거절이 아니라 0으로, 하나만 볼 수 없으면 볼 수 있는 것과 함께 없는 까닭을 준다")
    void zeroAndOne() {
        assertThat(run(facts(0L, 0L, true)).summary()).containsEntry("soldQty", 0L).containsEntry("orderableQty", 0L);
        Rows one = run(facts(3L, null, false));
        assertThat(one.rows()).hasSize(1);
        assertThat(one.conditions().get("note").toString()).contains("재고는 볼 권한이 없음");
    }
}
