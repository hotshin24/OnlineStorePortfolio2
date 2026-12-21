package com.shop.notification.vendor;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 알림 업체 어댑터 (구현 IM-229 A). 알림톡·SMS·LMS·이메일을 한 모양으로 부른다. 업체 계약 전이라 가짜 구현만 있다 [확인 필요: 알림 업체 계약].
 * 결과(도달·실패)는 결과 조회 배치가 inquire로 받고, 결과 콜백 API는 콜백 서명 방식이 정해질 때 붙인다 (NT-18 A).
 */
public interface NotificationVendorClient {

    /**
     * 발송 요청. 업체가 접수하면 업체 요청 번호를 돌려준다. 거절은 {@link VendorFailure}.
     * 같은 requestKey(우리 발송 ID)로 다시 부르면 업체가 같은 접수로 본다 (재전송 중복 방지, NT-22 A).
     */
    Accepted send(Request request);

    /** 접수한 발송의 결과. 아직 결과가 없으면 null */
    Result inquire(long vendorId, String vendorRequestNo);

    /**
     * @param requestKey       우리 발송 ID (업체 요청 키)
     * @param recipient        정규화한 휴대폰 번호(숫자만)·이메일 원문. 메모리에만 둔다
     * @param variables        치환 변수. 인증번호처럼 발송 행 변수 JSON에 넣지 않는 값도 담긴다 (NT-11 A)
     */
    record Request(long vendorId, String requestKey, String channelCd, String recipient, String vendorTemplateCd,
                   String title, String body, Map<String, String> variables) {}

    record Accepted(String vendorRequestNo, LocalDateTime acceptedAt) {}

    /** 결과: delivered면 도달 시각, 아니면 실패 코드·사유(우리 분류 FAILURE_REASON_CD) */
    record Result(boolean delivered, LocalDateTime resultConfirmedAt, String vendorResultCodeRawVal, String vendorResultMessage, String failureReasonCd) {}

    /** 업체가 요청을 받지 않음 (FAILURE_REASON_CD로 분류한 값, NT-8 A) */
    class VendorFailure extends RuntimeException {
        public final String vendorResultCodeRawVal;
        public final String failureReasonCd;

        public VendorFailure(String vendorResultCodeRawVal, String message, String failureReasonCd) {
            super(message);
            this.vendorResultCodeRawVal = vendorResultCodeRawVal;
            this.failureReasonCd = failureReasonCd;
        }
    }
}
