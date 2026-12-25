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
import java.time.Period;
import java.security.MessageDigest;

/**
 * 주문 모듈이 회원 도메인을 읽는 창구. 주문 트랜잭션 안에서만 부른다(MANDATORY).
 * 회원 행 잠금은 주문 생성의 첫 잠금이다 (주문 OC-268 A: 회원 행 → 주문 행 → 결제 행, 같은 회원의 동시 주문·한도 검사를 줄 세움 8-1 A).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class MemberOrderSupport {

    /** 1차는 미성년 주문을 주문 생성 전에 막는다 (1차-7 A, 정책명세 제52조의 만 19세) */
    static final int ADULT_AGE = 19;

    private final MemberMapper mapper;
    private final com.shop.member.MemberPolicy props;
    private final Hasher hasher;
    private final com.shop.member.sanction.SanctionGuard sanctions;

    public MemberOrderSupport(MemberMapper mapper, com.shop.member.MemberPolicy props, Hasher hasher, com.shop.member.sanction.SanctionGuard sanctions) {
        this.sanctions = sanctions;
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

    /** 회원 행을 잠그고 주문 가능한지 본다: 정상 회원만, 만 19세 미만은 거부. */
    public OrderMemberSnapshot lockForOrder(long memberId, LocalDate today) {
        OrderMemberSnapshot m = mapper.lockForOrder(memberId);
        if (m == null || !"ACTIVE".equals(m.memberStatusCd))
            throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "주문할 수 없는 회원 상태입니다.");
        sanctions.require(memberId, com.shop.member.sanction.SanctionRules.Type.ORDER);   // 주문 제한 (2차 제재). 회원 행을 잠근 뒤라 막 걸린 제한도 본다
        if (m.birthDt == null || Period.between(m.birthDt, today).getYears() < ADULT_AGE)
            throw new BusinessException(ErrorCode.MINOR_ORDER_NOT_ALLOWED, "만 19세 미만 회원은 주문할 수 없습니다.");
        return m;
    }

    /** 등급 코드의 오늘 적용 버전 서열. 없으면 null */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public Integer gradeOrderSn(String gradeCd, LocalDate today) {
        return mapper.findGradeOrderSn(gradeCd, today);
    }
}
