package com.shop.payment.deposit;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.PaymentPolicy;
import com.shop.payment.point.PointLedgerService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.function.Supplier;

/** 회원 → 출금 행 순으로 잠근다. 은행 호출은 참조 번호·조회 선점을 커밋한 뒤 트랜잭션 밖에서만 한다. */
@Service
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class DepositTransferService {
    private final DepositPayoutMapper mapper;
    private final DepositLedgerService ledger;
    private final PointLedgerService members;
    private final AdminAuthorization authz;
    private final DepositBankAdapter bank;
    private final PaymentPolicy policy;
    private final TransactionTemplate tx;
    private final ActionLogWriter audit;
    private final Clock clock;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    public DepositTransferService(DepositPayoutMapper mapper, DepositLedgerService ledger, PointLedgerService members,
            AdminAuthorization authz, DepositBankAdapter bank, PaymentPolicy policy, PlatformTransactionManager manager,
            ActionLogWriter audit, Clock clock) {
        this(mapper, ledger, members, authz, bank, policy, new TransactionTemplate(manager), audit, clock);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    DepositTransferService(DepositPayoutMapper mapper, DepositLedgerService ledger, PointLedgerService members,
            AdminAuthorization authz, DepositBankAdapter bank, PaymentPolicy policy, TransactionTemplate tx,
            ActionLogWriter audit, Clock clock) {
        this.mapper=mapper; this.ledger=ledger; this.members=members; this.authz=authz; this.bank=bank;
        this.policy=policy; this.tx=tx; this.audit=audit; this.clock=clock;
    }
    public DepositPayoutMapper.Row request(long admin, long id) {
        authz.requirePermission(admin,"PAY_DEPOSIT","WRITE");
        return transaction(admin, () -> {
            var r=lock(id); requested(r);
            if (r.transferRequestedByAdminUserId != null) return r;
            r.transferRequestedByAdminUserId=admin; r.transferRequestedAt=now(); r.rejectionReason=null;
            save(r,admin,"CREATE"); return r;
        });
    }
    public DepositPayoutMapper.Row reject(long admin, long id, String reason) {
        authz.requirePermission(admin,"PAY_DEPOSIT","APPROVE");
        if (reason == null || reason.isBlank() || reason.length()>167) throw invalid("반려 사유는 1~167자로 적어 주세요.");
        return transaction(admin, () -> {
            var r=lock(id); requested(r); differentApprover(r,admin);
            r.rejectionReason=reason.strip(); r.transferRequestedByAdminUserId=null; r.transferRequestedAt=null;
            save(r,admin,"REJECT"); return r;
        });
    }
    private record Ticket(long id, String reference, long amount, int inquiryCount, int retryCount) {}
    public DepositPayoutMapper.Row approve(long admin, long id) {
        authz.requirePermission(admin,"PAY_DEPOSIT","APPROVE");
        Ticket ticket=transaction(admin, () -> {
            var r=lock(id);
            if (r.transferRequestedByAdminUserId != null && r.transferRequestedByAdminUserId == admin)
                throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED,"요청한 관리자는 승인할 수 없습니다.");
            // 이미 승인된 건은 어떤 관리자에게도 다시 보내지 않는다.
            if (r.approvedByAdminUserId != null) return null;
            requested(r); differentApprover(r,admin);
            r.approvedByAdminUserId=admin; r.approvedAt=now(); r.status="TRANSFERRING";
            r.transferStartedAt=now(); r.transferReferenceNo="DW"+now().getYear()+"-"+id;
            r.nextInquiryAt=nextInquiry(); save(r,admin,"APPROVE"); return ticket(r);
        });
        if (ticket != null) apply(admin,ticket,send(ticket));
        return mapper.find(id);
    }
    public DepositPayoutMapper.Row inquire(long admin, long id) {
        authz.requirePermission(admin,"PAY_DEPOSIT","APPROVE");
        Ticket ticket=transaction(admin, () -> {
            var r=lock(id);
            if (!"TRANSFERRING".equals(r.status) || r.manualCheckRequired || r.nextInquiryAt == null || r.nextInquiryAt.isAfter(now())) return null;
            if (r.inquiryCount >= policy.inquiryMaxCount()) {
                manual(r,"INQUIRY_LIMIT_EXCEEDED"); save(r,admin,"UPDATE"); return null;
            }
            r.inquiryCount++; r.nextInquiryAt=nextInquiry(); save(r,admin,"UPDATE"); return ticket(r);
        });
        if (ticket != null) {
            DepositBankAdapter.Result result;
            try { result=bank.inquire(ticket.reference); } catch (RuntimeException e) { result=DepositBankAdapter.Result.UNKNOWN; }
            if (result == DepositBankAdapter.Result.NOT_FOUND) {
                Ticket retry=transaction(admin, () -> {
                    var r=lock(id); if (!matches(r,ticket)) return null;
                    if (r.retryCount >= policy.payoutTransferRetryMax()) {
                        fail(r,"이체 재시도 한도 초과"); save(r,admin,"UPDATE"); return null;
                    }
                    r.retryCount++; r.nextInquiryAt=nextInquiry(); save(r,admin,"UPDATE"); return ticket(r);
                });
                if (retry != null) apply(admin,retry,send(retry));
            } else apply(admin,ticket,result);
        }
        return mapper.find(id);
    }
    private DepositBankAdapter.Result send(Ticket t) {
        try { return bank.send(t.reference,t.amount); }
        catch (RuntimeException e) { return DepositBankAdapter.Result.UNKNOWN; }
    }
    private void apply(long admin, Ticket ticket, DepositBankAdapter.Result result) {
        transaction(admin, () -> {
            var r=lock(ticket.id); if (!matches(r,ticket)) return null;
            if (result == DepositBankAdapter.Result.SUCCESS) {
                r.status="COMPLETED"; r.completedAt=now(); r.nextInquiryAt=null; r.failureReason=null;
            } else if (result == DepositBankAdapter.Result.FAILED) {
                fail(r,"은행이 최종 실패를 확인함");
            } else if (result == DepositBankAdapter.Result.INQUIRY_UNSUPPORTED) {
                manual(r,"BANK_INQUIRY_UNSUPPORTED");
            } else {
                // 일시 오류도 재송금부터 하지 않고 은행의 미존재 확인을 기다린다(V220).
                r.failureReason="은행 이체 결과 확인 대기";
                if (r.inquiryCount >= policy.inquiryMaxCount()) manual(r,"INQUIRY_LIMIT_EXCEEDED");
            }
            save(r,admin,"UPDATE"); return null;
        });
    }
    private boolean matches(DepositPayoutMapper.Row r, Ticket t) {
        return "TRANSFERRING".equals(r.status) && !r.manualCheckRequired && t.reference.equals(r.transferReferenceNo)
                && r.inquiryCount == t.inquiryCount && r.retryCount == t.retryCount;
    }
    private void fail(DepositPayoutMapper.Row r, String reason) {
        r.status="FAILED"; r.failedAt=now(); r.nextInquiryAt=null; r.failureReason=reason;
        ledger.cancelPayout(r.id);
    }
    private static void manual(DepositPayoutMapper.Row r,String reason) {
        r.manualCheckRequired=true; r.manualCheckReason=reason; r.nextInquiryAt=null;
    }
    private Ticket ticket(DepositPayoutMapper.Row r) { return new Ticket(r.id,r.transferReferenceNo,r.amount,r.inquiryCount,r.retryCount); }
    private DepositPayoutMapper.Row lock(long id) {
        var before=mapper.find(id);
        if (before == null) throw new BusinessException(ErrorCode.NOT_FOUND,"출금 신청이 없습니다.");
        members.lockMember(before.memberId);
        var r=mapper.lock(id);
        if (r == null) throw new BusinessException(ErrorCode.NOT_FOUND,"출금 신청이 없습니다.");
        return r;
    }
    private static void requested(DepositPayoutMapper.Row r) {
        if (!"REQUESTED".equals(r.status)) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT,"접수 상태의 출금만 처리할 수 있습니다.");
    }
    private static void differentApprover(DepositPayoutMapper.Row r,long admin) {
        if (r.transferRequestedByAdminUserId == null) throw invalid("먼저 이체를 요청해 주세요.");
        if (r.transferRequestedByAdminUserId == admin) throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED,"요청한 관리자는 승인하거나 반려할 수 없습니다.");
    }
    private void save(DepositPayoutMapper.Row r,long admin,String action) {
        if (mapper.updateTransfer(r) != 1) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT,"출금 처리가 변경됐습니다.");
        var data=new LinkedHashMap<String,Object>();
        data.put("requester",r.transferRequestedByAdminUserId); data.put("requestedAt",r.transferRequestedAt);
        data.put("approver",r.approvedByAdminUserId); data.put("approvedAt",r.approvedAt);
        data.put("amount",r.amount); data.put("status",r.status); data.put("reference",r.transferReferenceNo);
        data.put("inquiryCount",r.inquiryCount); data.put("retryCount",r.retryCount); data.put("manualCheckRequired",r.manualCheckRequired);
        audit.write(admin,action,"PAY_DEPOSIT","-",JSON.writeValueAsString(data),now(),"PAY_DEPOSIT_PAYOUT_REQUEST",r.id);
    }
    private <T> T transaction(long admin,Supplier<T> work) { return ActorContext.callAs(Actor.admin(admin), () -> tx.execute(s -> work.get())); }
    private LocalDateTime nextInquiry() { return now().plus(policy.inquiryInterval()); }
    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
    private static BusinessException invalid(String message) { return new BusinessException(ErrorCode.INVALID_REQUEST,message); }
}
