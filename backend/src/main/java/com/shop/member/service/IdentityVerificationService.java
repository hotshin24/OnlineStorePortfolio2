package com.shop.member.service;

import com.shop.common.vendor.ExternalVendors;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.ExternalIdentityLogRow;
import com.shop.member.idv.IdentityResult;
import com.shop.member.idv.IdentityVerificationClient;
import com.shop.member.mapper.IdentityVerificationLogMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Set;

/**
 * 본인인증 (4-2, 선행 13-2, C-107~C-109, C-182, C-183). 요청 행(REQUESTED)을 만들고, 업체 결과를 받으면 성공·실패로 바꾼다.
 * 목적: 가입 JOIN(가입 진행 쿠키), 아이디 찾기·비밀번호 재설정·잠금 해제(계정을 모르고 시작), 본인 정보 변경(로그인 회원, 시작 때 회원 ID를 채움)
 * (구현 IM-368 A). 결과를 쓰는 쪽이 목적·회원·유효 시간·미사용을 조건부 UPDATE로 확인해 한 번만 쓴다.
 */
@Service
public class IdentityVerificationService {

    public static final String JOIN = "JOIN";
    public static final String FIND_EMAIL = "FIND_EMAIL";
    public static final String RESET_PASSWORD = "RESET_PASSWORD";
    public static final String UNLOCK_LOGIN = "UNLOCK_LOGIN";
    public static final String UPDATE_IDENTITY_INFO = "UPDATE_IDENTITY_INFO";
    public static final String LEGAL_GUARDIAN_CONSENT = "LEGAL_GUARDIAN_CONSENT";
    /** 지금 여는 목적 (휴면 해제·소셜 복구·결제 PIN·비회원은 아직) */
    public static final Set<String> PURPOSES = Set.of(JOIN, FIND_EMAIL, RESET_PASSWORD, UNLOCK_LOGIN, UPDATE_IDENTITY_INFO, LEGAL_GUARDIAN_CONSENT);
    /** 로그인한 회원만 시작하는 목적. 요청 때 회원 ID를 행에 채우고 그 회원에게만 쓴다 (C-107, C-182) */
    public static final Set<String> MEMBER_PURPOSES = Set.of(UPDATE_IDENTITY_INFO, LEGAL_GUARDIAN_CONSENT);

    private final IdentityVerificationClient client;
    private final IdentityVerificationLogMapper logs;
    private final Hasher hasher;
    private final MemberPolicy props;
    private final Clock clock;

    private final ExternalVendors vendors;

    public IdentityVerificationService(IdentityVerificationClient client, IdentityVerificationLogMapper logs, Hasher hasher,
                                       MemberPolicy props, Clock clock, ExternalVendors vendors) {
        this.vendors = vendors;
        this.client = client;
        this.logs = logs;
        this.hasher = hasher;
        this.props = props;
        this.clock = clock;
    }

    /** @param memberId 로그인 회원 목적(본인 정보 변경)이면 그 회원, 아니면 null */
    @Transactional
    public String start(String methodCd, String purposeCd, Long memberId, String requestIp) {
        if (!PURPOSES.contains(purposeCd)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "없는 본인인증 목적입니다: " + purposeCd);
        if (MEMBER_PURPOSES.contains(purposeCd) != (memberId != null))
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "이 본인인증은 로그인한 회원만 시작합니다.");
        String txn = client.start(methodCd);
        if (UPDATE_IDENTITY_INFO.equals(purposeCd)) client.startedForMember(txn, memberId);   // 대리인 인증은 회원 본인이 아니다
        LocalDateTime now = now();
        logs.insertRequested(new ExternalIdentityLogRow().setOccurredAt(now).setMemberId(memberId).setRequestIp(requestIp)
                .setVerificationPurposeCd(purposeCd).setVerificationMethodCd(methodCd).setExternalVendorId(vendors.id(props.identityVendorCd()))
                .setVendorTransactionNo(txn));
        return txn;
    }

    /** 업체 결과를 받아 행을 고친다. 성공이면 쿠키에 넣을 값(목적 포함)을 돌려준다. */
    @Transactional(noRollbackFor = BusinessException.class)
    public IdentityTicket complete(String transactionNo) {
        ExternalIdentityLogRow row = logs.findRequestedByTransactionNo(transactionNo);
        if (row == null) throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_INVALID, "진행 중인 본인인증이 없습니다.");
        IdentityResult r = client.result(transactionNo);
        LocalDateTime now = now();
        row.setVerificationCompletedAt(now);
        if (r.success()) {
            row.setVerificationResultCd("SUCCESS").setCiHash(hasher.ci(r.ci()));
        } else {
            row.setVerificationResultCd("FAILED").setFailureReasonCn(r.failReason() == null ? "업체 실패" : r.failReason());
        }
        if (logs.complete(row) == 0) throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_INVALID, "이미 처리된 본인인증입니다.");
        if (!r.success()) throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_FAILED, "본인인증에 실패했습니다.");
        return new IdentityTicket(row.getVerificationPurposeCd(), new JoinTicket(row.getExternalIdentityLogId(), row.getOccurredAt(),
                Normalize.name(r.name()), r.birthDate(), r.genderCd(), r.foreigner(), Normalize.phone(r.mobilePhone()), r.mobileCarrierCd()));
    }

    /**
     * 가입 밖 목적의 결과 행을 읽어 확인한다(소비 전). 목적이 다르거나, 실패·이미 씀·만료면 400.
     * @param memberId 로그인 회원 목적이면 그 회원(행의 회원과 같아야 함), 아니면 null
     */
    public ExternalIdentityLogRow usable(IdentityTicket t, String purposeCd, Long memberId) {
        if (t == null || !purposeCd.equals(t.purposeCd())) throw invalid();
        ExternalIdentityLogRow row = logs.find(t.result().logId(), t.result().occurredAt());
        if (row == null || !"SUCCESS".equals(row.getVerificationResultCd()) || !purposeCd.equals(row.getVerificationPurposeCd())
                || row.getVerificationResultUsedAt() != null || row.getVerificationCompletedAt().isBefore(now().minus(props.identityResultValidity()))
                || (memberId != null && !memberId.equals(row.getMemberId()))) throw invalid();
        return row;
    }

    /** 조건부 UPDATE로 한 번만 쓴다. 0행이면(동시 요청이 먼저 씀) 400 → 호출 트랜잭션 전체가 되돌려진다. */
    public void consume(ExternalIdentityLogRow row, String purposeCd, Long memberId) {
        LocalDateTime now = now();
        row.setVerificationResultUsedAt(now);
        if (logs.consumeForPurpose(row, purposeCd, memberId, now.minus(props.identityResultValidity())) != 1) throw invalid();
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.IDENTITY_VERIFICATION_INVALID, "본인인증 결과가 없거나 만료됐습니다. 다시 인증하세요.");
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
