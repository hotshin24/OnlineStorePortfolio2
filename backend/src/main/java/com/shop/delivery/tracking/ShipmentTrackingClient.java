package com.shop.delivery.tracking;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 출고 박스의 배송 기록 조회. 실제 업체 구현은 계약 뒤다 [확인 필요: 택배사 계약]. 읽지 못하면 CourierException */
public interface ShipmentTrackingClient {

    /**
     * @param code            택배사 원래 코드
     * @param locationCd      영업소 코드. 없으면 null
     * @param sequenceNo      택배사 순번. 없으면 null
     * @param eventId         택배사 이벤트 번호. 없으면 null
     * @param failureCode     배송 실패 사유 원래 값. 실패가 아니면 null
     * @param attemptNo       배달 시도 차수
     * @param handoverMethod  배송 완료의 수령 방법
     * @param proofRef        인도 증빙 번호
     */
    record Event(String code, String name, LocalDateTime occurredAt, String location, String locationCd, Long sequenceNo, String eventId,
                 String failureCode, Integer attemptNo, LocalDate redeliveryDt, String handoverMethod, String proofRef) {

        public static Event of(String code, LocalDateTime at) {
            return new Event(code, null, at, null, null, null, null, null, null, null, null, null);
        }
    }

    List<Event> track(String trackingNo);
}
