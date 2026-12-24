package com.shop.pickup.courier;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 회수용 택배사 연동. 출고용 CourierClient와 따로 둔다. 실제 업체 구현은 계약 뒤다 [확인 필요: 택배사 계약].
 * 약속: 같은 접수 키로 다시 보내면 새 접수를 만들지 않고 처음 결과를 준다. 이미 취소한 송장을 다시 취소해도 성공이다.
 */
public interface ReturnCourierClient {

    /** ref는 박스 구성(요청 상품 번호와 수량)이다. 응답을 잃어도 조회 결과로 박스를 되살리려고 함께 보낸다 */
    /** @param declaredValueAmt 신고 가액. 기준 금액을 넘지 않으면 null */
    record Box(String boxSizeCd, String ref, Long declaredValueAmt) {}

    record Booking(String key, String customerCd, String senderNm, String senderPhone, String postalCode, String roadAddr, String detailAddr,
                   String placeCd, String requestNote, LocalDate desiredDt, List<Box> boxes) {
        /** 예외 글이나 로그에 이름과 주소가 찍히지 않게 한다 */
        @Override public String toString() { return "Booking[" + key + ", boxes=" + boxes.size() + "]"; }
    }

    record BookedBox(String trackingNo, String boxSizeCd, String ref) {}

    record Booked(String bookingNo, LocalDate scheduledVisitDt, List<BookedBox> boxes) {}

    /**
     * @param code        택배사 원래 코드
     * @param sequenceNo  택배사 순번. 없으면 null
     * @param eventId     택배사 이벤트 번호. 없으면 null
     * @param failureCode 회수 실패 사유 원래 값. 실패가 아니면 null
     */
    record Event(String code, String name, LocalDateTime occurredAt, Long sequenceNo, String eventId, String location, String failureCode, LocalDate revisitDt) {}

    /** 회수 접수. 거절은 CourierException, 답을 모르면 CourierUnknownException */
    Booked book(Booking b);

    /** 접수 키로 조회. 접수되지 않았으면 빈 값. 조회 자체가 실패하면 CourierException */
    Optional<Booked> findBooking(String key);

    void cancel(String trackingNo);

    List<Event> track(String trackingNo);
}
