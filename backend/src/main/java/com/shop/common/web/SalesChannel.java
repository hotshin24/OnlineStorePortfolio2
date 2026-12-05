package com.shop.common.web;

/** 판매 채널 (선행 10, 회원 공통코드 SALES_CHANNEL). 요청 헤더 X-Sales-Channel로 받는다 (IM-36 A). */
public enum SalesChannel {
    PC, MOBILE_WEB, APP;

    public static final String HEADER = "X-Sales-Channel";
}
