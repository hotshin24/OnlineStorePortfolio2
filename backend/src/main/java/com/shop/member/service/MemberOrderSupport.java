package com.shop.member.service;

import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.domain.MemberDetailRow;
import com.shop.member.domain.OrderMemberSnapshot;
import com.shop.member.mapper.MemberMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.security.MessageDigest;

/**
 * 주문 모듈이 회원 도메인을 읽는 창구. 주문 트랜잭션 안에서만 부른다(MANDATORY).
 * 회원 행 잠금은 주문 생성의 첫 잠금이다 (주문 OC-268 A: 회원 행 → 주문 행 → 결제 행, 같은 회원의 동시 주문·한도 검사를 줄 세움 8-1 A).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class MemberOrderSupport {

    private final MemberMapper mapper;
    private final com.shop.member.MemberPolicy props;
    private final Hasher hasher;
    private final GuardianConsentService guardians;

    public MemberOrderSupport(MemberMapper mapper, com.shop.member.MemberPolicy props, Hasher hasher, GuardianConsentService guardians) {
        this.guardians = guardians;
        this.hasher = hasher;
        this.mapper = mapper;
        this.props = props;
    }

    /** 주문서에 보이는 이용약관 버전 = 가입 동의와 같은 설정값 (C-299 A, 구현 IM-490 A). 주문 생성이 appliedTermsVer로 받는다 */
    @Transactional(propagation = Propagation.SUPPORTS)
    public String termsOfServiceVersion() {
        return props.termsVersions().get("TERMS_OF_SERVICE");
    }

    /** 로그인 없는 주문 조회 (구현 IM-954 A): 회원의 지금 이메일과 같은지. 원문을 풀지 않고 검색용 해시로 비교한다. 탈퇴한 회원은 상세 행이 없어 언제나 false */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public boolean emailMatches(long memberId, String email) {
        MemberDetailRow d = mapper.findDetail(memberId);
        if (d == null || d.getEmailHash() == null || email == null || email.isBlank()) return false;
        return hasher.hmacAllVersions(Normalize.email(email)).stream().anyMatch(h -> MessageDigest.isEqual(h, d.getEmailHash()));
    }

    /** 회원 행을 잠그고 주문 가능한지 본다: 정상 회원만, 만 19세 미만은 유효한 법정대리인 동의가 있을 때만 (C-84). 동의와 철회도 같은 회원 행을 잠근다 */
    public OrderMemberSnapshot lockForOrder(long memberId, LocalDate today) {
        OrderMemberSnapshot m = mapper.lockForOrder(memberId);
        if (m == null || !"ACTIVE".equals(m.memberStatusCd))
            throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "주문할 수 없는 회원 상태입니다.");
        if (m.birthDt == null) throw new BusinessException(ErrorCode.MINOR_ORDER_NOT_ALLOWED, "생년월일을 확인할 수 없어 주문할 수 없습니다.");
        if (GuardianConsentService.minor(m.birthDt, today)) {
            var c = guardians.active(memberId);
            if (c == null) throw new BusinessException(ErrorCode.MINOR_ORDER_NOT_ALLOWED, "만 19세 미만 회원은 법정대리인의 동의가 있어야 주문할 수 있습니다.");
            m.guardianConsentId = c.legalGuardianConsentId;
            m.guardianMonthlyLimitAmt = c.monthlyPurchaseLimitAmt;
            m.adulthoodDt = GuardianConsentService.adulthood(m.birthDt);
        }
        return m;
    }

    /** 결제 승인 직전: 만 19세 이상이 됐거나 유효한 동의가 있는가 (C-321 A) */
    public boolean guardianAllows(long memberId, LocalDate today) {
        return guardians.purchasable(memberId, today);
    }

    /** 등급 코드의 오늘 적용 버전 서열. 없으면 null */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public Integer gradeOrderSn(String gradeCd, LocalDate today) {
        return mapper.findGradeOrderSn(gradeCd, today);
    }
}
