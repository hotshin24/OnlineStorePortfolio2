package com.shop.ai.run;

import com.shop.ai.model.AiModelSettings;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * AI 설정. 하루 횟수와 금액은 정책값(AI-83)이고, 공통코드 시드가 들어오면 거기서 읽게 바꾼다.
 *
 * @param spendLimitClearedAt 업체 지출 한도로 막힌 접수를 푸는 때. 이 시각보다 뒤에 지출 한도로 끝난 실행이 있으면 새 접수를 받지 않는다.
 *                            막힘을 실행 행에서 읽으므로 서버를 다시 켜도 그대로 막혀 있다 (인계 12-5)
 */
@ConfigurationProperties("shop.ai")
public record AiProperties(@DefaultValue AiModelSettings model, @DefaultValue("local") String applicationVersion,
                           @DefaultValue("30") int memberDailyCount, @DefaultValue("100") int adminDailyCount,
                           @DefaultValue("10") BigDecimal totalDailyCost, @DefaultValue("4") BigDecimal customerDailyCost,
                           @DefaultValue("4") BigDecimal adminDailyCost, @DefaultValue("2") BigDecimal testDailyCost,
                           LocalDateTime spendLimitClearedAt) {

    BigDecimal dailyCost(String budgetType) {
        return switch (budgetType) {
            case "CUSTOMER" -> customerDailyCost;
            case "ADMIN" -> adminDailyCost;
            case "TEST" -> testDailyCost;
            default -> throw new IllegalArgumentException(budgetType);
        };
    }
}
