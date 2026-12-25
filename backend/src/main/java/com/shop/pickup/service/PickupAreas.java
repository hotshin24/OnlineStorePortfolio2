package com.shop.pickup.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.service.DeliveryAreas;
import com.shop.pickup.domain.PickupRows.Area;
import com.shop.pickup.mapper.PickupMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * 회수할 수 있는 지역인지 (DC-253 B, DC-265 A, 확정설계_배송.md 27-1).
 * 확인된 기준표 행(우편번호 + 법정동 → 우편번호) → 1차의 배송 제한 목록에 있으면 확인 필요로 보고 거절 → 그 밖은 일반 지역.
 * 위험 시군구 목록(REMOTE_AREA_RISK_SIGUNGU)은 아직 등록되지 않아, 이미 확인된 1차 제한 목록을 그 자리에 쓴다 (구현 해석).
 */
@Component
class PickupAreas {

    record Judged(String remoteAreaCd, Long postcodeId, int additionalDays) {}

    private final PickupMapper mapper;
    private final DeliveryAreas areas;

    PickupAreas(PickupMapper mapper, DeliveryAreas areas) {
        this.mapper = mapper;
        this.areas = areas;
    }

    Judged require(String postalCode, String roadAddr, String lotNumberAddr, String legalDongCd, LocalDate dt) {
        Area a = mapper.findArea(postalCode, legalDongCd, dt);
        if (a != null) {
            if (!"Y".equals(a.pickupAvailableYn) || a.remoteAreaCd == null) throw blocked();
            return new Judged(a.remoteAreaCd, a.remoteAreaPostcodeId, a.pickupAdditionalDayCnt == null ? 0 : a.pickupAdditionalDayCnt);
        }
        try {
            areas.requireDeliverable(postalCode, roadAddr, lotNumberAddr, legalDongCd);
        } catch (BusinessException e) {
            if (e.code() == ErrorCode.DELIVERY_AREA_NOT_SUPPORTED) throw blocked();
            throw e;
        }
        return new Judged("NONE", null, 0);
    }

    private static BusinessException blocked() {
        return new BusinessException(ErrorCode.PICKUP_AREA_NOT_SUPPORTED, "택배로 회수할 수 있는지 확인되지 않은 지역입니다. 고객이 직접 보내도록 안내해 주세요.");
    }
}
