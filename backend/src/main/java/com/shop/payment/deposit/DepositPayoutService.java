package com.shop.payment.deposit;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.point.PointLedgerService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** 고객 신청·취소만 처리한다. 관리자 결재와 가짜 은행 이체는 DepositTransferService가 맡는다. */
@Service
public class DepositPayoutService {
    private static final String TABLE = "PAY_DEPOSIT_PAYOUT_REQUEST";
    private final DepositPayoutMapper mapper;
    private final DepositLedgerService ledger;
    private final PointLedgerService members;
    private final Clock clock;

    public DepositPayoutService(DepositPayoutMapper mapper, DepositLedgerService ledger, PointLedgerService members, Clock clock) {
        this.mapper = mapper; this.ledger = ledger; this.members = members; this.clock = clock;
    }

    @Transactional
    public DepositPayoutMapper.Row request(long memberId, String key, long amount) {
        String prefix = "CUSTOMER:" + memberId + ":";
        if (key == null || !key.matches("[A-Za-z0-9_-]+") || prefix.length() + key.length() > 100 || amount <= 0 || amount > 999_999_999_999_999L)
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "요청 키와 출금 금액을 확인해 주세요.");
        return ActorContext.callAs(Actor.member(memberId), () -> {
            members.lockMember(memberId);
            var existing = mapper.findByKey(prefix + key);
            if (existing != null) {
                if (existing.memberId != memberId || existing.amount != amount)
                    throw new BusinessException(ErrorCode.DEPOSIT_REQUEST_KEY_REUSED, "같은 요청 키의 금액이 다릅니다.");
                return existing;
            }
            var row = new DepositPayoutMapper.Row();
            row.memberId = memberId; row.requestKey = prefix + key; row.amount = amount;
            row.status = "REQUESTED"; row.requestedAt = now();
            mapper.insert(row);
            ledger.reservePayout(memberId, row.id, amount);
            return row;
        });
    }

    @Transactional
    public DepositPayoutMapper.Row cancel(long memberId, long id) {
        return ActorContext.callAs(Actor.member(memberId), () -> {
            members.lockMember(memberId);
            var row = require(mapper.lock(id));
            if (row.memberId != memberId) throw new BusinessException(ErrorCode.NOT_FOUND, "출금 신청이 없습니다.");
            if ("CANCELED".equals(row.status)) return row;
            if (!"REQUESTED".equals(row.status)) throw new RowVersionConflictException(TABLE, id);
            row.canceledAt = now();
            if (mapper.cancel(row) != 1) throw new RowVersionConflictException(TABLE, id);
            ledger.cancelPayout(id);
            row.status = "CANCELED";
            return row;
        });
    }

    @Transactional(readOnly = true)
    public DepositPayoutMapper.Row detail(long id) { return require(mapper.find(id)); }

    @Transactional(readOnly = true)
    public List<DepositPayoutMapper.Row> search(Long memberId, Long beforeId, int size) {
        return mapper.search(memberId, beforeId, Math.clamp(size, 1, 100));
    }

    private static DepositPayoutMapper.Row require(DepositPayoutMapper.Row row) {
        if (row == null) throw new BusinessException(ErrorCode.NOT_FOUND, "출금 신청이 없습니다.");
        return row;
    }
    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
