package com.shop.freebie;

import com.shop.common.persistence.Audited;
import java.time.LocalDateTime;

public final class FreebieRows {
    private FreebieRows() {}
    public static class Item extends Audited {
        public Long freebieItemId;
        public String freebieItemCd, freebieItemNm, barcodeVal, displayNm, displayDesc, imageUrl;
        public String kcCertificationTargetCd, kcCertificationNo;
        public Long kcTargetVerifiedByAdminUserId;
        public LocalDateTime kcTargetVerifiedAt;
        public long freebieValueAmt;
        public String useYn, itemStopReasonCd, itemStopReasonCn;
        public LocalDateTime useStatusChangedAt;
        public long rowVer;
    }
}
