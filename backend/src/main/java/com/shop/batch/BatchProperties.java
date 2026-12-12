package com.shop.batch;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 앱 배치 설정 (IM-75 A). 실행 주기는 설정값이고 DB 작업 행의 주기 설명은 표시용이다 (배치 BT-11 A).
 *
 * @param instanceName       실행 서버 이름 (EXECUTION_SERVER_NM, LOCK_OWNER_INSTANCE_NM). 비우면 호스트 이름
 * @param applicationVersion 배포 버전 (APPLICATION_VER)
 * @param pageSize           한 번에 읽는 대상 수. 대상마다 트랜잭션 하나 (IM-76 A)
 * @param failedItemMax      실패 건 목록 최대 수 (BATCH_POLICY FAILED_ITEM_MAX_COUNT 100, BT-6 A)
 * @param monitor            배치 감시 정책값 (구현 IM-253 A)
 */
@ConfigurationProperties("shop.batch")
public record BatchProperties(String instanceName, String applicationVersion, int pageSize, int failedItemMax, Monitor monitor) {

    public BatchProperties {
        if (monitor == null) monitor = new Monitor(3, java.time.Duration.ofMinutes(10), java.time.Duration.ofMinutes(60));
    }

    /**
     * 감시 정책값 (BATCH_POLICY, 값 [미정]이라 설정값 [확인 필요], 구현 IM-253 A).
     *
     * @param consecutiveFailureCount 연속 실패 알림 기준 횟수 (CONSECUTIVE_FAILURE_ALERT_COUNT). 개인정보 파기 작업은 1 (BT-27 A)
     * @param missedRunMargin         빠진 실행 감시 여유 (MISSED_RUN_MARGIN). 개인정보 파기 작업은 0
     * @param alertRepeatInterval     같은 사유 재알림 간격 (ALERT_REPEAT_INTERVAL)
     */
    public record Monitor(int consecutiveFailureCount, java.time.Duration missedRunMargin, java.time.Duration alertRepeatInterval) {
    }
}
