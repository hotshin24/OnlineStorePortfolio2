package com.shop.freebie;

import com.shop.closing.ClosingLedgerGuard;
import com.shop.inventory.InventoryPolicy;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class FreebieStockServiceTest {
    @Test void monthIsLockedBeforeStockToAvoidClosingDeadlock() {
        var mapper = mock(FreebieStockMapper.class);
        var closing = mock(ClosingLedgerGuard.class);
        var stock = new FreebieStockMapper.Stock(); stock.normalQty = 1;
        when(mapper.lockStock(1)).thenReturn(stock);
        var service = new FreebieStockService(mapper, closing, mock(InventoryPolicy.class), Clock.systemUTC());
        service.count(1, new FreebieStockService.Count(1, 0, 1, 0, "INPUT_ERROR", "재확인", null), 1);
        var order = inOrder(closing, mapper);
        order.verify(closing).requireOpen(any(), eq("FREEBIE_LEDGER_REASON"), eq("STOCKTAKE_ADJUSTMENT"));
        order.verify(mapper).lockStock(1);
    }
    @Test void reservedStockCannotBeRemovedByCount() {
        var mapper = mock(FreebieStockMapper.class);
        var stock = new FreebieStockMapper.Stock(); stock.normalQty = 5; stock.reservedQty = 4;
        when(mapper.lockStock(1)).thenReturn(stock);
        var service = new FreebieStockService(mapper, mock(ClosingLedgerGuard.class), mock(InventoryPolicy.class), Clock.systemUTC());
        assertThatThrownBy(() -> service.count(1, new FreebieStockService.Count(5, 0, 3, 0, "LOSS", "실사", null), 1)).hasMessageContaining("예약");
        verify(mapper, never()).addQty(any());
    }
}
