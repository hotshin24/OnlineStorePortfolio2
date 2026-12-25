package com.shop.pickup.service;

import com.shop.common.persistence.Audited;
import com.shop.pickup.domain.PickupRows.Pickup;
import com.shop.pickup.domain.PickupRows.Request;
import com.shop.pickup.mapper.PickupPrivacyMapper;
import com.shop.pickup.service.PickupLocks.Locked;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * 주문이 끝나 개인정보 보유 날짜가 정해지거나 바뀔 때 그 주문의 회수에도 같은 날을 적는다. 주문을 잠근 트랜잭션에서 부른다.
 * 여러 반품을 묶은 접수는 묶인 요청 가운데 가장 늦은 날이고, 아직 정해지지 않은 요청이 있으면 비워 둔다.
 * 접수에 묶인 다른 주문의 요청까지 번호 순으로 함께 잠그므로 두 주문이 동시에 끝나도 나중 것이 늦은 날을 적는다.
 */
@Service
public class PickupRetention {

    private final PickupPrivacyMapper mapper;
    private final PickupLocks locks;

    public PickupRetention(PickupPrivacyMapper mapper, PickupLocks locks) {
        this.mapper = mapper;
        this.locks = locks;
    }

    /** @param reasonCd 바꾸지 않으면 null */
    @Transactional(propagation = Propagation.MANDATORY)
    public void apply(long orderId, String reasonCd, LocalDate base, LocalDate end) {
        List<Long> ids = mapper.findRequestIdsOfOrder(orderId);
        if (ids.isEmpty()) return;
        Locked k = locks.byRequests(ids, false);
        mapper.setRequestRetention(ids, reasonCd, base, end, new Audited() {});
        for (long id : ids) {
            Request r = k.request(id);
            if (reasonCd != null) r.piiRetentionReasonCd = reasonCd;
            r.piiRetentionBaseDt = base;
            r.piiRetentionEndDt = end;
        }
        for (Pickup p : k.pickups.values()) {
            List<Request> linked = k.requestsOfPickup.get(p.pickupId).stream().map(k::request).toList();
            if (linked.stream().noneMatch(r -> ids.contains(r.pickupRequestId))) continue;
            Request last = linked.stream().anyMatch(r -> r.piiRetentionEndDt == null) ? null : linked.stream().max(Comparator.comparing((Request r) -> r.piiRetentionEndDt)).orElseThrow();
            mapper.setPickupRetention(p.pickupId, last == null ? null : last.piiRetentionReasonCd, last == null ? null : last.piiRetentionBaseDt, last == null ? null : last.piiRetentionEndDt, new Audited() {});
        }
    }
}
