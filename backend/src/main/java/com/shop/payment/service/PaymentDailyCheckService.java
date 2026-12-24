package com.shop.payment.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchScheduling;
import com.shop.batch.DailyChecks;
import com.shop.batch.SumChecks;
import com.shop.common.persistence.IdRow;
import com.shop.payment.mapper.PaymentCheckMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/**
 * 결제 매일 검증 PAY_DAILY_CHECK (매일 05:30, 구현 IM-248 A·IM-250 A). DDL 구현 목록의 결제 매일 검증 20개 문장을 규칙 20개로 대조한다.
 * 정의서가 "어긋난 행은 결제 예외 수동 처리"라고 적은 규칙(결제 처리 정보·결제 수단 상세 16개, 취소 상세 3개)은 같은 실행에서
 * 결제 처리 정보 또는 취소 상세에 예외 수동 처리 필요 Y·사유 OTHER를 표시한다. 이미 예외인 행은 그대로 (IM-251 A, PYC-89 A, PYC-125 A).
 * 취소 사유 ↔ 환불 요청 근거(PYC-182 A)는 그 문장이 예외 표시를 말하지 않아 대조만 한다.
 */
@Service
public class PaymentDailyCheckService {

    public static final String JOB = "PAY_DAILY_CHECK";
    public static final List<String> RULES = List.of("ONE_CLICK_SAVED_METHOD", "NULL_METHOD_INTEGRATED", "EASY_PAY_COLUMNS", "EASY_PAY_INNER_AMT",
            "WINDOW_METHOD", "APPROVED_TRANSACTION", "CARD_DIRECT_METHOD", "MID_BILLING", "MANUAL_CONFIRM_REASON", "CASH_RECEIPT_NOT_APPROVED",
            "CASH_RECEIPT_LIMIT", "CARD_APPROVAL_COLUMNS", "CARD_IDENTITY_METHOD", "OTHER_METHOD_COLUMNS", "ONE_CLICK_IDENTITY", "EASY_PAY_IDENTITY",
            "CANCEL_REASON_BASIS", "TRANSFER_METHOD", "REFUND_ACCOUNT", "TRANSFER_HOLDER_MATCHED");
    /** 대조만 하는 규칙 */
    static final Set<String> RECORD_ONLY = Set.of("CANCEL_REASON_BASIS");

    /** 규칙 하나가 한 번에 표시할 행. 표시하는 동안에는 진행을 적지 못한다. 이미 표시된 행은 세지 않는다 */
    static final int FLAG_MAX = 1_000;

    private final BatchRunner runner;
    private final DailyChecks checks;
    private final PaymentCheckMapper mapper;

    public PaymentDailyCheckService(BatchRunner runner, DailyChecks checks, PaymentCheckMapper mapper) {
        this.runner = runner;
        this.checks = checks;
        this.mapper = mapper;
    }

    @Scheduled(cron = "${shop.batch.schedule.pay-daily-check:0 30 5 * * *}", scheduler = BatchScheduling.CHECK, zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow dailyCheck() {
        return runner.runCheck(JOB, ctx -> checks.run(ctx, JOB, "결제 매일 검증", RULES, mapper::countCheck, mapper::check, this::flag, SumChecks.PAYMENT));
    }

    /** 위반 행에 예외 수동 처리 표시. 표시한 행 수 */
    int flag(String rule) {
        if (RECORD_ONLY.contains(rule)) return 0;
        // 행마다 따로 커밋한다. 환불 처리와 겹칠 때 여러 결제의 행을 함께 쥐고 있지 않게 (STB-56). 한 번에 FLAG_MAX개까지 표시하고 남은 행은 다음 실행이 표시한다
        int c = 0;
        for (String k : mapper.allKeys(rule)) {
            if (c >= FLAG_MAX) break;
            long id = Long.parseLong(k.substring(k.indexOf(':') + 1));
            c += k.startsWith("PAY_PAYMENT_REFUND:") ? mapper.flagCancel(new IdRow(id)) : mapper.flagPayment(new IdRow(id));
        }
        return c;
    }
}
