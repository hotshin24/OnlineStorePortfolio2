package com.shop.payment.domain;

/** PG 설정 라우팅 행에서 결제 행에 복사하는 값 (2-6 A, PYC-99 B) */
public class PgRouting {
    public long pgSettingId;
    public String pgCd;
    public String pgMidVal;
    public String midPurposeCd;
    public String merchantDisplayNm;
}
