package com.shop.payable.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.payable.domain.SupplierBankAccountRow;
import com.shop.payable.mapper.SupplierBankAccountMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 시험 자료(afterMigrate.sql)의 승인된 협력사 계좌에 승인 기록을 만든다 (WC-457 A). 비밀키가 있어야 맞는 값이 나오므로 SQL로 넣을 수 없다.
 * 시험 자료의 암호문은 읽을 수 없는 글이라, 시연용 번호의 진짜 암호문으로 바꾸고 기록한다. 이미 기록이 있으면 건너뛴다.
 */
public final class AccountProofTestData {

    private AccountProofTestData() {}

    public static void seal(JdbcTemplate jdbc, SupplierBankAccountMapper accounts, AccountProof proof, FieldCipher cipher, Hasher hasher, PlatformTransactionManager tm) {
        for (long id : accounts.findAllApprovedIds()) new TransactionTemplate(tm).executeWithoutResult(t -> {
            if (!accounts.findProofs(AccountProof.ACCOUNT, id).isEmpty()) return;
            SupplierBankAccountRow a = accounts.find(id);
            String no = "00000000101234";
            jdbc.update("UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET ACCOUNT_NUMBER_ENC = ?, ACCOUNT_NUMBER_HASH = ?, MASKED_ACCOUNT_NO = ?, HASH_KEY_VER = ? WHERE SUPPLIER_BANK_ACCOUNT_ID = ?",
                    cipher.encrypt(SupplierBankAccountService.prefix(a) + no), hasher.hmac(hasher.currentVersion(), no), SupplierBankAccountService.mask(no), hasher.currentVersion(), id);
            ActorContext.runAs(Actor.admin(a.approvedByAdminUserId), () -> proof.accountApproved(accounts.find(id), a.approvedByAdminUserId));
        });
    }
}
