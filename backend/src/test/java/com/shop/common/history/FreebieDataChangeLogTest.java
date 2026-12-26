package com.shop.common.history;

import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.Map;
import static org.mockito.Mockito.*;

class FreebieDataChangeLogTest {
    @Test
    void startAndStopRecordUseAndStopReason() {
        var mapper = mock(DataChangeLogMapper.class);
        var log = new DataChangeLog(mapper);
        log.record("SCM_FREEBIE_ITEM", 1L, Map.of(
                "USE_YN", new Object[]{"N", "Y"},
                "ITEM_STOP_REASON_CD", new Object[]{"PREPARING", null},
                "ITEM_STOP_REASON_CN", new Object[]{"준비", null}),
                "SCREEN", null, null, LocalDateTime.of(2026, 12, 26, 12, 0));
        verify(mapper).insert(argThat(row -> row.targetTableNm.equals("SCM_FREEBIE_ITEM")
                && row.beforeValueJson.contains("PREPARING") && row.afterValueJson.contains("\"Y\"")));
    }
}
