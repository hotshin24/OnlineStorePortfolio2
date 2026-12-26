package com.shop.order;

import com.shop.order.domain.OrderView;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class OrderConfirmResponseTest {
    @Test
    void customerReturnsDueDateAndBasisTogether() throws Exception {
        String sql = sql("mapper/order/OrderMapper.xml", "com.shop.order.mapper.OrderMapper.findOrderItems");
        assertThat(sql).contains("AUTO_PURCHASE_CONFIRM_DUE_DT", "AUTO_PURCHASE_CONFIRM_BASIS_CD");
        assertThat(OrderView.Item.class.getField("autoPurchaseConfirmBasisCd").getType()).isEqualTo(String.class);
    }
    @Test
    void adminReturnsStoredDueDateAndBasis() throws Exception {
        assertThat(sql("mapper/admin/AdminQueryMapper.xml", "com.shop.admin.query.AdminQueryMapper.findOrderItems"))
                .contains("d.AUTO_PURCHASE_CONFIRM_DUE_DT", "d.AUTO_PURCHASE_CONFIRM_BASIS_CD");
    }
    private String sql(String resource, String statement) throws Exception {
        var config = new Configuration();
        try (var in = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, config, resource, config.getSqlFragments()).parse();
        }
        return config.getMappedStatement(statement).getBoundSql(Map.of("orderId", 7L))
                .getSql().replaceAll("\\s+", " ");
    }
}
