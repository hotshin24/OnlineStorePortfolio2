package com.shop.admin.api;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

class WithdrawalReturnBodyTest {
    @Test void giftInspectionReachesBothPreviewAndConfirmation() {
        var body = JsonMapper.builder().build().readValue("""
                {"qty":1,"normalQty":1,"defectiveQty":0,"receiptChannelCd":"PHONE",
                 "rowVersion":3,"expectedRefundAmt":5000,"freebieNormalQty":2,"freebieDefectiveQty":1}
                """, AdminWarehouseController.WithdrawalReturnBody.class);
        for (boolean preview : new boolean[]{true, false}) {
            var request = body.toRequest(preview);
            assertThat(request.freebieNormalQty()).isEqualTo(2);
            assertThat(request.freebieDefectiveQty()).isEqualTo(1);
            assertThat(request.expectedRefundAmt()).isEqualTo(preview ? null : 5000L);
        }
    }
    @Test void omittedGiftInspectionKeepsExistingZeroDefault() {
        var body = JsonMapper.builder().build().readValue("{\"qty\":1,\"normalQty\":1,\"defectiveQty\":0,\"rowVersion\":0}", AdminWarehouseController.WithdrawalReturnBody.class);
        assertThat(body.toRequest(true).freebieNormalQty()).isNull();
        assertThat(body.toRequest(false).freebieDefectiveQty()).isNull();
    }
}
