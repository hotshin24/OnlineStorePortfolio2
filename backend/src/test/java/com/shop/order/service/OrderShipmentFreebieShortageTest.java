package com.shop.order.service;

import com.shop.freebie.*;
import com.shop.order.domain.*;
import com.shop.order.mapper.OrderMapper;
import com.shop.order.discount.OrderCoupons;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import static org.mockito.Mockito.*;

class OrderShipmentFreebieShortageTest {
    private final OrderMapper mapper = mock(OrderMapper.class);
    private final FreebieFulfillmentMapper gifts = mock(FreebieFulfillmentMapper.class);
    private final FreebieStockMapper stocks = mock(FreebieStockMapper.class);
    private final FreebieFulfillmentService freebies = new FreebieFulfillmentService(gifts, stocks, null);
    private final OrderShipmentSupport service = new OrderShipmentSupport(mapper, mock(OrderSummaryWriter.class),
            mock(OrderNotices.class), null, null, null, mock(OrderCoupons.class), null, null,
            mock(DeliveryFeeRefundRule.class), freebies);
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 26, 18, 0);

    private OrderShipmentItem item(String status) {
        var item = new OrderShipmentItem(); item.orderItemId = 7; item.orderQty = 2; item.orderItemStatusCd = status;
        when(mapper.addItemShortage(any())).thenReturn(1);
        when(gifts.allEnded(1)).thenAnswer(i -> item.canceledQty + item.returnedQty == item.orderQty);
        var gift = new FreebieFulfillmentMapper.Gift(); gift.freebieReservationStatusCd = "RESERVED";
        gift.freebieStockId = 5; gift.freebieQty = 1;
        when(gifts.findGift(1)).thenReturn(gift);
        when(gifts.changeStatus(eq(1L), eq("RELEASED"), eq(now), any())).thenReturn(1, 0);
        when(stocks.lockStock(5)).thenReturn(new FreebieStockMapper.Stock());
        when(stocks.addQty(any())).thenReturn(1);
        return item;
    }
    private OrderShipmentOrder order() { var o = new OrderShipmentOrder(); o.orderId = 1; return o; }

    @Test void pickingShortageKeepsPartialAndReleasesFullOnlyOnce() { shortage("OUT_OF_STOCK"); }
    @Test void inspectionShortageKeepsPartialAndReleasesFullOnlyOnce() { shortage("QUALITY_ISSUE"); }
    private void shortage(String reason) {
        var item = item("SHIPMENT_REQUESTED"); var items = List.of(item);
        service.applyShortage(order(), items, 7, 1, 11, 12, "SHORT:1", reason, now);
        verifyNoInteractions(stocks);
        service.applyShortage(order(), items, 7, 1, 11, 12, "SHORT:2", reason, now);
        assertReleasedOnce();
    }
    @Test void missingCancellationKeepsPartialAndReleasesFullOnlyOnce() {
        var item = item("SHIPPED"); var items = List.of(item);
        service.cancelMissing(order(), items, 7, 1, 11, 12, "MISSING:1", true, now);
        verifyNoInteractions(stocks);
        service.cancelMissing(order(), items, 7, 1, 11, 12, "MISSING:2", true, now);
        assertReleasedOnce();
    }
    @Test void fullShortageClosesUnpackedGiftEvenWhileWarehouseWorkIsActive() {
        var item = item("SHIPMENT_REQUESTED");
        when(gifts.giftWorkStarted(1)).thenReturn(true);
        service.applyShortage(order(), List.of(item), 7, 2, 11, 12, "SHORT:FULL", now);
        assertReleasedOnce();
    }
    @Test void sameFullShortageNoticeCannotReleaseGiftTwice() {
        var item = item("SHIPMENT_REQUESTED");
        when(gifts.giftWorkStarted(1)).thenReturn(true);
        var items = List.of(item);
        service.applyShortage(order(), items, 7, 2, 11, 12, "SHORT:SAME", now);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                service.applyShortage(order(), items, 7, 2, 11, 12, "SHORT:SAME", now))
                .isInstanceOfSatisfying(com.shop.common.web.BusinessException.class, ex ->
                        org.assertj.core.api.Assertions.assertThat(ex.code())
                                .isEqualTo(com.shop.common.web.ErrorCode.SHORTAGE_QTY_EXCEEDED));
        verify(mapper, times(1)).addItemShortage(any());
        assertReleasedOnce();
    }
    private void assertReleasedOnce() {
        verify(stocks).addQty(argThat(s -> s.reservedDelta == -1 && s.normalDelta == 0));
        verify(gifts).cancelGiftLines(eq(1L), eq(now), any());
        verify(gifts).cancelGiftRequests(eq(1L), eq(now), any());
        freebies.releaseIfAllEnded(1, now);
        verify(stocks, times(1)).addQty(any());
    }
}
