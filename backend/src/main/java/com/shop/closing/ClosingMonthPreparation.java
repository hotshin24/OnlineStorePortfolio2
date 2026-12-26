package com.shop.closing;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

/** 월 마감을 켠 서버는 요청을 받기 전에 행을 준비한다. 실패하면 기동을 완료하지 않는다. */
@Component
@ConditionalOnProperty(name = "shop.inventory.closing.enabled", havingValue = "true")
public class ClosingMonthPreparation implements ApplicationRunner {
    private final ClosingService closing;
    private final Clock clock;

    public ClosingMonthPreparation(ClosingService closing, Clock clock) {
        this.closing = closing;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) { prepare(); }

    /** 일반 배치의 실행 스위치와 관계없이 20일부터 다음 달을 미리 준비한다. */
    @Scheduled(cron = "0 0 0 * * *", zone = "Asia/Seoul")
    public void prepare() {
        ActorContext.runAs(Actor.SYSTEM, () -> closing.prepareMonths(LocalDate.now(clock)));
    }
}
