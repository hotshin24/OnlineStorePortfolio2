package com.shop.freebie;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class FreebieOrderQueryTest {
    private final FreebieOrderMapper mapper = mock(FreebieOrderMapper.class);
    private final FreebieOrderQuery query = new FreebieOrderQuery(mapper);

    @Test void mapperParsesAndBindsOrderAndRequestScopes() throws Exception {
        var config = new org.apache.ibatis.session.Configuration();
        String resource = "mapper/freebie/FreebieOrderMapper.xml";
        try (var in = getClass().getClassLoader().getResourceAsStream(resource)) {
            new org.apache.ibatis.builder.xml.XMLMapperBuilder(in, config, resource, config.getSqlFragments()).parse();
        }
        String namespace = "com.shop.freebie.FreebieOrderMapper.";
        var order = config.getMappedStatement(namespace + "findOrder").getBoundSql(java.util.Map.of("orderId", 7L));
        assertThat(order.getParameterMappings()).extracting(org.apache.ibatis.mapping.ParameterMapping::getProperty)
                .containsExactly("orderId");
        var scoped = config.getMappedStatement(namespace + "findWaybills")
                .getBoundSql(java.util.Map.of("orderId", 7L, "requestId", 31L));
        assertThat(scoped.getParameterMappings()).extracting(org.apache.ibatis.mapping.ParameterMapping::getProperty)
                .containsExactly("orderId", "orderId", "requestId");
        assertThat(scoped.getSql()).contains("DISPATCH_VOIDED", "CANCELED_BEFORE_DISPATCH", "WAYBILL_CANCELED");
        var request = config.getMappedStatement(namespace + "findForRequest").getBoundSql(java.util.Map.of("requestId", 31L));
        assertThat(request.getParameterMappings()).extracting(org.apache.ibatis.mapping.ParameterMapping::getProperty)
                .containsOnly("requestId").hasSize(4);
    }

    @Test void absentGiftIsNullAndDoesNotReadWaybills() {
        assertThat(query.ofOrder(7)).isNull();
        verify(mapper, never()).findWaybills(anyLong(), any());
    }

    @Test void reservedPreparingAndFollowUpAreDistinct() {
        var row = row("RESERVED");
        assertThat(query.ofOrder(7).statusCd()).isEqualTo("RESERVED");
        row.preparing = true;
        assertThat(query.ofOrder(7).statusCd()).isEqualTo("PREPARING");
        row.followUpPending = true;
        assertThat(query.ofOrder(7).statusCd()).isEqualTo("FOLLOW_UP_WAITING");
    }

    @Test void releasedGiftCannotAppearAsPendingOrShipped() {
        var row = row("RELEASED");
        row.preparing = true; row.followUpPending = true;
        assertThat(query.ofOrder(7).statusCd()).isEqualTo("RELEASED");
    }

    @Test void shippedGiftKeepsItsNameQuantityAndWaybill() {
        var row = row("SHIPPED");
        row.followUpPending = true;
        var waybill = new FreebieOrderQuery.Waybill("1234", "IN_TRANSIT", null);
        when(mapper.findWaybills(7, null)).thenReturn(List.of(waybill));
        var view = query.ofOrder(7);
        assertThat(view.name()).isEqualTo("에코백");
        assertThat(view.qty()).isEqualTo(2);
        assertThat(view.statusCd()).isEqualTo("SHIPPED");
        assertThat(view.waybills()).containsExactly(waybill);
    }

    @Test void shipmentReadsOnlyItsOwnGiftAndWaybills() {
        var row = new FreebieOrderMapper.Row();
        row.orderId = 7; row.name = "에코백"; row.qty = 2; row.reservationStatusCd = "RESERVED";
        when(mapper.findForRequest(31)).thenReturn(row);
        when(mapper.findWaybills(7, 31L)).thenReturn(List.of());
        assertThat(query.ofRequest(31).waybills()).isEmpty();
        verify(mapper).findWaybills(7, 31L);
        verify(mapper, never()).findOrder(anyLong());
    }

    private FreebieOrderMapper.Row row(String status) {
        var row = new FreebieOrderMapper.Row();
        row.orderId = 7; row.name = "에코백"; row.qty = 2; row.reservationStatusCd = status;
        when(mapper.findOrder(7)).thenReturn(row);
        when(mapper.findWaybills(7, null)).thenReturn(List.of());
        return row;
    }
}
