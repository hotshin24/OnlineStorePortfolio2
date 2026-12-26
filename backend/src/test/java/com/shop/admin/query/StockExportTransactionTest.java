package com.shop.admin.query;

import com.shop.admin.service.ActionLogWriter;
import com.shop.inventory.InventoryPolicy;
import com.shop.inventory.mapper.StockAdminMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** DB 없이 실제 트랜잭션 프록시가 엑셀 요청에 쓰기 가능한 경계를 여는지 확인한다. */
class StockExportTransactionTest {
    @Test void exportStartsWritableTransactionForActionLog() {
        var mapper = mock(StockAdminMapper.class);
        var tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        var stop = new IllegalStateException("조회 경계 확인 후 중단");
        when(mapper.countStocks(any())).thenThrow(stop);
        var target = new AdminStockQueryService(mapper, mock(ActionLogWriter.class), mock(InventoryPolicy.class), Clock.systemUTC());
        var factory = new ProxyFactory(target);
        factory.addAdvice(new TransactionInterceptor(tm, new AnnotationTransactionAttributeSource()));
        var service = (AdminStockQueryService) factory.getProxy();
        var search = new AdminStockQueryService.Search(null, null, null, null, null, null, null, null, null, null,
                false, false, false, false, false, false, false, null);

        assertThatThrownBy(() -> service.export(search, List.of(-1L), 1, "127.0.0.1")).isSameAs(stop);
        var definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(tm).getTransaction(definition.capture());
        assertThat(definition.getValue().isReadOnly()).isFalse();
    }
}
