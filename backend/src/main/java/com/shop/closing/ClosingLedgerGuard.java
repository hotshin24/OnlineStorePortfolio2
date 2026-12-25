package com.shop.closing;

import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.LedgerRow;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * 마감한 달에는 원장을 넣지 못하게 한다 (IC-250 A, IC-259 B, IC-407 A). 판매 상품 원장을 넣는 SQL은 하나뿐이라 그 앞을 지킨다. 새 기능이 원장을 넣어도 빠지지 않는다.
 * <p>월 마감을 여는 날 {@code shop.inventory.closing.enabled}를 켠다. 켜기 전에 {@link ClosingService#prepareMonths()}로 지난달들의 행을 만들어야 한다. 행이 없는 달은 거절하므로 순서를 바꾸면 출고가 멈춘다.</p>
 */
@Component
@Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
public class ClosingLedgerGuard implements Interceptor {

    static final String INSERT = "com.shop.inventory.mapper.StockMapper.insertLedger";
    static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyyMM");

    private final ObjectProvider<ClosingMapper> mapper;   // 매퍼가 이 검사를 거쳐 만들어지므로 늦게 찾는다
    private final ObjectProvider<CodeCache> codes;
    private final boolean enabled;

    public ClosingLedgerGuard(ObjectProvider<ClosingMapper> mapper, ObjectProvider<CodeCache> codes, @Value("${shop.inventory.closing.enabled:false}") boolean enabled) {
        this.mapper = mapper;
        this.codes = codes;
        this.enabled = enabled;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        if (enabled && ((MappedStatement) invocation.getArgs()[0]).getId().equals(INSERT)) {
            LedgerRow row = (LedgerRow) invocation.getArgs()[1];
            requireOpen(row.businessDt, "STOCK_LEDGER_REASON", row.stockLedgerReasonCd);
        }
        return invocation.proceed();
    }

    /** 그 달 행을 공유로 잠가, 원장을 커밋할 때까지 마감하지 못하게 한다. 사은품과 운영자재 원장도 넣기 전에 이것을 부른다 (IC-47 B) */
    public void requireOpen(LocalDate businessDt, String reasonGroup, String reasonCd) {
        if (!enabled) return;
        String status = mapper.getObject().lockStatusForLedger(YM.format(businessDt));
        CodeRows.Value reason = codes.getObject().find(reasonGroup, reasonCd);
        boolean late = reason != null && "Y".equals(reason.attr2Val);
        if (status != null && ClosingRules.acceptsLedger(ClosingRules.Status.valueOf(status), late)) return;
        throw new BusinessException(ErrorCode.STOCK_MONTH_CLOSED, status == null ? "월 마감 행이 없는 달입니다. 관리자에게 알려 주세요." : "마감한 달의 날짜로는 재고를 바꿀 수 없습니다.",
                Map.of("month", YM.format(businessDt)));
    }
}
