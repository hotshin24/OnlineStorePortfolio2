package com.shop.inventory;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 재고 정책값 (IM-42 A). 값은 공통코드 재고 정책 그룹(STOCK_POLICY)의 예시값이고, 공통코드 시드가 생기면 그 값을 읽게 바꾼다.
 *
 * @param lowRemainingDisplayQty "n개 남음" 표시 임계값 (LOW_REMAINING_DISPLAY_QTY, 재고 결정 5-4 A). 살 수 있는 수가 이 값 이하일 때만 보여 준다
 * @param stocktakeApprovalQty   실사 조정 승인 기준 수량 (STOCKTAKE_APPROVAL_QTY, 7-7 A·IC-111 A). 원장에 적용 기준 수량으로 복사. 값 [확인 필요] (IM-97 A)
 * @param transferArrivalDueHours 창고 이동 도착 확인 기한 시간 (TRANSFER_ARRIVAL_DUE_HOURS, IC-438 B). 출발 일시에 더한다. 값 [확인 필요] (IM-289 A)
 */
@ConfigurationProperties("shop.inventory")
public record InventoryProperties(int lowRemainingDisplayQty, int stocktakeApprovalQty, int transferArrivalDueHours) {
}
