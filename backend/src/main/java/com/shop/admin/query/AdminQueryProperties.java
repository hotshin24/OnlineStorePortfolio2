package com.shop.admin.query;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 관리자 주문·회원·출고 조회의 기간 상한과 쪽 크기 (구현 IM-317 A·IM-318 A). 대량 조회 통제용 제안값이라 [확인 필요].
 * 주문번호·회원번호·출고 번호·송장번호·휴대폰·이메일처럼 한 건을 가리키는 조건이 있으면 기간을 걸지 않는다(반영 해석).
 */
@ConfigurationProperties("shop.admin.query")
public record AdminQueryProperties(int orderDefaultDays, int orderMaxDays, int shipmentMaxDays, int memberDefaultDays, int memberMaxDays,
                                   int pageDefaultSize, int pageMaxSize) {
    public AdminQueryProperties {
        if (orderDefaultDays < 1 || orderDefaultDays > orderMaxDays || orderDefaultDays > shipmentMaxDays || memberDefaultDays < 1
                || memberDefaultDays > memberMaxDays || pageDefaultSize < 1 || pageDefaultSize > pageMaxSize)
            throw new IllegalStateException("shop.admin.query 값 범위가 틀림");
    }
}
