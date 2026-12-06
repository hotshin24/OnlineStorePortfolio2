package com.shop.batch;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 앱 배치 설정 (IM-75 A). 실행 주기는 설정값이고 DB 작업 행의 주기 설명은 표시용이다 (배치 BT-11 A).
 *
 * @param instanceName       실행 서버 이름 (EXECUTION_SERVER_NM, LOCK_OWNER_INSTANCE_NM). 비우면 호스트 이름
 * @param applicationVersion 배포 버전 (APPLICATION_VER)
 * @param pageSize           한 번에 읽는 대상 수. 대상마다 트랜잭션 하나 (IM-76 A)
 * @param failedItemMax      실패 건 목록 최대 수 (BATCH_POLICY FAILED_ITEM_MAX_COUNT 100, BT-6 A)
 */
@ConfigurationProperties("shop.batch")
public record BatchProperties(String instanceName, String applicationVersion, int pageSize, int failedItemMax) {
}
