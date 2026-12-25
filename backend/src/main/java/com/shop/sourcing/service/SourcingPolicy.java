package com.shop.sourcing.service;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

/** 생산·소싱 정책값. 공통코드 SOURCING_POLICY에서 읽는다 */
@Component
public class SourcingPolicy {

    private final PolicyValues p;

    public SourcingPolicy(PolicyValues p) {
        this.p = p;
    }

    /** 검사 결과 통지 기한 (수령 뒤 일수, INSPECTION_NOTICE_DUE_DAYS, 하도급법 9조 2항, WC-261 A). 법정 상한이 10일이라 줄일 수만 있다 */
    public int inspectionNoticeDueDays() { return p.number(PolicyKey.SOURCING_INSPECTION_NOTICE_DUE_DAYS); }
}
