package com.shop.admin;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class DashboardGrossAmountTest {
    @Test
    void todayTopSkusUsesGrossProductAmount() throws Exception {
        var config = new Configuration();
        String resource = "mapper/admin/AdminDashboardMapper.xml";
        try (var in = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, config, resource, config.getSqlFragments()).parse();
        }
        String sql = config.getMappedStatement("com.shop.admin.dashboard.AdminDashboardMapper.todayTopSkus")
                .getBoundSql(Map.of("from", LocalDateTime.of(2026, 12, 26, 0, 0),
                        "to", LocalDateTime.of(2026, 12, 27, 0, 0), "limit", 10))
                .getSql().replaceAll("\\s+", " ");
        assertThat(sql).contains("SUM(i.PRODUCT_AMT) AS amt").doesNotContain("SUM(i.ITEM_PAYMENT_AMT)");
    }
}
