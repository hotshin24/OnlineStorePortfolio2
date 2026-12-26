package com.shop.payment.deposit;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.service.ActionLogWriter;
import com.shop.payment.PaymentPolicy;
import com.shop.payment.point.PointLedgerService;
import com.shop.common.web.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class DepositTransferServiceTest {
    final DepositPayoutMapper mapper = mock(DepositPayoutMapper.class);
    final DepositLedgerService ledger = mock(DepositLedgerService.class);
    final PointLedgerService members = mock(PointLedgerService.class);
    final AdminAuthorization authz = mock(AdminAuthorization.class);
    final DepositBankAdapter bank = mock(DepositBankAdapter.class);
    final PaymentPolicy policy = mock(PaymentPolicy.class);
    final TransactionTemplate tx = mock(TransactionTemplate.class);
    final ActionLogWriter audit = mock(ActionLogWriter.class);
    final Clock clock = Clock.fixed(Instant.parse("2026-12-26T10:00:00Z"), ZoneOffset.UTC);
    DepositTransferService service() {
        when(tx.execute(any())).thenAnswer(c -> ((org.springframework.transaction.support.TransactionCallback<?>) c.getArgument(0)).doInTransaction(mock(org.springframework.transaction.TransactionStatus.class)));
        when(policy.inquiryInterval()).thenReturn(Duration.ofMinutes(1));
        when(policy.inquiryMaxCount()).thenReturn(2);
        when(policy.payoutTransferRetryMax()).thenReturn(1);
        when(mapper.updateTransfer(any())).thenReturn(1);
        return new DepositTransferService(mapper, ledger, members, authz, bank, policy, tx, audit, clock);
    }
    DepositPayoutMapper.Row row() {
        var r = new DepositPayoutMapper.Row(); r.id=5L; r.memberId=7; r.amount=100; r.status="REQUESTED";
        r.transferRequestedByAdminUserId=9L; r.transferRequestedAt=LocalDateTime.now(clock);
        when(mapper.find(5)).thenReturn(r); when(mapper.lock(5)).thenReturn(r); return r;
    }
    @Test void requesterCannotApprove() {
        var s=service(); row();
        assertThatThrownBy(() -> s.approve(9,5)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(bank); verify(mapper, never()).updateTransfer(any());
    }
    @Test void repeatedApprovalSendsOnlyOnce() {
        var s=service(); var r=row();
        when(bank.send(anyString(),eq(100L))).thenReturn(DepositBankAdapter.Result.SUCCESS);
        s.approve(10,5); s.approve(11,5);
        assertThat(r.status).isEqualTo("COMPLETED");
        verify(bank,times(1)).send("DW2026-5",100L); verifyNoInteractions(ledger);
    }
    @Test void unknownResultOnlyInquiresAndNeverRestores() {
        var s=service(); var r=row();
        when(bank.send(anyString(),anyLong())).thenReturn(DepositBankAdapter.Result.UNKNOWN);
        when(bank.inquire(anyString())).thenReturn(DepositBankAdapter.Result.UNKNOWN);
        s.approve(10,5); r.nextInquiryAt=LocalDateTime.now(clock); s.inquire(10,5);
        verify(bank,times(1)).send(anyString(),anyLong()); verify(bank).inquire("DW2026-5");
        assertThat(r.status).isEqualTo("TRANSFERRING"); verifyNoInteractions(ledger);
    }
    @Test void finalFailureRestoresOnlyOnce() {
        var s=service(); var r=row();
        when(bank.send(anyString(),anyLong())).thenReturn(DepositBankAdapter.Result.FAILED);
        s.approve(10,5); s.approve(10,5);
        assertThat(r.status).isEqualTo("FAILED"); verify(ledger,times(1)).cancelPayout(5);
    }
    @Test void canceledRequestCannotBeApproved() {
        var s=service(); var r=row(); r.status="CANCELED";
        assertThatThrownBy(() -> s.approve(10,5)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(bank);
    }
    @Test void duplicateTransferRequestKeepsOriginalRequester() {
        var s=service(); var r=row(); s.request(10,5); s.request(11,5);
        assertThat(r.transferRequestedByAdminUserId).isEqualTo(9); verify(mapper,never()).updateTransfer(any());
    }
    @Test void inquiryLimitKeepsReservationAndOpensManualCheck() {
        var s=service(); var r=row(); r.status="TRANSFERRING"; r.approvedByAdminUserId=10L;
        r.transferReferenceNo="DW2026-5"; r.inquiryCount=2; r.nextInquiryAt=LocalDateTime.now(clock);
        s.inquire(10,5);
        assertThat(r.manualCheckRequired).isTrue(); assertThat(r.status).isEqualTo("TRANSFERRING");
        verifyNoInteractions(bank,ledger);
    }
    @Test void onlyConfirmedMissingTransferCanBeResent() {
        var s=service(); var r=row();
        when(bank.send(anyString(),anyLong())).thenReturn(DepositBankAdapter.Result.UNKNOWN,DepositBankAdapter.Result.SUCCESS);
        when(bank.inquire(anyString())).thenReturn(DepositBankAdapter.Result.NOT_FOUND);
        s.approve(10,5); r.nextInquiryAt=LocalDateTime.now(clock); s.inquire(10,5);
        verify(bank,times(2)).send("DW2026-5",100L); assertThat(r.retryCount).isEqualTo(1);
    }
    @Test void rejectRequiresReasonAndKeepsCustomerRequest() {
        var s=service(); var r=row();
        assertThatThrownBy(() -> s.reject(10,5," ")).isInstanceOf(BusinessException.class);
        s.reject(10,5,"증빙 재확인"); assertThat(r.status).isEqualTo("REQUESTED");
        assertThat(r.transferRequestedByAdminUserId).isNull(); verifyNoInteractions(bank,ledger);
    }
    @Test void permissionDenialPreventsServiceBypass() {
        var s=service(); doThrow(new BusinessException(com.shop.common.web.ErrorCode.ADMIN_PERMISSION_DENIED,"권한 없음"))
                .when(authz).requirePermission(10,"PAY_DEPOSIT","APPROVE");
        assertThatThrownBy(() -> s.approve(10,5)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(mapper,bank,ledger);
    }
    @Test void failedReferenceCommitNeverCallsBank() {
        var s=service(); row();
        doAnswer(c -> {
            ((org.springframework.transaction.support.TransactionCallback<?>) c.getArgument(0))
                    .doInTransaction(mock(org.springframework.transaction.TransactionStatus.class));
            throw new IllegalStateException("커밋 실패");
        }).when(tx).execute(any());
        assertThatThrownBy(() -> s.approve(10,5)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(bank);
    }
    @Test void retryLimitAfterConfirmedMissingTransferRestoresOnce() {
        var s=service(); var r=row(); r.status="TRANSFERRING"; r.approvedByAdminUserId=10L;
        r.transferReferenceNo="DW2026-5"; r.retryCount=1; r.nextInquiryAt=LocalDateTime.now(clock);
        when(bank.inquire(anyString())).thenReturn(DepositBankAdapter.Result.NOT_FOUND);
        s.inquire(10,5); s.inquire(10,5);
        assertThat(r.status).isEqualTo("FAILED"); verify(ledger,times(1)).cancelPayout(5);
        verify(bank,never()).send(anyString(),anyLong());
    }
    @Test void requesterRemainsForbiddenAfterSomeoneElseApproved() {
        var s=service(); var r=row(); r.approvedByAdminUserId=10L; r.status="COMPLETED";
        assertThatThrownBy(() -> s.approve(9,5)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(bank);
    }
    @Test void temporaryFailureWaitsForInquiryWithoutRestoringOrResending() {
        var s=service(); var r=row();
        when(bank.send(anyString(),anyLong())).thenReturn(DepositBankAdapter.Result.TEMPORARY_FAILURE);
        s.approve(10,5); s.approve(11,5);
        assertThat(r.status).isEqualTo("TRANSFERRING"); verifyNoInteractions(ledger);
        verify(bank,times(1)).send(anyString(),anyLong());
    }
    @Test void unsupportedInquiryOpensManualCheckWithoutRestoring() {
        var s=service(); var r=row(); r.status="TRANSFERRING"; r.approvedByAdminUserId=10L;
        r.transferReferenceNo="DW2026-5"; r.nextInquiryAt=LocalDateTime.now(clock);
        when(bank.inquire(anyString())).thenReturn(DepositBankAdapter.Result.INQUIRY_UNSUPPORTED);
        s.inquire(10,5);
        assertThat(r.manualCheckRequired).isTrue(); assertThat(r.manualCheckReason).isEqualTo("BANK_INQUIRY_UNSUPPORTED");
        assertThat(r.nextInquiryAt).isNull(); verifyNoInteractions(ledger);
    }
}
