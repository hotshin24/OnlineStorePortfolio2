package com.shop.notification.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.domain.NotificationType;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 템플릿 문구 검사 (구현 IM-474 A, IM-475 A).
 * <ul>
 *   <li>본문·제목의 #{변수}는 그 알림 종류의 발송 코드가 넘기는 변수 목록(이 클래스의 상수) 안에 있어야 한다. 종류를 더하면 상수도 함께 고친다.
 *       발송 코드가 아직 없는 종류(2차 등)는 목록이 비어 있어 변수를 쓸 수 없다.</li>
 *   <li>광고성 종류는 정보통신망법 시행령 별표 6의 채널별 표기를 검사한다 (알림 NT-37 A, 정보통신망법 50조 4항). 1차에는 광고성 종류가 없다.</li>
 * </ul>
 */
public final class TemplateRules {

    private static final Pattern VAR = Pattern.compile("#\\{([^}]+)}");

    /** 알림 종류 → 발송 코드가 넘기는 변수 (OrderNotices, DeliveryNotices, PaymentService, RefundProcessor, BatchAlerts 등) */
    static final Map<NotificationType, Set<String>> VARIABLES = new EnumMap<>(NotificationType.class);

    static {
        VARIABLES.put(NotificationType.ORD_ORDER_RECEIPT, Set.of("주문번호", "상품명", "결제금액"));
        VARIABLES.put(NotificationType.ORD_CONTRACT_DOCUMENT, Set.of("주문번호"));
        // 유출 통지 넷: 쓸 수 있는 변수가 곧 법이 정한 항목이라 REQUIRED와 같다 (STB-99)
        VARIABLES.put(NotificationType.SYS_PII_BREACH_NOTICE, Set.of("사고번호", "유출항목", "유출시점", "유출경위", "피해최소화방법", "대응조치", "피해구제절차", "권리행사방법", "문의처"));
        VARIABLES.put(NotificationType.SYS_PII_BREACH_SUSPECTED, Set.of("사고번호", "유출항목", "유출시점", "유출경위", "피해최소화방법", "대응조치", "피해구제절차", "문의처"));
        VARIABLES.put(NotificationType.SYS_PII_BREACH_ADDITIONAL, Set.of("사고번호", "추가확인내용", "피해최소화방법", "문의처"));
        VARIABLES.put(NotificationType.SYS_PII_BREACH_NOT_LEAKED, Set.of("사고번호", "확인결과", "문의처"));
        VARIABLES.put(NotificationType.ORD_SUPPLY_DIFFICULTY, Set.of("주문번호", "상품명", "수량"));
        VARIABLES.put(NotificationType.DLV_SHIPPED, Set.of("주문번호", "운송장번호"));
        VARIABLES.put(NotificationType.DLV_DISPATCH_VOIDED, Set.of("주문번호", "운송장번호"));   // 알림 NT-65 A
        VARIABLES.put(NotificationType.DLV_DELIVERED, Set.of("주문번호", "운송장번호", "배송완료일"));
        VARIABLES.put(NotificationType.DLV_DELAYED, Set.of("주문번호", "출고기한"));   // 알림 NT-70 A
        VARIABLES.put(NotificationType.PAY_ABNORMAL_APPROVAL_CANCELED, Set.of("주문번호", "결제금액"));
        VARIABLES.put(NotificationType.PAY_REFUND_COMPLETED, Set.of("주문번호", "환불금액", "환불수단"));
        VARIABLES.put(NotificationType.CLM_PICKUP_EXPIRY_NOTICE, Set.of("주문번호", "상품명", "회수기한"));
        VARIABLES.put(NotificationType.CLM_REJECTED, Set.of("주문번호", "상품명", "거절수량", "거절사유"));
        VARIABLES.put(NotificationType.CLM_WITHDRAWN, Set.of("주문번호", "상품명", "철회사유"));
        VARIABLES.put(NotificationType.CLM_REASON_CHANGED, Set.of("주문번호", "신청사유", "확정사유", "판단근거", "환불금액", "차감내역"));
        VARIABLES.put(NotificationType.DLV_ACCIDENT_DEADLINE_ALERT, Set.of("기준일자", "사고건수", "사유요약"));   // 알림 NT-49 A
        VARIABLES.put(NotificationType.PAY_MONITOR_ALERT, Set.of("감시항목", "건수", "기준", "확인시각"));
        VARIABLES.put(NotificationType.ORD_RESALE_HOLD_ALERT, Set.of("기준일자", "보류건수", "새보류건수", "주문번호요약"));   // 구현 IM-853 C
        VARIABLES.put(NotificationType.ORD_SUPPLY_DEADLINE_ALERT, Set.of("기준일자", "지난건수", "오늘건수", "입고대기건수", "사유요약"));   // 구현 IM-603 A
        VARIABLES.put(NotificationType.CLM_INQUIRY_ANSWERED, Set.of("문의번호"));
        VARIABLES.put(NotificationType.CLM_PRIVACY_REQUEST_RESULT, Set.of("요구종류", "문의번호", "처리결과", "사유", "문의처"));
        VARIABLES.put(NotificationType.CLM_RIGHTS_ACTION_NOTICE, Set.of("문의번호", "처리결과", "사유", "문의처"));
        VARIABLES.put(NotificationType.CLM_INQUIRY_DEADLINE_ALERT, Set.of("임박건수", "경과건수", "가장이른목표시각"));
        VARIABLES.put(NotificationType.PRM_REVIEW_OBJECTION_RESULT, Set.of("상품명", "처리결과", "처리사유"));
        VARIABLES.put(NotificationType.PRM_REVIEW_RIGHTS_ACTION, Set.of("상품명", "종료일"));
        VARIABLES.put(NotificationType.PRM_REVIEW_TEMP_MEASURE_EXPIRING, Set.of("대상건수", "가장이른종료일"));
        VARIABLES.put(NotificationType.SYS_BATCH_MONITOR_ALERT, Set.of("작업코드", "사유", "실행번호"));
        VARIABLES.put(NotificationType.SYS_NOTIFICATION_FINAL_FAILURE_ALERT, Set.of("알림종류", "업무번호", "발송번호"));
        VARIABLES.put(NotificationType.SYS_VERIFICATION_CODE, Set.of("인증번호"));
        VARIABLES.put(NotificationType.MBR_PASSWORD_RESET_LINK, Set.of("링크", "만료시각"));
        VARIABLES.put(NotificationType.MBR_RESTOCK, Set.of("상품명", "옵션명"));
        VARIABLES.put(NotificationType.MBR_EMPLOYEE_REVERIFICATION_DUE, Set.of("재인증기한"));
        VARIABLES.put(NotificationType.MBR_EMPLOYEE_ELIGIBILITY_ENDED, Set.of("종료일자"));
        VARIABLES.put(NotificationType.MBR_WISH_PRICE_DROP, Set.of("상품명", "컬러명", "찜가격", "현재가격", "확인시각", "수신거부링크"));
        VARIABLES.put(NotificationType.MBR_LAUNCH, Set.of("상품명", "컬러명"));
        VARIABLES.put(NotificationType.PAY_POINT_EXPIRY_NOTICE, Set.of("소멸금액", "소멸일자", "기준시각"));   // 결제 PYC-250 B
        VARIABLES.put(NotificationType.MBR_AD_CONSENT_RESULT, Set.of("처리일자", "처리내용"));   // 알림 NT-63 A (동의행ID·의사표시일시는 업무 반영·감시용, 본문에 쓰지 않음)
    }

    /** 의심 통지에 꼭 있어야 하는 말: 유출이 확정되면 추가로 통지한다는 사실 (시행령 39조의2 2항 4호) */
    static final String SUSPECTED_PROMISE = "확정되면 다시 알려";

    private static final Set<NotificationType> BREACH = EnumSet.of(NotificationType.SYS_PII_BREACH_NOTICE, NotificationType.SYS_PII_BREACH_SUSPECTED,
            NotificationType.SYS_PII_BREACH_ADDITIONAL, NotificationType.SYS_PII_BREACH_NOT_LEAKED);

    private TemplateRules() {
    }

    /** 문구에 쓴 변수 (나온 순서, 중복 없음) */
    public static List<String> variables(String... texts) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String t : texts) {
            if (t == null) continue;
            Matcher m = VAR.matcher(t);
            while (m.find()) out.add(m.group(1));
        }
        return List.copyOf(out);
    }

    /** IM-474 A: 쓴 변수가 그 종류의 변수 목록 안인지. 어기면 400 */
    static void checkVariables(NotificationType type, List<String> used) {
        Set<String> allowed = VARIABLES.getOrDefault(type, Set.of());
        List<String> bad = used.stream().filter(v -> !allowed.contains(v)).toList();
        if (!bad.isEmpty())
            throw new BusinessException(ErrorCode.TEMPLATE_INVALID, type.name() + " 알림이 넘기지 않는 변수입니다: " + bad + " (쓸 수 있는 변수 " + new TreeSet<>(allowed) + ")");
    }

    /** 유출 통지 문구에 빠진 법정 항목 (개인정보 보호법 34조, 시행령 39조~39조의3, STB-99). 그 밖의 종류는 언제나 빈 목록 */
    static List<String> missingLegalItems(NotificationType type, String titleCn, String bodyCn) {
        if (!BREACH.contains(type)) return List.of();
        List<String> used = variables(titleCn, bodyCn);
        List<String> out = new ArrayList<>(new TreeSet<>(VARIABLES.get(type)));
        out.removeAll(used);
        if (type == NotificationType.SYS_PII_BREACH_SUSPECTED && (bodyCn == null || !bodyCn.contains(SUSPECTED_PROMISE)))
            out.add("'" + SUSPECTED_PROMISE + " 드린다'는 말");
        return out;
    }

    /** 채널마다 완성된 글의 한도: 알림톡 본문 1,000자, LMS 2,000바이트(한글 2바이트) [확인 필요: 알림 업체 계약]. 넘으면 몇 자(바이트)인지, 아니면 null */
    static String tooLong(String channelCd, String renderedBody) {
        if ("ALIMTALK".equals(channelCd) && renderedBody.length() > 1000) return "알림톡 " + renderedBody.length() + "자 (한도 1,000자)";
        if ("LMS".equals(channelCd)) {
            int bytes = renderedBody.getBytes(java.nio.charset.Charset.forName("MS949")).length;
            if (bytes > 2000) return "문자 " + bytes + "바이트 (한도 2,000바이트)";
        }
        return null;
    }

    /** 문구를 저장할 때: 빠진 법정 항목이 있으면 400 */
    static void checkLegalItems(NotificationType type, String titleCn, String bodyCn) {
        List<String> missing = missingLegalItems(type, titleCn, bodyCn);
        if (!missing.isEmpty())
            throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "유출 통지 문구에 법이 정한 항목이 빠졌습니다: " + missing + " (개인정보 보호법 34조)");
    }

    /**
     * IM-475 A: 광고성 종류의 채널별 표기 (시행령 별표 6). 알림톡·문자·푸시는 본문 앞 "(광고)"와 끝 부분 무료 수신거부 안내,
     * 이메일은 제목 앞 "(광고)"와 본문 한글·영문 수신거부 안내. 광고성이 아니면 검사하지 않는다.
     */
    public static void checkAdvertising(NotificationType type, String channelCd, String titleCn, String bodyCn) {
        if (!type.advertising) return;
        checkAdvertisingLabels(channelCd, titleCn, bodyCn);
    }

    /** 광고 표기 규칙 자체 (광고성 종류가 1차에 없어 테스트가 이 함수를 바로 시험한다) */
    public static void checkAdvertisingLabels(String channelCd, String titleCn, String bodyCn) {
        String body = bodyCn == null ? "" : bodyCn.strip();
        List<String> missing = new ArrayList<>();
        if ("EMAIL".equals(channelCd)) {
            if (titleCn == null || !titleCn.strip().startsWith("(광고)")) missing.add("제목 앞 (광고)");
            if (!body.contains("수신거부")) missing.add("한글 수신거부 안내");
            if (!body.toLowerCase(Locale.ROOT).contains("unsubscribe")) missing.add("영문 수신거부(unsubscribe) 안내");
        } else {
            if (!body.startsWith("(광고)")) missing.add("본문 앞 (광고)");
            String tail = body.length() > 120 ? body.substring(body.length() - 120) : body;
            if (!(tail.contains("수신거부") && tail.contains("무료"))) missing.add("끝 부분 무료 수신거부 안내");
        }
        if (!missing.isEmpty()) throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "광고성 알림 표기가 빠졌습니다: " + missing + " (정보통신망법 50조 4항)");
    }
}
