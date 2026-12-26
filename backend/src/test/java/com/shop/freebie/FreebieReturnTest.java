package com.shop.freebie;

import com.shop.order.domain.OrderShipmentItem;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class FreebieReturnTest {
    @Test void partialReturnKeepsGiftAndFullReturnDeductsOnlyUnreturnedQuantityAtSnapshotValue() {
        var gifts = mock(FreebieFulfillmentMapper.class); var mapper = mock(FreebieReturnMapper.class);
        var service = new FreebieReturnService(gifts, mapper, null, null, null);
        var gift = new FreebieFulfillmentMapper.Gift(); gift.freebieQty = 2; gift.freebieUnitValueAmt = 5000; gift.freebieReservationStatusCd = "SHIPPED";
        when(gifts.findGift(1)).thenReturn(gift);
        var item = new OrderShipmentItem(); item.orderItemId = 7; item.orderQty = 2;
        assertThat(service.plan(1, List.of(item), 7, 1, null, null).deduction()).isZero();
        assertThat(service.plan(1, List.of(item), 7, 2, 1, 0).deduction()).isEqualTo(5000);
        assertThat(service.plan(1, List.of(item), 7, 2, 0, 0).deduction()).isEqualTo(10000);
        assertThatThrownBy(() -> service.plan(1, List.of(item), 7, 2, 3, 0)).isInstanceOf(RuntimeException.class);
    }
    @Test void allEndedRecheckDoesNotReleaseOnPartialCancellation() {
        var mapper = mock(FreebieFulfillmentMapper.class); var stocks = mock(FreebieStockMapper.class);
        var service = new FreebieFulfillmentService(mapper, stocks, null);
        when(mapper.allEnded(1)).thenReturn(false);
        service.releaseIfAllEnded(1, java.time.LocalDateTime.now());
        verify(mapper, never()).findGift(anyLong()); verifyNoInteractions(stocks);
    }
}
