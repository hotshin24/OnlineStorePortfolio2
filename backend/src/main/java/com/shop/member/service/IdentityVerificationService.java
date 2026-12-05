package com.shop.member.service;

import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberProperties;
import com.shop.member.domain.IdentityVerificationLogRow;
import com.shop.member.idv.IdentityResult;
import com.shop.member.idv.IdentityVerificationClient;
import com.shop.member.mapper.IdentityVerificationLogMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * 가입 본인인증 (4-2, 선행 13-2, C-107~C-109, C-183). 요청 행(REQUESTED)을 만들고, 업체 결과를 받으면 성공·실패로 바꾼다.
 * 지금은 가입 목적(JOIN)만 연다. 다른 목적(아이디 찾기, 잠금 해제 등)은 같은 행 구조로 뒤에 더한다.
 */
@Service
public class IdentityVerificationService {

    private final IdentityVerificationClient client;
    private final IdentityVerificationLogMapper logs;
    private final Hasher hasher;
    private final MemberProperties props;
    private final Clock clock;

    public IdentityVerificationService(IdentityVerificationClient client, IdentityVerificationLogMapper logs, Hasher hasher,
                                       MemberProperties props, Clock clock) {
        this.client = client;
        this.logs = logs;
        this.hasher = hasher;
        this.props = props;
        this.clock = clock;
    }

    @Transactional
    public String start(String methodCd, String requestIp) {
        String txn = client.start(methodCd);
        LocalDateTime now = now();
        logs.insertRequested(new IdentityVerificationLogRow().setOccurredAt(now).setRequestIp(requestIp).setVerificationPurposeCd("JOIN")
                .setVerificationMethodCd(methodCd).setExternalVendorId(props.identityVendorId()).setVendorTransactionNo(txn));
        return txn;
    }

    /** 업체 결과를 받아 행을 고친다. 성공이면 가입 진행 쿠키에 넣을 값을 돌려준다. */
    @Transactional(noRollbackFor = BusinessException.class)
    public JoinTicket complete(String transactionNo) {
        IdentityVerificationLogRow row = logs.findRequestedByTransactionNo(transactionNo);
        if (row == null) throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_INVALID, "진행 중인 본인인증이 없습니다.");
        IdentityResult r = client.result(transactionNo);
        LocalDateTime now = now();
        row.setCompletedAt(now);
        if (r.success()) {
            row.setVerificationResultCd("SUCCESS").setCiHash(hasher.ci(r.ci()));
        } else {
            row.setVerificationResultCd("FAIL").setFailReasonDesc(r.failReason() == null ? "업체 실패" : r.failReason());
        }
        if (logs.complete(row) == 0) throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_INVALID, "이미 처리된 본인인증입니다.");
        if (!r.success()) throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_FAILED, "본인인증에 실패했습니다.");
        return new JoinTicket(row.getExternalAuthenticationLogId(), row.getOccurredAt(), Normalize.name(r.name()), r.birthDate(),
                r.genderCd(), r.foreigner(), Normalize.phone(r.mobilePhone()), r.mobileCarrierCd());
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
