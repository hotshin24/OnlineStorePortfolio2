package com.shop.product;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/** 상품 정책값 (구현 IM-568 A). 값은 공통코드 PRODUCT_POLICY에서 읽는다 */
@Component
public class ProductPolicy {

    private final PolicyValues p;

    public ProductPolicy(PolicyValues p) {
        this.p = p;
    }

    /** 회사 기본 최대 할인율 (%) MAX_DISCOUNT_RATE_DEFAULT. 스타일 DISCOUNT_LIMIT_RT가 NULL일 때 (PC-35 A) */
    public int maxDiscountRateDefault() { return p.number(PolicyKey.PRODUCT_MAX_DISCOUNT_RATE_DEFAULT); }

    /** 적용 상품정보제공고시 개정 시행일 NOTICE_REGULATION_REVISION_DT (PC-202 A, PC-349 A) */
    public LocalDate noticeRegulationRevisionDt() { return p.date(PolicyKey.PRODUCT_NOTICE_REGULATION_REVISION_DT); }

    /** 기능성 표시의 성적서가 끝나기 이 일수 전에 알림 TEST_REPORT_EXPIRY_NOTICE_DAYS (PC-401 A) */
    public int testReportExpiryNoticeDays() { return p.number(PolicyKey.PRODUCT_TEST_REPORT_EXPIRY_NOTICE_DAYS); }
}
