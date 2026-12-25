package com.shop.payable.service;

import com.shop.payable.domain.SupplierBankAccountRow;
import com.shop.payable.domain.SupplierPaymentRow;
import com.shop.payable.mapper.PayableRowMapper;
import com.shop.payable.mapper.SupplierBankAccountMapper;
import com.shop.sourcing.service.SourcingCheckRules;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

/**
 * 승인된 계좌와 끝나지 않은 지급이 승인한 그대로인지 매일 견준다 (WC-457 A). 비밀키가 있어야 해 SQL 규칙이 아니라 여기서 한다.
 * 키가 없으면 예외가 나고 검증 기록에는 "확인하지 못함"으로 남는다.
 */
@Component
public class AccountProofCheckRules implements SourcingCheckRules {

    private final SupplierBankAccountMapper accounts;
    private final PayableRowMapper payments;
    private final AccountProof proof;
    private final TransactionTemplate snapshot;

    public AccountProofCheckRules(SupplierBankAccountMapper accounts, PayableRowMapper payments, AccountProof proof, PlatformTransactionManager tm) {
        this.accounts = accounts;
        this.payments = payments;
        this.proof = proof;
        this.snapshot = new TransactionTemplate(tm);
        snapshot.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);   // 행과 기록을 같은 순간의 것으로 읽는다. 사이에 승인이 끼어도 잘못 알리지 않는다
    }

    @Override
    public List<String> rules() { return List.of("ACCOUNT_PROOF", "PAYMENT_PROOF"); }

    @Override
    public long count(String rule) { return broken(rule).size(); }

    @Override
    public List<String> sample(String rule, int limit) { return broken(rule).stream().limit(limit).toList(); }

    private List<String> broken(String rule) {
        proof.requireReady();
        if ("ACCOUNT_PROOF".equals(rule)) return accounts.findAllApprovedIds().stream().filter(id -> snapshot.execute(t -> badAccount(id))).map(id -> AccountProof.ACCOUNT + ":" + id).toList();
        return accounts.findOpenPaymentIds().stream().filter(id -> snapshot.execute(t -> badPayment(id))).map(id -> AccountProof.PAYMENT + ":" + id).toList();
    }

    private boolean badAccount(long id) {
        SupplierBankAccountRow a = accounts.find(id);
        return a != null && "APPROVED".equals(a.supplierBankAccountStatusCd) && proof.checkAccount(a).why() != null;
    }

    /** 요청됨, 승인됨, 송금 중, 결과 모름인 지급. 계좌를 멈추거나 끝낸 뒤 남은 요청과 승인은 송금이 막혀 있으므로 세지 않는다 */
    private boolean badPayment(long id) {
        SupplierPaymentRow p = payments.findSupplierPayment(id);
        String st = p == null ? null : p.supplierPaymentStatusCd;
        boolean sent = "SENDING".equals(st) || "RESULT_UNKNOWN".equals(st);
        if (!sent && !"REQUESTED".equals(st) && !"APPROVED".equals(st) || "NETTING".equals(p.supplierPaymentTypeCd)) return false;
        SupplierBankAccountRow a = p.supplierBankAccountId == null ? null : accounts.find(p.supplierBankAccountId);
        if (a == null) return true;
        if (!sent && !"APPROVED".equals(a.supplierBankAccountStatusCd)) return proof.tampered(p);
        AccountProof.Result r = sent ? proof.checkApproval(a) : proof.checkAccount(a);
        return r.why() != null || proof.checkPayment(p, new AccountProof.Account(a.supplierBankAccountId, a.accountVer, r.mac()), sent ? "PAYMENT_STARTED" : "PAYMENT_" + st) != null;
    }

    /** 화면용: 이 계좌가 승인한 그대로가 아닌가. 키가 없어 볼 수 없으면 null */
    Boolean accountFailed(long id) { return proof.ready() ? snapshot.execute(t -> badAccount(id)) : null; }

    Boolean paymentFailed(long id) { return proof.ready() ? snapshot.execute(t -> badPayment(id)) : null; }
}
