package com.shop.payable.service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;

/**
 * 하도급 대금의 법정 지급 기한 (하도급법 13조 1항, WC-244 A, WC-263 A). 받은 날부터 세고, 세금계산서 발행일을 매달 정해 두었으면 받은 뒤 처음 오는 발행일부터 센다.
 * 여러 번 받은 물건을 한 번에 지급하면 가장 이른 기한을 따른다.
 */
record PaymentDue(String baseTypeCd, LocalDate baseDt, LocalDate legalDueDt) {

    /** @param agreedDay 1~31, 99는 말일, 약정이 없으면 null. 받은 날이 없으면(하도급이 아니면) null을 돌려준다 */
    static PaymentDue of(Collection<LocalDate> receivedDts, Integer agreedDay, int dueDays) {
        LocalDate base = receivedDts.stream().map(d -> agreedDay == null ? d : firstInvoiceDay(d, agreedDay)).min(LocalDate::compareTo).orElse(null);
        return base == null ? null : new PaymentDue(agreedDay == null ? "RECEIPT_DATE" : "TAX_INVOICE_DATE", base, base.plusDays(dueDays));
    }

    /** 받은 날과 같거나 뒤인 첫 발행일. 그 달에 없는 날(31일 등)은 말일로 본다 */
    static LocalDate firstInvoiceDay(LocalDate received, int day) {
        LocalDate d = dayOf(YearMonth.from(received), day);
        return d.isBefore(received) ? dayOf(YearMonth.from(received).plusMonths(1), day) : d;
    }

    private static LocalDate dayOf(YearMonth m, int day) {
        return m.atDay(Math.min(day, m.lengthOfMonth()));
    }
}
