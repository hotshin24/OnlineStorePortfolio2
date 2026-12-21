package com.shop.payment.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** PG 설정 PAY_PG_SETTING 한 행 (PYC-99 B: 라우팅 ROUTING / 카드사 계약 CARD_CONTRACT / 코드 대응 CODE_MAPPING) */
public class PgSettingRow extends Audited implements Cloneable {
    public Long pgSettingId;
    public String pgSettingTypeCd;
    public String pgCd;
    public String useYn = "Y";
    public LocalDateTime applyStartAt;
    public LocalDateTime applyEndAt;
    public String routingScopeCd;
    public String paymentMethodCd;
    public String easyPayProviderCd;
    public String pgMidVal;
    public String midPurposeCd;
    public Integer prioritySn;
    public String merchantDisplayNm;
    public String cardCompanyCd;
    public String settlementMethodCd;
    public String cardMerchantNo;
    public String pgCodeGroupCd;
    public String pgCodeRawVal;
    public String standardCodeVal;
    public String outboundUseYn;
    public String settingMemoCn;

    public PgSettingRow copy() {
        try {
            return (PgSettingRow) clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }
}
