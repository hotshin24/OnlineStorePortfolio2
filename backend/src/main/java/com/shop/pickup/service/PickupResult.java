package com.shop.pickup.service;

import com.shop.pickup.service.PickupLocks.Locked;

import java.util.List;

/** 처리 뒤 다시 구한 상태. 화면은 이 값으로 바로 고쳐 그린다 */
public record PickupResult(List<Long> pickupRequestIds, Long pickupId, String pickupStatusCd, List<RequestState> requests) {

    public record RequestState(long pickupRequestId, String statusCd, long rowVersion) {}

    static PickupResult of(Locked k, Long pickupId) {
        List<RequestState> r = k.requests.values().stream().map(x -> new RequestState(x.pickupRequestId, x.pickupRequestStatusCd, x.rowVer)).toList();
        return new PickupResult(r.stream().map(RequestState::pickupRequestId).toList(), pickupId, pickupId == null ? null : k.pickup(pickupId).pickupStatusCd, r);
    }
}
