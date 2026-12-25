package com.shop.pickup.service;

import com.shop.courier.service.CourierRateService;
import com.shop.delivery.DeliveryPolicy;
import com.shop.pickup.domain.PickupRows.Line;
import com.shop.pickup.domain.PickupRows.Pickup;
import com.shop.pickup.domain.PickupRows.Waybill;
import com.shop.pickup.mapper.PickupFreightMapper;
import com.shop.pickup.mapper.PickupFreightMapper.Basis;
import com.shop.pickup.rule.PickupWaybillState;
import com.shop.pickup.service.PickupLocks.Locked;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 회수 박스의 신고 가액, 무게, 운임 (배송 DC-252 A, DC-259 A).
 * 운임은 박스가 창고에 와 무게를 잰 뒤 송장을 받은 날의 단가에서 복사한다(구현 해석: 회수에는 포장하는 날이 없다). 맞는 단가가 없으면 비워 두고 정산이 차이로 본다.
 */
@Service
public class PickupFreightService {

    private static final int MAX_GRAM = 100_000;

    private final PickupFreightMapper mapper;
    private final PickupLocks locks;
    private final PickupSync sync;
    private final CourierRateService rates;
    private final DeliveryPolicy policy;

    public PickupFreightService(PickupFreightMapper mapper, PickupLocks locks, PickupSync sync, CourierRateService rates, DeliveryPolicy policy) {
        this.mapper = mapper;
        this.locks = locks;
        this.sync = sync;
        this.rates = rates;
        this.policy = policy;
    }

    /** 담기로 한 상품의 환불 기준 금액 합이 기준을 넘을 때만 신고한다 (출고의 신고 가액과 같은 기준) */
    Long declaredValue(List<PickupBookingService.BoxLine> lines) {
        Map<Long, Basis> by = basis(lines.stream().map(PickupBookingService.BoxLine::pickupRequestItemId).toList());
        long total = lines.stream().mapToLong(l -> Math.floorDiv(by.get(l.pickupRequestItemId()).itemPaymentAmt * l.qty(), (long) by.get(l.pickupRequestItemId()).orderQty)).sum();
        return total > policy.declaredValueThreshold() ? total : null;
    }

    /** 무게를 다시 재면 운임도 다시 고른다 */
    @Transactional
    public PickupResult measure(long waybillId, int weightGram, long rowVersion) {
        if (weightGram < 1 || weightGram > MAX_GRAM) throw PickupRequestService.invalid("무게는 1g부터 100kg까지입니다.");
        Locked k = locks.byWaybill(waybillId, false);
        Waybill w = k.waybill(waybillId);
        PickupRequestService.version(w.rowVer, rowVersion, waybillId);
        String why = measureBlocked(w);
        if (why != null) throw PickupRequestService.conflict(why);
        Pickup p = k.pickup(w.pickupId);
        w.weightGramVal = weightGram;
        CourierRateService.Applied a = rates.apply("PICKUP", "STANDARD", w.boxSizeCd, p.remoteAreaCd, weightGram, w.waybillIssuedAt.toLocalDate()).orElse(null);
        w.courierRateId = a == null ? null : a.courierRateId();
        w.baseFreightAmt = a == null ? null : a.baseFreightAmt();
        w.surchargeFreightAmt = a == null ? null : a.surchargeFreightAmt();
        w.freightBearerCd = a == null ? null : bearer(k.linesOf(waybillId));
        sync.write(w);
        return PickupResult.of(k, w.pickupId);
    }

    static String measureBlocked(Waybill w) {
        return Locked.state(w) == PickupWaybillState.ARRIVED ? null : "창고에 도착한 박스만 무게를 넣습니다.";
    }

    private String bearer(List<Line> lines) {
        List<Boolean> payers = basis(lines.stream().map(l -> l.pickupRequestItemId).toList()).values().stream().map(b -> b.customerPays).distinct().toList();
        return payers.size() > 1 ? "MIXED" : payers.get(0) ? "CUSTOMER" : "COMPANY";
    }

    private Map<Long, Basis> basis(List<Long> itemIds) {
        return mapper.findBasis(itemIds).stream().collect(Collectors.toMap(b -> b.pickupRequestItemId, Function.identity()));
    }
}
