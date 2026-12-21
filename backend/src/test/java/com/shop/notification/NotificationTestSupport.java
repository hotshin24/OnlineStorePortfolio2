package com.shop.notification;

import com.shop.common.crypto.FieldCipher;
import com.shop.notification.service.NotificationSender;
import com.shop.notification.service.NotificationSender.Claim;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

/**
 * 테스트 도우미 (구현 IM-235 A): 알림 발송 → 결과 조회를 그 업무 키의 행에만 돌려 결과 반영(계약 서면 교부 등)을 만든다.
 * 전에는 테스트가 계약 서면 교부 일시를 SQL로 넣었다.
 * 반영 해석: 테스트 시계가 고정이라 결과 조회 대기 시간(5분)이 지나지 않으므로 배치의 대상 조회 대신 발송기(claim·send·inquire)를 직접 부르고,
 * 공유 테스트 데이터의 다른 대기 행을 건드리지 않게 발송 키 범위로 잡는다.
 * 테스트 데이터 회원의 휴대폰 암호문은 실제 암호문이 아니라서, 보내는 동안만 실제 암호문으로 바꾸고 되돌린다.
 */
public final class NotificationTestSupport {

    public static final String MEMBER_PHONE = "01055550001";
    public static final String MEMBER_EMAIL = "member.notice@example.com";

    private NotificationTestSupport() {
    }

    /** 결제 완료 주문의 계약 서면 교부를 알림으로 끝낸다 (알림톡 도달) */
    public static void issueContract(NotificationSender sender, JdbcTemplate jdbc, FieldCipher cipher, long orderId) {
        deliver(sender, jdbc, cipher, orderId, "ORD_CONTRACT_DOCUMENT:" + orderId);
    }

    /** 그 주문 회원에게 keyScope 발송 키의 행을 보내고 결과까지 반영한다 */
    public static void deliver(NotificationSender sender, JdbcTemplate jdbc, FieldCipher cipher, long orderId, String keyScope) {
        long memberId = jdbc.queryForObject("SELECT MEMBER_ID FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, orderId);
        withRealContact(jdbc, cipher, memberId, () -> {
            for (int round = 0; round < 5; round++) {   // 대체 행이 생기면 다음 차례에 잡힌다
                List<Claim> claims = sender.claim(100, keyScope);
                if (claims.isEmpty()) break;
                for (Claim c : claims) sender.send(c);
                for (long id : jdbc.queryForList("SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_STATUS_CD = 'ACCEPTED'"
                        + " AND RESULT_CONFIRMED_AT IS NULL AND (SEND_KEY_VAL = ? OR SEND_KEY_VAL LIKE CONCAT(?, ':%'))", Long.class, keyScope, keyScope))
                    sender.inquire(id);
            }
        });
    }

    /** 회원 상세의 휴대폰·이메일 암호문을 보내는 동안만 실제 암호문으로 */
    public static void withRealContact(JdbcTemplate jdbc, FieldCipher cipher, long memberId, Runnable work) {
        Map<String, Object> saved = jdbc.queryForMap("SELECT MOBILE_PHONE_NUMBER_ENC, EMAIL_ENC FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", memberId);
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET MOBILE_PHONE_NUMBER_ENC = ?, EMAIL_ENC = ? WHERE MEMBER_ID = ?",
                cipher.encrypt(MEMBER_PHONE), cipher.encrypt(MEMBER_EMAIL), memberId);
        try {
            work.run();
        } finally {
            jdbc.update("UPDATE MBR_MEMBER_DETAIL SET MOBILE_PHONE_NUMBER_ENC = ?, EMAIL_ENC = ? WHERE MEMBER_ID = ?",
                    saved.get("MOBILE_PHONE_NUMBER_ENC"), saved.get("EMAIL_ENC"), memberId);
        }
    }
}
