package com.shop.payment.deposit;

/** 실제 은행을 연결하지 않는 출금 전용 경계. 응답 원문과 계좌 원문을 받거나 저장하지 않는다. NOT_FOUND는 은행이 거래 미존재를 최종 확인한 응답이다. */
public interface DepositBankAdapter {
    enum Result { SUCCESS, FAILED, TEMPORARY_FAILURE, UNKNOWN, NOT_FOUND, INQUIRY_UNSUPPORTED }
    Result send(String reference, long amount);
    Result inquire(String reference);
}
