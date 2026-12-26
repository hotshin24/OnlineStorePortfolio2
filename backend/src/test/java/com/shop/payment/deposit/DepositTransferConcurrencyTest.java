package com.shop.payment.deposit;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.common.web.BusinessException;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** MySQL 8.4에서 행 잠금·커밋 순서·복원 원장 합계를 함께 검증한다. 로컬에서 실행하지 않는다. */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class DepositTransferConcurrencyTest {
    @Autowired DepositPayoutService payouts;
    @Autowired DepositTransferService transfers;
    @Autowired DepositLedgerService ledger;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tm;
    @Autowired java.time.Clock clock;
    @MockitoBean AdminAuthorization authz;
    @MockitoBean DepositBankAdapter bank;
    @MockitoBean ActionLogWriter audit;
    long member, requester, approver, third;
    Long payout;
    String key;

    @BeforeEach void prepare() {
        member=jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID NOT IN (SELECT MEMBER_ID FROM PAY_DEPOSIT_LEDGER) ORDER BY MEMBER_ID LIMIT 1",Long.class);
        var admins=jdbc.queryForList("SELECT ADMIN_USER_ID FROM SYS_ADMIN_USER ORDER BY ADMIN_USER_ID LIMIT 3",Long.class);
        assertThat(admins).hasSize(3); requester=admins.get(0); approver=admins.get(1); third=admins.get(2);
        key="C33-044:"+UUID.randomUUID();
        new TransactionTemplate(tm).execute(s -> ledger.credit(new DepositLedgerService.Credit(member,key,"REFUND_CREDIT","CASH_LIKE",1000,"출금 승인 시험",null,990_044L,null,null,null,null)));
        payout=payouts.request(member,"transfer-"+UUID.randomUUID(),100).id;
        transfers.request(requester,payout);
        when(bank.send(anyString(),anyLong())).thenAnswer(c -> {
            // 은행 호출 시점에 다른 연결에서 참조 번호와 이체 중 상태가 보여야 한다.
            assertThat(jdbc.queryForObject("SELECT PAYOUT_STATUS_CD FROM PAY_DEPOSIT_PAYOUT_REQUEST WHERE DEPOSIT_PAYOUT_REQUEST_ID=?",String.class,payout)).isEqualTo("TRANSFERRING");
            assertThat(jdbc.queryForObject("SELECT TRANSFER_REFERENCE_NO FROM PAY_DEPOSIT_PAYOUT_REQUEST WHERE DEPOSIT_PAYOUT_REQUEST_ID=?",String.class,payout)).isEqualTo(c.getArgument(0));
            return DepositBankAdapter.Result.SUCCESS;
        });
    }
    @AfterEach void balanceAndCleanup() {
        if (key == null) return;
        Long sum=jdbc.queryForObject("SELECT COALESCE(SUM(DEPOSIT_AMT),0) FROM PAY_DEPOSIT_LEDGER WHERE MEMBER_ID=?",Long.class,member);
        Long remaining=jdbc.queryForObject("SELECT COALESCE(SUM(REMAINING_AMT),0) FROM PAY_DEPOSIT_LEDGER WHERE MEMBER_ID=?",Long.class,member);
        jdbc.update("DELETE FROM PAY_DEPOSIT_LEDGER WHERE MEMBER_ID=? ORDER BY DEPOSIT_LEDGER_ID DESC",member);
        if (payout != null) jdbc.update("DELETE FROM PAY_DEPOSIT_PAYOUT_REQUEST WHERE DEPOSIT_PAYOUT_REQUEST_ID=?",payout);
        assertThat(sum).as("원장 합계 = 잔액").isEqualTo(remaining);
    }
    @Test void twoConcurrentApprovalsSendOnlyOnce() throws Exception {
        race(() -> transfers.approve(approver,payout), () -> transfers.approve(third,payout));
        verify(bank,times(1)).send(anyString(),eq(100L));
        assertThat(payouts.detail(payout).status).isEqualTo("COMPLETED");
        assertThat(ledger.balance(member)).isEqualTo(900);
    }
    @Test void cancellationAndApprovalHaveOneWinner() throws Exception {
        race(() -> payouts.cancel(member,payout), () -> transfers.approve(approver,payout));
        String status=payouts.detail(payout).status;
        assertThat(status).isIn("CANCELED","COMPLETED");
        if ("CANCELED".equals(status)) { verifyNoInteractions(bank); assertThat(ledger.balance(member)).isEqualTo(1000); }
        else { verify(bank,times(1)).send(anyString(),eq(100L)); assertThat(ledger.balance(member)).isEqualTo(900); }
    }
    @Test void finalFailureRestoresOriginalLotOnlyOnce() {
        doReturn(DepositBankAdapter.Result.FAILED).when(bank).send(anyString(),anyLong());
        transfers.approve(approver,payout); transfers.approve(third,payout);
        assertThat(ledger.balance(member)).isEqualTo(1000);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_DEPOSIT_LEDGER WHERE DEPOSIT_PAYOUT_REQUEST_ID=? AND DEPOSIT_TRANSACTION_TYPE_CD='PAYOUT_CANCEL'",Integer.class,payout)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT REMAINING_AMT FROM PAY_DEPOSIT_LEDGER WHERE LEDGER_KEY_VAL=?",Long.class,key)).isEqualTo(1000);
    }
    @Test void unknownApprovalCannotBeSentAgain() throws Exception {
        doReturn(DepositBankAdapter.Result.UNKNOWN).when(bank).send(anyString(),anyLong());
        when(bank.inquire(anyString())).thenReturn(DepositBankAdapter.Result.UNKNOWN);
        transfers.approve(approver,payout); transfers.approve(third,payout);
        jdbc.update("UPDATE PAY_DEPOSIT_PAYOUT_REQUEST SET NEXT_INQUIRY_AT=? WHERE DEPOSIT_PAYOUT_REQUEST_ID=?",java.time.LocalDateTime.now(clock).minusSeconds(1),payout);
        race(() -> transfers.inquire(approver,payout), () -> transfers.inquire(third,payout));
        verify(bank,times(1)).send(anyString(),eq(100L)); verify(bank).inquire(anyString());
        assertThat(ledger.balance(member)).isEqualTo(900); assertThat(payouts.detail(payout).status).isEqualTo("TRANSFERRING");
    }
    private void race(Supplier<?> first,Supplier<?> second) throws Exception {
        ExecutorService ex=Executors.newFixedThreadPool(2); CountDownLatch go=new CountDownLatch(1);
        try {
            var fs=List.of(ex.submit(() -> run(go,first)),ex.submit(() -> run(go,second)));
            go.countDown(); for (var f:fs) f.get(30,TimeUnit.SECONDS);
        } finally { ex.shutdownNow(); }
    }
    private Object run(CountDownLatch go,Supplier<?> action) throws Exception {
        go.await(); try { return action.get(); } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.ROW_VERSION_CONFLICT); return e.code();
        }
    }
}
