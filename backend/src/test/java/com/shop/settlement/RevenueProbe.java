package com.shop.settlement;

import com.shop.settlement.RevenueRows.Line;
import com.shop.settlement.RevenueRows.Order;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/** 주문, 이력, 반품은 DB에서 그대로 읽고 원장만 메모리에 쌓는 매출 셈 (STB-140 판정, 11번). 결제 구분만 LIVE로 본다 */
public class RevenueProbe {

    public final List<Line> ledger = new ArrayList<>();
    public final List<String> notices = new ArrayList<>();
    private final RevenueService service;

    public RevenueProbe(RevenueMapper db) {
        RevenueMapper mapper = (RevenueMapper) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{RevenueMapper.class}, (p, m, a) -> switch (m.getName()) {
            case "findLines" -> List.copyOf(ledger);
            case "lockOpenMonthFrom" -> a[0];
            case "insertLine" -> {
                Line l = (Line) a[0];
                l.revenueLedgerId = 1000L + ledger.size();
                ledger.add(l);
                yield 1;
            }
            default -> {
                try {
                    Object r = m.invoke(db, a);
                    if (r instanceof Order o) o.pgEnvironmentCd = "LIVE";
                    yield r;
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        });
        service = new RevenueService(mapper, new SettlementRules(RoundingMode.DOWN, RoundingMode.DOWN, false), Clock.systemUTC());
    }

    public void run(long orderId, YearMonth first) { service.recognize(orderId, first, notices::add); }

    public int qty(long orderItemId) { return ledger.stream().filter(l -> l.orderItemId != null && l.orderItemId == orderItemId).mapToInt(l -> l.recognizedQty).sum(); }

    public long net(long orderItemId) { return ledger.stream().filter(l -> l.orderItemId != null && l.orderItemId == orderItemId && l.feeTypeCd == null).mapToLong(l -> l.netRevenueAmt).sum(); }

    public List<String> events() { return ledger.stream().filter(l -> l.feeTypeCd == null).map(l -> l.revenueEventCd + " " + l.recognizedQty).toList(); }
}
