package com.shop.common.time;

import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * 영업일 계산 (IM-69 A). 영업일 달력 SYS_BUSINESS_CALENDAR가 1차 DDL 밖이라 토·일만 뺀다.
 * 공휴일은 빼지 않아 기한이 실제보다 빠를 수 있다(더 엄격한 쪽) [확인 필요: 공휴일, 영업일 달력을 만들 때 바꿈].
 * 주문 공급 조치 기한(8-4 A)과 배송 법정 출고 기한(DC-3 A)이 같은 함수를 쓴다.
 */
public final class BusinessDays {

    private BusinessDays() {
    }

    /** d 다음 날부터 세어 n번째 영업일 */
    public static LocalDate plus(LocalDate d, int n) {
        LocalDate x = d;
        while (n > 0) {
            x = x.plusDays(1);
            if (x.getDayOfWeek() != DayOfWeek.SATURDAY && x.getDayOfWeek() != DayOfWeek.SUNDAY) n--;
        }
        return x;
    }

    /** 영업일인가 (토·일이 아님). 접속 기록 점검의 업무 시간 밖 판정도 이것을 쓴다 (구현 IM-527 A) */
    public static boolean isBusinessDay(LocalDate d) {
        return d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY;
    }
}
