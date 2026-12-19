package com.shop.payment.domain;

/** 시간 창 안의 실패 수와 승인 결과를 기다리는 수 (9-2 A, 구현 IM-873 A) */
public class FailureCount {
    public int failed;
    public int inFlight;
}
