package com.shop.pickup.service;

import com.shop.pickup.domain.PickupRows.CourierLog;
import com.shop.pickup.mapper.PickupMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/** 택배사 연동 요약 로그 (DC-260 A, DC-264 A). 부르기 전에 "호출 중"을 남기고, 끝나면 결과를 한 번 적는다. 이름·주소·예외 글은 남기지 않는다 */
@Component
class CourierLogs {

    private final PickupMapper mapper;
    private final TransactionTemplate own;
    private final Clock clock;

    CourierLogs(PickupMapper mapper, PlatformTransactionManager tm, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
        this.own = new TransactionTemplate(tm);
        this.own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    static CourierLog row(String apiTypeCd, long vendorId, Long requestId, Long pickupId) {
        CourierLog r = new CourierLog();
        r.courierApiTypeCd = apiTypeCd;
        r.externalVendorId = vendorId;
        r.pickupRequestId = requestId;
        r.pickupId = pickupId;
        return r;
    }

    /** 부르는 쪽의 트랜잭션에 함께 넣는다 (접수 행과 같이 커밋) */
    CourierLog startIn(CourierLog r) {
        r.requestedAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        r.apiCallResultCd = "IN_PROGRESS";
        mapper.insertCourierLog(r);
        return r;
    }

    CourierLog start(CourierLog r) {
        return own.execute(s -> startIn(r));
    }

    /** resultCd는 SUCCESS, FAILURE(거절), TIMEOUT(답을 모름) */
    void finish(CourierLog r, String resultCd) {
        r.apiCallResultCd = resultCd;
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (now.isBefore(r.requestedAt)) now = r.requestedAt;
        r.respondedAt = resultCd.equals("TIMEOUT") ? null : now;
        r.elapsedMillisecondCnt = Duration.between(r.requestedAt, now).toMillis();
        own.executeWithoutResult(s -> mapper.updateCourierLog(r));
    }
}
