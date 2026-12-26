package com.shop.member.eligibility;

import com.shop.common.persistence.Audited;
import com.shop.member.eligibility.EligibilityMapper.Row;
import com.shop.member.merge.MemberMergeListener;
import com.shop.member.service.MemberWithdrawalListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** 회원 자격 행 (C-168 C). 회원마다 언제나 한 행이 있다. 가입할 때 만들고, 탈퇴하면 비우고, 병합하면 합친다 */
@Service
public class EligibilityService implements MemberWithdrawalListener, MemberMergeListener {

    private final EligibilityMapper mapper;

    private final EmployeeMapper employees;
    private final com.shop.member.mapper.ConsentMapper consents;

    public EligibilityService(EligibilityMapper mapper, EmployeeMapper employees, com.shop.member.mapper.ConsentMapper consents) {
        this.mapper = mapper;
        this.employees = employees;
        this.consents = consents;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void create(long memberId) { mapper.insertDefault(memberId, new Audited() {}); }

    /** 제재가 바뀐 트랜잭션에서 부른다. 옛 서버로 가입해 행이 없던 회원이면 만든다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refreshRestrictions(long memberId, LocalDateTime now) {
        if (mapper.refreshRestrictions(memberId, now, new Audited() {}) == 1) return;
        create(memberId);
        mapper.refreshRestrictions(memberId, now, new Audited() {});
    }

    @Override
    public void onWithdrawn(long memberId, LocalDateTime now) { mapper.reset(memberId, new Audited() {}); }

    /**
     * 임직원과 특수 자격은 남는 계정에 유효한 것이 없을 때만 옮긴다. 구매 실적은 더한다.
     * 남는 계정이 거짓 인증이나 강제 취소로 끝난 적이 있으면 임직원 자격은 넘기지 않는다. 제한을 풀고 다시 인증해야 얻는다 (C-352 A).
     * 제재 검토 표시는 어느 한쪽에라도 있으면 남긴다(병합으로 검토를 피할 수 없게).
     */
    @Override
    public Map<String, Object> onMerged(long s, long t, LocalDateTime now) {
        create(Math.min(s, t));
        create(Math.max(s, t));
        mapper.lockBoth(s, t);
        Row a = mapper.find(s), b = mapper.find(t);
        mapper.reset(s, new Audited() {});
        LocalDate today = now.toLocalDate();
        boolean movable = "Y".equals(a.employeeYn) && !"Y".equals(b.employeeYn), blocked = movable && employees.wasRevoked(t), employee = movable && !blocked;
        if (employee) {   // 본인 사용·재판매 제한 동의도 그때의 판 그대로 따라간다 (C-336 조건부 A)
            mapper.giveEmployee(t, a, new Audited() {});
            String ver = employees.findAgreedTermsVer(s);
            if (ver != null) {
                consents.findCurrent(t).stream().filter(r -> EmployeeService.CONSENT.equals(r.getConsentItemCd())).forEach(r -> consents.retire(r.getConsentId(), new Audited() {}));
                consents.insert(new com.shop.member.domain.ConsentRow().setMemberId(t).setConsentItemCd(EmployeeService.CONSENT).setAgreedYn("Y").setTermsVer(ver).setConsentChangedAt(now).setConsentPathCd("MERGE"));
            }
        }
        boolean qualified = rank(a, today) > rank(b, today);
        if (qualified) mapper.giveQualification(t, a, new Audited() {});
        mapper.addPurchases(t, a, new Audited() {});
        refreshRestrictions(s, now);
        refreshRestrictions(t, now);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("employeeMoved", employee);
        r.put("employeeBlockedByRevocation", blocked);
        r.put("qualificationMoved", qualified);
        return r;
    }

    /** 유효한 승인 > 심사 중 > 끝난 신청 > 없음 */
    private static int rank(Row r, LocalDate today) {
        if (r.qualificationApprovalStatusCd == null) return 0;
        return switch (r.qualificationApprovalStatusCd) {
            case "APPROVED" -> r.qualificationEndDt.isBefore(today) ? 1 : 3;
            case "APPLIED" -> 2;
            default -> 1;
        };
    }
}
