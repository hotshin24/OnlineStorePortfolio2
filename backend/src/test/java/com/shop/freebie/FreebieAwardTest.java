package com.shop.freebie;

import com.shop.promotion.domain.PromotionRows.Policy;
import com.shop.promotion.service.DiscountBudgetService;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class FreebieAwardTest {
    @Test void lastUnitIsReservedOnlyForFirstOrderAndSecondOrderContinuesWithoutGift() {
        var mapper = mock(FreebieAwardMapper.class); var stocks = mock(FreebieStockMapper.class);
        var budget = mock(DiscountBudgetService.class);
        var service = new FreebieAwardService(mapper, null, stocks, null, null, budget);
        var p = new Policy(); p.discountPolicyId = 4L; p.freebieQty = 1;
        var item = new FreebieRows.Item(); item.freebieItemId = 7L; item.freebieValueAmt = 1000;
        var plan = new FreebieAwardService.Plan(List.of(new FreebieAwardService.Candidate(p, item, null)));
        var stock = new FreebieStockMapper.Stock(); stock.freebieStockId = 8L; stock.freebieItemId = 7; stock.normalQty = 1; stock.freebieIssueStatusCd = "ACTIVE";
        when(mapper.stockIds(List.of(7L))).thenReturn(List.of(8L)); when(stocks.lockStock(8)).thenReturn(stock);
        when(budget.reserve(eq(4L), anyLong(), eq(1000L), isNull(), any())).thenReturn(true);
        when(stocks.reserve(eq(8L), eq(1), any())).thenAnswer(i -> { stock.reservedQty++; return 1; });
        var now = LocalDateTime.of(2026,12,26,15,0);
        assertThat(service.reserve(plan, 1, now)).isNull();
        assertThat(service.reserve(plan, 2, now)).contains("사은품 없이");
        verify(mapper, times(1)).save(any());
        assertThat(stock.reservedQty).isEqualTo(1);
    }
}
