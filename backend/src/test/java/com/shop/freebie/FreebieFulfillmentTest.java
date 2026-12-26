package com.shop.freebie;

import com.shop.freebie.FreebieFulfillmentMapper.Gift;
import com.shop.freebie.FreebieStockMapper.Stock;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 실제 MySQL 경합은 31/34 검증 대상이며, 여기서는 조건부 쓰기의 중복 방지를 확인한다. */
class FreebieFulfillmentTest {
    private final FreebieFulfillmentMapper mapper = mock(FreebieFulfillmentMapper.class);
    private final FreebieStockMapper stocks = mock(FreebieStockMapper.class);
    private final FreebieStockService ledger = mock(FreebieStockService.class);
    private final FreebieFulfillmentService service = new FreebieFulfillmentService(mapper, stocks, ledger);
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 26, 15, 0);

    private Gift gift() {
        Gift g = new Gift(); g.orderId = 1; g.freebieStockId = 5; g.freebieItemId = 7; g.freebieQty = 2; g.warehouseId = 3;
        g.freebieReservationStatusCd = "RESERVED";
        when(mapper.findGift(1)).thenReturn(g);
        Stock s = new Stock(); s.freebieStockId = 5L; s.freebieItemId = 7; s.warehouseId = 3; s.reservedQty = 2; s.normalQty = 2;
        when(stocks.lockStock(5)).thenReturn(s);
        return g;
    }
    @Test void cancelReleasesReservationOnlyOnce() {
        gift(); when(mapper.changeStatus(eq(1L), eq("RELEASED"), eq(now), any())).thenReturn(1, 0);
        when(stocks.addQty(any())).thenReturn(1);
        service.release(1, now); service.release(1, now);
        verify(stocks, times(1)).addQty(argThat(s -> s.reservedDelta == -2 && s.normalDelta == 0));
    }
    @Test void shipmentWinsAgainstLateCancel() {
        Gift g = gift(); g.freebieReservationStatusCd = "SHIPPED";
        service.release(1, now);
        verifyNoInteractions(stocks, ledger);
    }
    @Test void duplicateShipmentDoesNotPostTwice() {
        gift(); when(mapper.changeStatus(eq(1L), eq("SHIPPED"), eq(now), any())).thenReturn(1, 0);
        service.ship(1, 3, 11, 12, 2, now); service.ship(1, 3, 11, 12, 2, now);
        verify(ledger, times(1)).post(any(), argThat(l -> l.normalDeltaQty == -2 && l.shipmentId == 11), eq(-2));
    }
    @Test void partialGiftShipmentIsRejectedBeforeAnyMutation() {
        gift(); assertThatThrownBy(() -> service.ship(1, 3, 11, 12, 1, now)).isInstanceOf(RuntimeException.class);
        verify(mapper, never()).changeStatus(anyLong(), anyString(), any(), any());
    }
    @Test void duplicateFollowUpUsesOneStableKey() {
        gift(); when(mapper.firstProductShipped(1)).thenReturn(true);
        when(mapper.findOpenGiftRequest(1)).thenReturn(null);
        service.ensureFollowUp(1, now); service.ensureFollowUp(1, now);
        verify(mapper, times(2)).insertFollowUp(eq(1L), eq("FREEBIE:1:1"), eq(now), any());
    }
    @Test void releasedGiftNeverCreatesFollowUp() {
        Gift g = gift(); g.freebieReservationStatusCd = "RELEASED";
        service.ensureFollowUp(1, now);
        verify(mapper, never()).insertFollowUp(anyLong(), anyString(), any(), any());
    }
}
