package com.shop.payment;

import com.shop.payment.domain.CancelBalance;
import com.shop.payment.domain.TaxSplit;
import com.shop.payment.domain.TaxUsed;
import com.shop.payment.service.RefundProcessor;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** 기존 과세 분할의 합계·음수 방지 불변식을 DB 없이 확인한다. */
class RefundTaxSplitTest {
    @Test
    void mixedTaxSplitsConserveEveryWon() {
        Random random = new Random(148004L);
        for (int i = 0; i < 20_000; i++) {
            CancelBalance balance = new CancelBalance();
            TaxUsed used = new TaxUsed();
            used.taxable = random.nextLong(100_000);
            used.vat = random.nextLong(100_000);
            used.taxFree = random.nextLong(100_000);
            long taxable = random.nextLong(1_000_000_000L);
            long vat = random.nextLong(1_000_000_000L);
            long free = random.nextLong(1_000_000_000L);
            balance.taxableSupplyAmt = used.taxable + taxable;
            balance.vatAmt = used.vat + vat;
            balance.taxExemptAmt = used.taxFree + free;
            balance.approvedAmt = balance.taxableSupplyAmt + balance.vatAmt + balance.taxExemptAmt;
            balance.pgCanceledAmt = used.taxable + used.vat + used.taxFree;
            balance.refundableAmt = taxable + vat + free;
            long amount = i % 3 == 0 ? balance.refundableAmt : random.nextLong(balance.refundableAmt + 1);
            check(balance, used, amount, random.nextLong(amount + 1));
        }
        CancelBalance largest = new CancelBalance();
        largest.refundableAmt = 999_999_999_999_999L;
        largest.approvedAmt = largest.refundableAmt;
        largest.taxableSupplyAmt = largest.refundableAmt;
        check(largest, new TaxUsed(), largest.refundableAmt - 1, 0);
        check(largest, new TaxUsed(), largest.refundableAmt, 0);
        check(new CancelBalance(), new TaxUsed(), 0, 0);
    }

    private void check(CancelBalance balance, TaxUsed used, long amount, long wanted) {
        TaxSplit split = RefundProcessor.split(balance, amount, wanted, used);
        assertThat(split.total()).as("환불 금액 %s, 면세 요청 %s", amount, wanted).isEqualTo(amount);
        assertThat(split.taxable()).isNotNegative();
        assertThat(split.vat()).isNotNegative();
        assertThat(split.taxFree()).isNotNegative();
    }
}
