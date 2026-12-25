package com.shop.notification.service;

import com.shop.notification.domain.NotificationSendRow;

import java.time.LocalDateTime;

/**
 * 알림 결과를 업무 행에 돌려주는 곳 (NT-19 A). 업무 모듈이 구현한다 (주문: 청약 수신 확인·계약 서면 교부·공급 곤란 통지 일시).
 * 결과 반영 트랜잭션 안의 저장점(NESTED)에서 부르므로, 실패하면 업무 쪽만 되돌리고 발송 결과는 남긴다. 업무 반영 다시 처리 배치가 다시 부른다.
 * 같은 행을 두 번 불러도 결과가 같아야 한다 (이미 채운 일시는 덮어쓰지 않음).
 */
public interface NotificationBusinessApplier {

    boolean supports(String notificationTypeCd);

    /** @param at 도달 시각, 도달 결과가 없는 채널(이메일)은 접수 시각 (회원 C-265 A와 같은 기준) */
    void apply(NotificationSendRow row, LocalDateTime at);

    /** 보내기 직전의 판단. until이 있으면 그때까지 미루고, null이면 보내지 않고 끝낸다 */
    record Hold(LocalDateTime until) {}

    /** 업체를 부르기 직전에 업무 조건을 다시 본다. 지금 보내면 null. 잠그지 않고 읽기만 한다 */
    default Hold beforeSend(NotificationSendRow row) { return null; }

    /** beforeSend가 보내지 말라고 해 발송 안 함으로 끝낸 뒤, 같은 트랜잭션에서 부른다 (발송 행을 잠근 상태) */
    default void onSuppressed(NotificationSendRow row) {}

    /**
     * 반영할 행이 회원에 딸린 행이라 회원 행을 먼저 잠가야 하는지 (동의 행: 탈퇴 확정이 회원 → 동의 → 발송 순으로 잡는다, STB-51).
     * 주문·출고를 고치는 처리기는 false: 결제와 출고는 주문 → 회원 순이라 회원을 먼저 잡으면 오히려 순서가 뒤집힌다.
     */
    default boolean locksMemberFirst() {
        return false;
    }

    /**
     * 법정 통지의 모든 채널이 실패했을 때 관리자에게 최종 실패 알림을 보낼지 (NT-20 A). 업무 모듈이 스스로 다시 보낼 예정이면 false
     * (계약 서면: 자동 재발송이 남아 있으면 보내지 않음, 구현 IM-602 A). 실패를 기록하는 트랜잭션 안에서 부르므로 읽기만 한다.
     */
    default boolean alertOnFinalFailure(NotificationSendRow failed) {
        return true;
    }
}
