package com.shop.payable.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentDueTest {

    static LocalDate d(String s) { return LocalDate.parse(s); }

    @Test
    @DisplayName("약정 발행일이 없으면 가장 먼저 받은 날부터 60일")
    void fromReceipt() {
        assertThat(PaymentDue.of(List.of(d("2026-12-10"), d("2026-12-04")), null, 60)).isEqualTo(new PaymentDue("RECEIPT_DATE", d("2026-12-04"), d("2027-02-02")));
        assertThat(PaymentDue.of(List.of(), 25, 60)).isNull();
    }

    @Test
    @DisplayName("발행일을 정했으면 받은 뒤 처음 오는 발행일부터. 99와 그 달에 없는 날은 말일, 받은 날이 발행일이면 그날")
    void fromInvoiceDay() {
        assertThat(PaymentDue.firstInvoiceDay(d("2026-12-04"), 25)).isEqualTo(d("2026-12-25"));
        assertThat(PaymentDue.firstInvoiceDay(d("2026-12-26"), 25)).isEqualTo(d("2027-01-25"));
        assertThat(PaymentDue.firstInvoiceDay(d("2026-12-25"), 25)).isEqualTo(d("2026-12-25"));
        assertThat(PaymentDue.firstInvoiceDay(d("2027-02-03"), 99)).isEqualTo(d("2027-02-28"));
        assertThat(PaymentDue.firstInvoiceDay(d("2027-02-03"), 31)).isEqualTo(d("2027-02-28"));
        assertThat(PaymentDue.of(List.of(d("2026-11-30"), d("2026-12-26")), 25, 60)).isEqualTo(new PaymentDue("TAX_INVOICE_DATE", d("2026-12-25"), d("2027-02-23")));
    }

    @Test
    @DisplayName("제안 세액은 공급가액의 10%, 원 미만 버림")
    void vat() {
        assertThat(SupplierPaymentService.suggestedVat(new BigDecimal("6650000"))).isEqualByComparingTo("665000");
        assertThat(SupplierPaymentService.suggestedVat(new BigDecimal("6650019"))).isEqualByComparingTo("665001");
    }
}
