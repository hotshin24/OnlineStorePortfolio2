package com.shop.order.service;

import com.shop.order.OrderPolicy;
import com.shop.order.domain.ResaleRow;
import com.shop.order.mapper.OrderMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 재판매 의심 판정 (주문 8-3 A, 공통코드 CM-44 A, 구현 IM-851 B·IM-852 A·IM-853).
 * 그 주문의 스타일마다, 그 주문이 결제된 시각까지 정책값 기간(7일) 안에 결제된 주문의 수량(취소 수량 제외)을
 * 같은 회원 합계와 같은 배송 주소 해시 합계로 따로 세고, 하나라도 기준 수량(10개) 이상이면 의심이다. 모든 상품이 대상이다.
 * 결제 승인 트랜잭션이 출고 요청을 만든 뒤 부르고, 의심이면 같은 트랜잭션에서 주문과 출고 요청을 RESALE_SUSPECTED로 보류한다.
 * 관리자 주문 상세의 근거도 같은 조회를 쓴다(저장하지 않고 조회할 때 계산).
 */
@Service
public class ResaleCheckService {

    private static final Logger log = LoggerFactory.getLogger(ResaleCheckService.class);

    /** 기준을 넘은 스타일 1개의 근거 */
    public record Basis(String styleNo, int memberQty, int addressQty, List<String> orderNos) {}

    public record Result(int thresholdQty, int periodDays, List<Basis> styles) {}

    private final OrderMapper mapper;
    private final OrderPolicy policy;
    private final OrderHoldService holds;

    public ResaleCheckService(OrderMapper mapper, OrderPolicy policy, OrderHoldService holds) {
        this.mapper = mapper;
        this.policy = policy;
        this.holds = holds;
    }

    /** 기준을 넘은 스타일만. 결제 전 주문이면 빈 목록 */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public Result check(long orderId) {
        int min = policy.resaleDetectQty(), days = policy.resaleDetectDays();
        Map<Long, List<ResaleRow>> byStyle = new LinkedHashMap<>();
        for (ResaleRow r : mapper.findResaleRows(orderId, days)) byStyle.computeIfAbsent(r.styleId, k -> new ArrayList<>()).add(r);
        List<Basis> out = new ArrayList<>();
        for (List<ResaleRow> rows : byStyle.values()) {
            int m = rows.stream().filter(r -> r.sameMember).mapToInt(r -> r.qty).sum();
            int a = rows.stream().filter(r -> r.sameAddress).mapToInt(r -> r.qty).sum();
            if (m >= min || a >= min) out.add(new Basis(rows.get(0).styleNo, m, a, rows.stream().map(r -> r.orderNo).distinct().toList()));
        }
        return new Result(min, days, out);
    }

    /** 결제 승인 트랜잭션: 의심이면 자동 보류. 보류했으면 true */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean holdIfSuspected(long orderId) {
        Result r = check(orderId);
        if (r.styles.isEmpty()) return false;
        Basis b = r.styles.get(0);
        holds.holdByResaleCheck(orderId, String.format("자동 보류: %d일 안 %s 회원 합계 %d개, 배송지 합계 %d개 (기준 %d개)%s", r.periodDays, b.styleNo,
                b.memberQty, b.addressQty, r.thresholdQty, r.styles.size() > 1 ? " 외 " + (r.styles.size() - 1) + "개 상품" : ""));
        log.info("재판매 의심 자동 보류: 주문 {} 스타일 {}개", orderId, r.styles.size());
        return true;
    }
}
