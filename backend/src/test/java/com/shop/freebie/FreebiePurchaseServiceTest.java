package com.shop.freebie;

import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.warehouse.mapper.ReceiptMapper;
import com.shop.warehouse.mapper.ReceiptRowMapper;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class FreebiePurchaseServiceTest {
    @Test void receiptCannotExceedPlan() {
        var mapper = mock(FreebiePurchaseMapper.class);
        var p = new FreebiePurchaseMapper.Plan(); p.freebieStockId = 1; p.plannedQty = 3; p.receivedQty = 2; p.inboundPlanStatusCd = "PARTIALLY_RECEIVED";
        when(mapper.lockPlan(1)).thenReturn(p);
        var service = new FreebiePurchaseService(mapper, mock(FreebieStockMapper.class), mock(FreebieStockService.class), mock(FreebieMapper.class),
                mock(ReceiptMapper.class), mock(ReceiptRowMapper.class), mock(NamedLock.class), mock(StatusHistory.class), Clock.systemUTC());
        assertThatThrownBy(() -> service.receive(1, new FreebiePurchaseService.Receive(2, 2, null, null))).hasMessageContaining("예정");
        verify(mapper, never()).updatePlan(any());
    }
}
