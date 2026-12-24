package com.shop.batch;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 앱 배치 설정 (IM-75 A). 실행 주기는 설정값이고 DB 작업 행의 주기 설명은 표시용이다 (배치 BT-11 A).
 * 정책값(실패 건 목록 수, 감시 기준)은 {@link BatchPolicy}가 공통코드 BATCH_POLICY에서 읽는다 (구현 IM-568 A).
 *
 * @param instanceName       실행 서버 이름 (EXECUTION_SERVER_NM, LOCK_OWNER_INSTANCE_NM). 비우면 호스트 이름
 * @param applicationVersion 배포 버전 (APPLICATION_VER)
 * @param pageSize           한 번에 읽는 대상 수. 대상마다 트랜잭션 하나 (IM-76 A)
 * @param check              매일 검증 전용 스케줄러 (STB-56)
 */
@ConfigurationProperties("shop.batch")
public record BatchProperties(String instanceName, String applicationVersion, int pageSize, @DefaultValue Check check) {

    /**
     * @param threadNamePrefix 검증 스레드 이름의 앞머리
     * @param shutdownWait     앱을 끌 때 도는 검증을 기다리는 시간. 문장 제한(30초)보다 길게. 스프링의 종료 단계 시간과 더해지지 않는다
     * @param ruleLimit        나눠 읽는 규칙 하나가 쓸 수 있는 시간. 넘으면 그 규칙은 미검증이다 (STB-52)
     * @param runLimit         이 시간이 지나면 새 규칙을 시작하지 않는다. 작업 행의 실행 한도 - 10분이 더 짧으면 그것을 쓴다
     */
    public record Check(@DefaultValue("batch-check-") String threadNamePrefix, @DefaultValue("40s") Duration shutdownWait, @DefaultValue("50m") Duration runLimit,
                        @DefaultValue("5m") Duration ruleLimit) {
    }
}
