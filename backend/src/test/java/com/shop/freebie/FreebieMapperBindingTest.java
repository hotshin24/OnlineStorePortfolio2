package com.shop.freebie;

import org.junit.jupiter.api.Test;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

class FreebieMapperBindingTest {
    @Test void newMappersParseAndBindTheirWriteFields() throws Exception {
        var c = new Configuration();
        for (String name : java.util.List.of("FreebieAwardMapper", "FreebieFulfillmentMapper", "FreebieReturnMapper", "FreebieStockMapper")) {
            String resource = "mapper/freebie/" + name + ".xml";
            try (var in = getClass().getClassLoader().getResourceAsStream(resource)) {
                new XMLMapperBuilder(in, c, resource, c.getSqlFragments()).parse();
            }
        }
        var at = java.time.LocalDateTime.of(2026,12,26,15,0);
        var p = Map.of("orderId", 1L, "key", "FREEBIE:1:1", "now", at, "w", new com.shop.common.persistence.Audited() {});
        var sql = c.getMappedStatement("com.shop.freebie.FreebieFulfillmentMapper.insertFollowUp").getBoundSql(p);
        assertThat(sql.getSql()).contains("NOT EXISTS", "FREEBIE_FOLLOW_UP", "INTERNAL_SHIP_TARGET_DT");
        var award = new FreebieAwardMapper.Award();
        assertThat(c.getMappedStatement("com.shop.freebie.FreebieAwardMapper.save").getBoundSql(award).getSql())
            .contains("FREEBIE_RESERVATION_STATUS_CD", "FREEBIE_UNIT_VALUE_AMT");
        var returned = new FreebieReturnMapper.Returned();
        assertThat(c.getMappedStatement("com.shop.freebie.FreebieReturnMapper.insertReturn").getBoundSql(returned).getSql())
            .contains("FREEBIE_RETURN", "INSPECTED_NOT_ARRIVED_QTY");
    }
}
