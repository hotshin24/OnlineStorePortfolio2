package com.shop.pickup.service;

import com.shop.pickup.domain.PickupRows.Request;
import com.shop.pickup.domain.PickupRows.Waybill;
import com.shop.pickup.service.PickupLocks.Locked;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/** 회수 예외 처리함에서 사람이 확인을 마쳤다고 적는다. 상태와 수량은 바꾸지 않는다. 화면에서 본 사유와 다르면 거절한다 */
@Service
public class PickupManualCheckService {

    private final PickupLocks locks;
    private final PickupSync sync;
    private final Clock clock;

    public PickupManualCheckService(PickupLocks locks, PickupSync sync, Clock clock) {
        this.locks = locks;
        this.sync = sync;
        this.clock = clock;
    }

    @Transactional
    public PickupResult resolveRequest(long requestId, String seenReasonCd, long rowVersion) {
        Locked k = locks.byRequest(requestId, true);
        Request r = k.request(requestId);
        PickupRequestService.version(r.rowVer, rowVersion, requestId);
        String why = blocked(k, r);
        if (why != null) throw PickupRequestService.conflict(why);
        if (!r.pickupManualCheckReasonCd.equals(seenReasonCd)) throw PickupRequestService.conflict("그사이 예외 사유가 바뀌었습니다. 다시 확인해 주세요.");
        r.manualCheckResolvedAt = now();
        sync.write(r);
        return PickupResult.of(k, r.currentPickupId);
    }

    @Transactional
    public PickupResult resolveWaybill(long waybillId, String seenReasonCd, long rowVersion) {
        Locked k = locks.byWaybill(waybillId, true);
        Waybill w = k.waybill(waybillId);
        PickupRequestService.version(w.rowVer, rowVersion, waybillId);
        String why = blocked(w);
        if (why != null) throw PickupRequestService.conflict(why);
        if (!w.pickupWaybillManualCheckReasonCd.equals(seenReasonCd)) throw PickupRequestService.conflict("그사이 예외 사유가 바뀌었습니다. 다시 확인해 주세요.");
        w.manualCheckResolvedAt = now();
        sync.write(w);
        return PickupResult.of(k, w.pickupId);
    }

    static String blocked(Locked k, Request r) {
        if (r.pickupManualCheckReasonCd == null || r.manualCheckResolvedAt != null) return "확인할 예외가 없습니다.";
        return r.currentPickupId != null && k.pending(k.pickup(r.currentPickupId)) ? "택배사 접수 결과를 먼저 확인해 주세요." : null;
    }

    static String blocked(Waybill w) {
        return w.pickupWaybillManualCheckReasonCd == null || w.manualCheckResolvedAt != null ? "확인할 예외가 없습니다." : null;
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
