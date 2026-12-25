package com.shop.member.eligibility;

import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.eligibility.EmployeeMapper.OrderImpact;
import com.shop.member.eligibility.EmployeeMapper.Termination;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.order.service.OrderHoldService;
import com.shop.payment.service.PaymentBatchService;
import com.shop.payment.service.PaymentBatchService.Unpaid;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/**
 * 거짓 인증과 강제 취소 (C-335 조건부 A, C-351 A). 의심과 확정을 나눈다: 올리면 새 임직원 할인만 막히고, 다른 관리자가 근거를 보고 받아들여야 끝난다.
 * 확정하기 전에는 이미 한 거래를 하나도 바꾸지 않는다. 확정하면 결제 전 주문은 취소하고, 결제했지만 보내지 않은 주문은 보류해 사람이 정한다.
 * 이미 보낸 주문은 수와 할인 금액만 적는다. 차액을 청구하거나 결제수단에서 빼는 일은 하지 않는다.
 * <p>잠그는 차례: 주문(번호 순) → 회원(배타) → 종료 기록. 주문 생성은 회원만 잡고, 결제와 출고는 주문을 먼저 잡는다.</p>
 */
@Service
public class EmployeeTerminationService {

    private static final Set<String> REASONS = Set.of("FALSE_VERIFICATION", "ADMIN_REVOKED"), STATUSES = Set.of("REVIEWING", "TERMINATED", "REJECTED");

    public record Page(List<Termination> items, int totalCount) {}

    private final EmployeeMapper mapper;
    private final EmployeeService employees;
    private final MemberAccountMapper members;
    private final PaymentBatchService payments;
    private final OrderHoldService holds;
    private final StatusHistory history;
    private final Clock clock;
    private final TransactionTemplate tx;

    public EmployeeTerminationService(EmployeeMapper mapper, EmployeeService employees, MemberAccountMapper members, PaymentBatchService payments, OrderHoldService holds, StatusHistory history, Clock clock, PlatformTransactionManager tm) {
        this.mapper = mapper;
        this.employees = employees;
        this.members = members;
        this.payments = payments;
        this.holds = holds;
        this.history = history;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    public Page list(String status, Integer page, Integer size) {
        if (status != null && !STATUSES.contains(status)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "모르는 상태입니다: " + status);
        int n = Math.clamp(size == null ? 50 : size, 1, 100), p = Math.clamp(page == null ? 1 : page, 1, 10_000);
        return new Page(mapper.findTerminations(null, status, (p - 1) * n, n), mapper.countTerminations(null, status));
    }

    public List<Termination> ofMember(String memberNo) {
        Long id = members.findIdByMemberNo(memberNo);
        if (id == null) throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND, "회원을 찾을 수 없습니다.");
        return mapper.findTerminations(id, null, 0, 100);
    }

    /** 확인을 시작한다. 이때부터 새 임직원 할인과 다시 인증이 막힌다 */
    public long review(String memberNo, String reasonCd, String reason, String evidence, long adminId) {
        if (reasonCd == null || !REASONS.contains(reasonCd)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "거짓 인증이나 강제 취소만 확인을 시작할 수 있습니다.");
        String why = text(reason, "까닭"), proof = text(evidence, "근거");
        return LockConflictRetry.run("임직원 확인 시작", () -> tx.execute(s -> {
            long memberId = employees.lockEmployee(memberNo);
            LocalDateTime now = now();
            Termination t = employees.begin(memberId, reasonCd, now);
            t.terminationStatusCd = "REVIEWING";
            t.terminationReasonCn = why;
            t.evidenceCn = proof;
            t.requestedByAdminUserId = adminId;
            t.requestedAt = now;
            mapper.insertTermination(t);
            history.record(EmployeeService.TERMINATION, t.employeeEligibilityTerminationId, "TERMINATION_STATUS_CD", null, "REVIEWING", reasonCd, why, now);
            return t.employeeEligibilityTerminationId;
        }));
    }

    /** 다른 관리자가 정한다. accept가 거짓이면 할인이 다시 열린다 */
    public Termination decide(long id, boolean accept, String reason, long rowVersion, long adminId) {
        String why = accept && (reason == null || reason.isBlank()) ? null : text(reason, "결정한 까닭");
        return LockConflictRetry.run("임직원 확인 결정", () -> tx.execute(s -> {
            Termination seen = mapper.findTermination(id);
            if (seen == null) throw new BusinessException(ErrorCode.EMPLOYEE_TERMINATION_NOT_FOUND, "없는 기록입니다.");
            List<Long> orders = accept ? mapper.findDiscountedOrders(seen.memberId) : List.of();
            orders.forEach(payments::lockOrder);
            members.lockMember(seen.memberId);
            Termination t = mapper.lockTermination(id);
            if (!"REVIEWING".equals(t.terminationStatusCd) || t.rowVer != rowVersion) throw new BusinessException(ErrorCode.EMPLOYEE_STATE_CONFLICT, "이미 정했거나 다른 화면에서 바뀌었습니다. 다시 불러오세요.");
            if (t.requestedByAdminUserId == adminId) throw new BusinessException(ErrorCode.EMPLOYEE_SELF_DECISION, "올린 관리자는 정할 수 없습니다.");
            LocalDateTime now = now();
            t.terminationStatusCd = accept ? "TERMINATED" : "REJECTED";
            t.decidedByAdminUserId = adminId;
            t.decidedAt = now;
            t.decisionReasonCn = why;
            if (accept) {
                t.terminatedAt = now;
                for (long orderId : orders) settle(t, orderId, now);
                employees.close(t.memberId, t.terminationReasonCd, now);
            }
            if (mapper.decide(t) != 1) throw new BusinessException(ErrorCode.EMPLOYEE_STATE_CONFLICT, "다른 화면에서 바뀌었습니다. 다시 불러오세요.");
            history.record(EmployeeService.TERMINATION, id, "TERMINATION_STATUS_CD", "REVIEWING", t.terminationStatusCd, t.terminationReasonCd, why, now);
            return mapper.findTermination(id);
        }));
    }

    private void settle(Termination t, long orderId, LocalDateTime now) {
        OrderImpact o = mapper.findImpact(orderId);
        // 결제 결과를 아직 모르는 주문은 그대로 둔다. 승인으로 밝혀지면 결제 반영이 보류하고, 아니면 새 결제를 시작하지 못해 기한이 지나 만료된다
        if ("PAYMENT_PENDING".equals(o.orderStatusCd) && payments.closeUnpaid(orderId, now) == Unpaid.CLOSED) t.paymentPendingOrderCnt++;
        if (o.beforeShipCnt > 0) {
            holds.holdForEmployeeReview(orderId, "임직원 자격이 끝남(" + t.terminationReasonCd + "). 고객에게 알리고 정해 주세요");
            t.heldOrderCnt++;
        }
        if (o.shippedCnt > 0) {
            t.shippedOrderCnt++;
            t.shippedDiscountAmt = t.shippedDiscountAmt.add(o.shippedDiscountAmt);
        }
    }

    static String text(String v, String name) {
        if (v == null || v.isBlank() || v.strip().length() > 334) throw new BusinessException(ErrorCode.INVALID_REQUEST, name + "을 334자 안으로 적어 주세요.");
        return v.strip();
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
