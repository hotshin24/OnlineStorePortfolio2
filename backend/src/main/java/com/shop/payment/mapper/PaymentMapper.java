package com.shop.payment.mapper;

import com.shop.payment.domain.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface PaymentMapper {
    List<java.util.Map<String, Object>> pgEnvironmentCounts();
    String findPgEnvironment(@Param("paymentNo") String paymentNo);


    /** 회원 탈퇴 확정 미루기 (회원 C-297 A, 구현 IM-376 A) */
    int countOpenMemberRefunds(long memberId);


    PaymentRow findByRequestKey(@Param("key") String key);

    /** 잠그지 않고 읽는다 (주문 행을 먼저 잠그려고 주문 ID를 알아낼 때) */
    PaymentRow findByNo(@Param("paymentNo") String paymentNo);

    PaymentRow lockById(@Param("paymentId") long paymentId);

    /** 주문의 결제 행 전부를 결제 ID 순으로 잠근다 (주문 행 잠금 뒤, 3-6 A) */
    List<PaymentRow> lockOrderPayments(@Param("orderId") long orderId);

    List<PaymentRow> findStuckAuthenticated(@Param("before") LocalDateTime before, @Param("afterId") long afterId, @Param("limit") int limit);

    List<PaymentRow> findInquiryDue(@Param("now") LocalDateTime now, @Param("afterId") long afterId, @Param("limit") int limit);

    PaymentProcessingRow lockProcessing(@Param("paymentId") long paymentId);

    /** 지금 유효한 라우팅 행 중 우선순위가 가장 높은 것 (1-5 A, PYC-99 B) */
    PgRouting findRouting(@Param("now") LocalDateTime now, @Param("paymentMethodCd") String paymentMethodCd,
                          @Param("easyPayProviderCd") String easyPayProviderCd);

    /** PG 코드 대응 (PG 설정 코드 대응 행). 없으면 null */
    String findCodeMapping(@Param("pgCd") String pgCd, @Param("groupCd") String groupCd, @Param("pgCode") String pgCode);

    int insertPayment(PaymentRow row);

    int insertProcessing(PaymentProcessingRow row);

    /** 없으면 만들고 있으면 채운다. 카드 식별 값은 새 값이 없으면 그대로 (PYC-90 B, IM-876 A) */
    int insertMethodDetail(PaymentMethodDetailRow row);

    FailureCount countMemberFailures(@Param("memberId") long memberId, @Param("since") LocalDateTime since);

    int countIpFailures(@Param("ip") String ip, @Param("since") LocalDateTime since);

    FailureCount countCardFailures(@Param("card") String card, @Param("since") LocalDateTime since);

    /** 상태 컬럼 전체를 쓴다. 조건: 상태 = expectStatus, 승인 요청 일시 있음/없음 = expectApprovalRequested */
    int updatePaymentState(PaymentRow row);

    int updateProcessing(PaymentProcessingRow row);

    PaymentView findView(@Param("paymentNo") String paymentNo);

    // ---------------------------------------------------------------- PG 웹훅 수신함

    int insertWebhook(WebhookInboxRow row);

    int countDuplicateWebhook(@Param("pgCd") String pgCd, @Param("key") String key, @Param("now") LocalDateTime now);

    List<Long> findWebhookDue(@Param("now") LocalDateTime now, @Param("afterId") long afterId, @Param("limit") int limit);

    int claimWebhook(@Param("id") long id, @Param("now") LocalDateTime now, @Param("leaseUntil") LocalDateTime leaseUntil);

    WebhookInboxRow findWebhook(@Param("id") long id);

    int updateWebhookResult(WebhookInboxRow row);

    int resolveProcessing(@Param("paymentId") long paymentId, @Param("at") java.time.LocalDateTime at, @Param("adminId") long adminId,
                          @Param("reasonCn") String reasonCn, @Param("row") com.shop.common.persistence.Audited row);

    /** 운영 검토 필요 웹훅 (구현: 결제 PYC-130 A). includeResolved면 이미 처리한 행도 뒤에 */
    java.util.List<java.util.Map<String, Object>> findWebhookReviews(@org.apache.ibatis.annotations.Param("includeResolved") boolean includeResolved,
                                                                     @org.apache.ibatis.annotations.Param("limit") int limit);

    /** 재처리(RECEIVED)·종결(IGNORED). 운영 검토 필요인 행만 */
    int resolveWebhookReview(WebhookInboxRow row);

    /** 할인 조건과 다른 수단으로 승인됐고 취소가 확인되지 않은 결제번호. 없으면 null (PYC-254 A) */
    String findCancelingMismatch(@org.apache.ibatis.annotations.Param("orderId") long orderId);
}
